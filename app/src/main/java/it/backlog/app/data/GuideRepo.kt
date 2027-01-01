package it.backlog.app.data

import android.content.Context
import android.util.LruCache
import it.backlog.core.NetError
import it.backlog.core.Foto
import it.backlog.core.MappaComune
import it.backlog.core.MappeComuni
import it.backlog.core.Percorsi
import it.backlog.core.Percorso
import it.backlog.core.RigaFoto
import it.backlog.core.chiave
import it.backlog.core.conosce
import it.backlog.core.segna
import it.backlog.core.fold
import it.backlog.core.Game
import it.backlog.core.GameFilter
import it.backlog.core.GameIdentity
import it.backlog.core.GuideData
import it.backlog.core.InteractiveMap
import it.backlog.core.JSON
import it.backlog.core.MediaWiki
import it.backlog.core.PersonalMap
import it.backlog.core.BROWSER_UA
import it.backlog.core.Net
import it.backlog.core.SteamAchievements
import it.backlog.core.SteamLibrary
import it.backlog.core.WikiArticle
import it.backlog.core.WikiIndex
import it.backlog.core.Wikipedia
import it.backlog.core.MapFinder
import it.backlog.core.SourceFinder
import it.backlog.core.withSources
import it.backlog.core.MapSites
import it.backlog.core.WebWikis
import it.backlog.core.GuideTopics
import it.backlog.core.allFor
import it.backlog.core.Block
import it.backlog.core.CheckItem
import it.backlog.core.SavedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cache
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Guide dei giochi: fonti (Wikipedia, wiki Fandom o altra wiki MediaWiki), pagine, mappe interattive, checklist e obiettivi.
 * Le risposte delle wiki restano in una cache sul telefono (fino a 150 MB): le pagine già aperte si leggono anche offline.
 */
class GuideRepo(private val ctx: Context, private val repo: Repo, val offline: OfflineStore) {

    val net = Net(
        Net.defaultClient().newBuilder()
            .cache(Cache(File(ctx.cacheDir, "guide-http"), 150L * 1024 * 1024))
            .addNetworkInterceptor { chain ->
                // le wiki dicono spesso "non salvare": per una guida personale va bene tenerla un'ora (e offline per sempre)
                chain.proceed(chain.request()).newBuilder().removeHeader("Pragma").header("Cache-Control", "public, max-age=3600").build()
            }
            .build(),
    )

    // ---------- dati personali per gioco ----------
    private val dir get() = File(ctx.filesDir, "guide").apply { mkdirs() }
    private val flows = ConcurrentHashMap<String, MutableStateFlow<GuideData>>()
    private val lock = Mutex()
    private fun file(id: String) = File(dir, id.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun data(id: String): StateFlow<GuideData> = flows.getOrPut(id) {
        MutableStateFlow(runCatching { JSON.decodeFromString(GuideData.serializer(), file(id).readText()) }.getOrDefault(GuideData()))
    }.asStateFlow()

    suspend fun update(id: String, f: (GuideData) -> GuideData) = lock.withLock {
        withContext(Dispatchers.IO) {
            data(id)
            val fl = flows.getValue(id)
            val next = f(fl.value)
            if (next != fl.value) {
                fl.value = next
                file(id).writeText(JSON.encodeToString(GuideData.serializer(), next))
            }
        }
    }

    /** Tutte le guide salvate (per il backup). */
    suspend fun all(): Map<String, GuideData> = withContext(Dispatchers.IO) {
        dir.listFiles()?.filter { it.name.endsWith(".json") }?.mapNotNull { f ->
            runCatching { f.name.removeSuffix(".json") to JSON.decodeFromString(GuideData.serializer(), f.readText()) }.getOrNull()
        }?.toMap().orEmpty()
    }

    suspend fun importAll(m: Map<String, GuideData>) { for ((id, g) in m) update(id) { g } }

    // ---------- fonti ----------
    /** Cerca una volta sola Wikipedia e la wiki del gioco con Wikidata; poi resta quello che c'è (o che sceglie l'utente). */
    suspend fun ensureSources(g: Game, force: Boolean = false): GuideData = withContext(Dispatchers.IO) {
        val cur = data(g.id).value
        if (cur.fontiCercate && cur.fontiVersione >= SOURCES_VERSION && !force) return@withContext cur
        // la scelta sta tutta in SourceFinder (core): è lo stesso codice che il collaudo prova sulle wiki vere
        val s = SourceFinder(net, ::wiki).find(g, cur.titoloEn, (listOfNotNull(cur.wikiApi) + cur.wikiTrovate).distinct())
        val web = webWikis(s.titles)
        update(g.id) { it.withSources(s, web, SOURCES_VERSION) }
        topicCache.clear(); mapLists.clear(); indexCache.clear(); filters.clear()
        data(g.id).value
    }

    /** L'utente incolla l'indirizzo di una wiki (qualsiasi pagina): si cerca la sua API. */
    /** Esito di "Usa questa wiki": letta nell'app (MediaWiki) oppure salvata da aprire nel browser interno. */
    sealed interface WikiAdded {
        data class Native(val site: MediaWiki.Site) : WikiAdded
        data class Web(val link: SavedLink) : WikiAdded
    }

    suspend fun setWiki(id: String, url: String): WikiAdded = withContext(Dispatchers.IO) {
        val w = MediaWiki.discover(net, url)
        if (w != null) {
            val site = w.site()
            wikis[w.api] = w
            update(id) { it.copy(wikiApi = w.api, wikiScelta = true, wikiTitle = null, wikiTrovate = (listOf(w.api) + it.wikiTrovate).distinct()) }
            return@withContext WikiAdded.Native(site)
        }
        // non è una wiki MediaWiki (Fextralife, Game8, Monster Buddy…) o non si lascia leggere: si apre nel browser interno
        val u = WebWikis.normalize(url)
        val link = SavedLink(WebWikis.label(u), u)
        update(id) { it.copy(wikiWeb = (it.wikiWeb.filter { l -> l.url != u } + link)) }
        WikiAdded.Web(link)
    }

    companion object { const val SOURCES_VERSION = 4 }

    /** Wiki da aprire nel browser interno: siti-guida noti della serie e wiki di Fextralife. */
    private fun webWikis(titles: List<String>): List<SavedLink> =
        (titles.flatMap { WebWikis.seriesWeb(it) } + listOfNotNull(runCatching { WebWikis.findFextralife(net, titles) }.getOrNull())).distinctBy { it.url }

    // ---------- contenuti (in memoria + cache http) ----------
    private val wikis = ConcurrentHashMap<String, MediaWiki>()
    fun wiki(api: String): MediaWiki = wikis.getOrPut(api) { MediaWiki(net, api) }

    private val pages = LruCache<String, MediaWiki.Page>(40)
    /** true se l'ultima pagina è stata aperta dalla copia offline (senza connessione). */
    @Volatile var lastFromOffline = false

    suspend fun page(api: String, title: String): MediaWiki.Page = withContext(Dispatchers.IO) {
        pages.get("$api|$title")?.let { lastFromOffline = false; return@withContext it }
        try {
            val p = wiki(api).page(title)
            pages.put("$api|$title", p); pages.put("$api|${p.title}", p)
            lastFromOffline = false
            // le pagine già salvate offline si tengono aggiornate quando c'è rete
            if (offline.has(api, title)) runCatching { offline.save(api, p, title, true, net.client) }
            p
        } catch (e: Exception) {
            val off = offline.load(api, title) ?: throw e
            lastFromOffline = true
            off
        }
    }

    /** Salva (o toglie) una pagina per la lettura offline, con le immagini. */
    suspend fun setOffline(api: String, page: MediaWiki.Page, on: Boolean) = withContext(Dispatchers.IO) {
        if (on) offline.save(api, page, null, true, net.client) else offline.delete(api, page.title)
    }

    private val maps = LruCache<String, InteractiveMap>(8)
    suspend fun map(api: String, title: String): InteractiveMap = withContext(Dispatchers.IO) {
        maps.get("$api|$title") ?: wiki(api).map(title).also { maps.put("$api|$title", it) }
    }

    private val mapLists = ConcurrentHashMap<String, List<MapFinder.Info>>()
    /** Mappe interattive utilizzabili della wiki; su una wiki di serie si sa anche quali sono di questo gioco. */
    suspend fun mapList(api: String, g: Game): List<MapFinder.Info> = withContext(Dispatchers.IO) {
        val k = "$api|${g.id}"
        mapLists[k] ?: MapFinder.find(wiki(api), titles(g), isOwn(api, g)).also { mapLists[k] = it }
    }

    private fun titles(g: Game) = listOfNotNull(data(g.id).value.titoloEn, g.titolo).distinct()
    /** La wiki è dedicata a questo gioco? (false = copre una serie) */
    private fun isOwn(api: String, g: Game): Boolean =
        data(g.id).value.wikiVerificate.firstOrNull { it.api == api }?.propria ?: SourceFinder.isOwn(wiki(api).site().name, titles(g))

    private val articles = ConcurrentHashMap<String, WikiArticle>()
    suspend fun article(lang: String, title: String): WikiArticle? = withContext(Dispatchers.IO) {
        articles["$lang|$title"] ?: Wikipedia.article(net, lang, title)?.also { articles["$lang|$title"] = it }
    }

    suspend fun fileUrl(api: String, name: String): String? = withContext(Dispatchers.IO) { runCatching { wiki(api).fileUrl(name, 800) }.getOrNull() }

    // ---------- ricerca delle mappe in tutte le wiki ----------
    data class WikiMaps(val api: String, val name: String, val maps: List<MapFinder.Info>, val images: List<MediaWiki.WikiImage>)

    /** Cerca altre wiki del gioco (Fandom, wiki.gg) e, in tutte, mappe interattive e immagini di mappa. */
    suspend fun searchMaps(g: Game): List<WikiMaps> = withContext(Dispatchers.IO) {
        ensureSources(g, force = true)
        val d = data(g.id).value
        val apis = (listOfNotNull(d.wikiApi) + d.wikiTrovate).distinct()
        findMapSites(g)
        apis.mapNotNull { api ->
            val name = runCatching { wiki(api).site().name }.getOrNull() ?: return@mapNotNull null
            val maps = runCatching { mapList(api, g) }.getOrDefault(emptyList())
            // su una wiki di serie si cercano le immagini di questo gioco e si scartano quelle che ne nominano un altro
            WikiMaps(api, name, maps, runCatching { gameMapImages(api, g) }.getOrDefault(emptyList()).take(30))
        }
    }

    /** Immagini di mappa della wiki: prima quelle che nominano il gioco, mai quelle che ne nominano un altro. */
    private fun gameMapImages(api: String, g: Game): List<MediaWiki.WikiImage> {
        val id = GameIdentity(titles(g), wiki(api).site().name, api)
        val named = if (isOwn(api, g)) emptyList() else runCatching { wiki(api).mapImages(id.shortNames().firstOrNull() ?: g.titolo) }.getOrDefault(emptyList())
        val all = (named + runCatching { wiki(api).mapImages() }.getOrElse { if (named.isEmpty()) throw it else emptyList() }).distinctBy { it.title }
        val by = all.associateBy { it.title.substringBeforeLast('.') }
        return filter(api, g).names(by.keys.toList()).shown.mapNotNull { by[it] }
    }

    suspend fun siteName(api: String): String? = withContext(Dispatchers.IO) { runCatching { wiki(api).site().name }.getOrNull() }

    // ---------- esplora: argomenti e categorie della wiki ----------
    private val topicCache = ConcurrentHashMap<String, List<GuideTopics.Found>>()
    suspend fun topics(api: String, g: Game, force: Boolean = false): List<GuideTopics.Found> = withContext(Dispatchers.IO) {
        val k = "$api|${g.id}"
        if (!force) topicCache[k]?.let { return@withContext it }
        val t = titles(g)
        val info = data(g.id).value.wikiVerificate.firstOrNull { it.api == api }
        val own = isOwn(api, g)
        GuideTopics.find(GuideTopics.allFor(wiki(api), t, own, info?.pagina), t, wiki(api).site().name, own, api, info?.pagina).also { topicCache[k] = it }
    }

    private val catCache = ConcurrentHashMap<String, List<String>>()
    suspend fun allCategories(api: String): List<String> = withContext(Dispatchers.IO) {
        catCache[api] ?: wiki(api).categories(min = 2, pages = 6).sortedByDescending { it.second }.map { it.first }.also { catCache[api] = it }
    }

    // ---------- filtro per gioco: lo stesso per tutte le ricerche della guida ----------
    private val filters = ConcurrentHashMap<String, GameFilter>()
    private suspend fun game(id: String): Game = repo.games.first().first { it.id == id }
    private fun filter(api: String, g: Game): GameFilter = titles(g).let { t ->
        filters.getOrPut("$api|${g.id}|$t") { GameFilter(wiki(api), t, isOwn(api, g), wiki(api).site().name) }
    }

    /** Cerca nella wiki, separando le pagine di questo gioco da quelle degli altri. Senza rete cerca tra le pagine salvate. */
    suspend fun search(api: String, gameId: String, q: String): GameFilter.Split<MediaWiki.SearchHit> = withContext(Dispatchers.IO) {
        val g = game(gameId)
        runCatching { filter(api, g).search(q) }.getOrElse {
            val l = offline.search(api, q).map { t -> MediaWiki.SearchHit(t, "salvata offline") }
            runCatching { filter(api, g).split(l) { it.title } }.getOrDefault(GameFilter.Split(mine = l))
        }
    }

    /** Pagine salvate sul telefono che contengono le parole scritte, senza quelle di altri giochi. */
    suspend fun searchOffline(api: String, gameId: String, q: String, limit: Int): List<String> = withContext(Dispatchers.IO) {
        val l = offline.search(api, q, limit * 2)
        runCatching { filter(api, game(gameId)).split(l) { it }.shown }.getOrDefault(l).take(limit)
    }

    /** Tutte le categorie della wiki, divise per gioco. */
    suspend fun allCategories(api: String, g: Game): GameFilter.Split<String> = withContext(Dispatchers.IO) {
        val l = allCategories(api)
        runCatching { filter(api, g).names(l) }.getOrDefault(GameFilter.Split(mine = l))
    }

    suspend fun members(gameId: String, api: String, category: String, cont: String?): Pair<GameFilter.Split<MediaWiki.Member>, String?> =
        withContext(Dispatchers.IO) {
            val (l, next) = wiki(api).categoryMembers(category, cont)
            val f = runCatching { filter(api, game(gameId)) }.getOrNull()
            val s = if (f == null || f.isMine(category)) GameFilter.Split(mine = l) else f.split(l, { it.isCategory }) { it.title }
            s to next
        }

    // ---------- indice della wiki (menu, riquadri ed elenchi della pagina del gioco) ----------
    private val indexCache = ConcurrentHashMap<String, WikiIndex.Home>()
    suspend fun wikiHome(api: String, g: Game): WikiIndex.Home = withContext(Dispatchers.IO) {
        val k = "$api|${g.id}"
        indexCache[k] ?: run {
            val d = data(g.id).value
            val page = d.wikiVerificate.firstOrNull { it.api == api }?.pagina ?: d.wikiTitle.takeIf { api == d.wikiApi }
                // wiki scelta a mano: la pagina del gioco si cerca adesso
                ?: runCatching { wiki(api).gamePage(titles(g)) }.getOrNull()
            val home = WikiIndex.load(wiki(api), titles(g), isOwn(api, g), page)
            // se la wiki non ha un menu per questo gioco, valgono i suoi argomenti di Esplora
            val few = home.cards.count { !it.ofSeries } < WikiIndex.FEW
            val more = if (few) runCatching { topics(api, g) }.getOrDefault(emptyList()) else emptyList()
            WikiIndex.withTopics(home, more).also {
                // se la pagina del gioco o gli argomenti non hanno risposto si riprova la prossima volta
                if (it.cards.isNotEmpty() && (page == null || it.page != null)) indexCache[k] = it
            }
        }
    }

    /** Le pagine di una scheda dell'indice, con le miniature. */
    suspend fun indexMembers(gameId: String, api: String, title: String): GameFilter.Split<MediaWiki.Member> = withContext(Dispatchers.IO) {
        val g = game(gameId)
        val card = wikiHome(api, g).cards.firstOrNull { it.title == title } ?: return@withContext GameFilter.Split()
        val l = wiki(api).members(card.entries)
        if (!card.ofSeries) GameFilter.Split(mine = l) else runCatching { filter(api, g).split(l, { it.isCategory }) { it.title } }.getOrDefault(GameFilter.Split(mine = l))
    }

    private val summaries = LruCache<String, Triple<String, String, String?>>(60)
    suspend fun summary(api: String, title: String): Triple<String, String, String?> = withContext(Dispatchers.IO) {
        summaries.get("$api|$title") ?: run {
            // senza rete: dalla copia offline, se c'è
            val r = runCatching { wiki(api).summary(title) }.getOrElse {
                val p = offline.load(api, title) ?: throw it
                Triple(p.title, p.blocks.filterIsInstance<Block.Para>().firstOrNull()?.rich?.text.orEmpty().take(700), null)
            }
            r.also { summaries.put("$api|$title", it) }
        }
    }

    /** Aggiunge pagine alla checklist del gioco (saltando quelle già presenti). -> quante aggiunte */
    suspend fun addToChecklist(gameId: String, titles: List<String>, group: String?): Int {
        var added = 0
        update(gameId) { d ->
            val have = d.checklist.map { (it.pagina ?: it.testo).lowercase() }.toSet()
            val nuove = titles.filter { t -> t.lowercase() !in have }.distinct().map { t ->
                CheckItem(java.util.UUID.randomUUID().toString().take(8), t, false, pagina = t, gruppo = group)
            }
            added = nuove.size
            d.copy(checklist = d.checklist + nuove)
        }
        return added
    }

    // ---------- percorso guidato ----------
    data class PercorsoTrovato(val api: String, val wiki: String, val p: Percorsi.Trovato)

    /** Le soluzioni e gli elenchi di missioni delle wiki del gioco, dal più adatto. */
    suspend fun percorsi(g: Game): List<PercorsoTrovato> = withContext(Dispatchers.IO) {
        val d = data(g.id).value
        val apis = (listOfNotNull(d.wikiApi) + d.wikiTrovate).distinct().take(4)
        var failed = 0
        val l = apis.flatMap { api ->
            val r = runCatching {
                val f = filter(api, g); val name = wiki(api).site().name
                Percorsi.cerca(wiki(api), titles(g), isOwn(api, g)) { t -> f.isMine(t) }.map { PercorsoTrovato(api, name, it) }
            }
            if (r.isFailure) failed++
            r.getOrDefault(emptyList())
        }
        if (l.isEmpty() && apis.isNotEmpty() && failed == apis.size) throw NetError(0, "wiki non raggiungibili")
        l.sortedByDescending { it.p.punti }.distinctBy { x -> x.p.tappe.map { it.titolo } }.take(6)
    }

    suspend fun scegliPercorso(gameId: String, t: PercorsoTrovato) = update(gameId) { d ->
        val n = Percorso(t.p.titolo.substringAfterLast(':').ifBlank { t.p.titolo }, t.p.tappe, t.api, t.p.titolo, spoiler = !t.p.ordinato)
        // quello che è già spuntato nella checklist vale anche qui
        val done = d.checklist.filter { c -> c.fatto }.map { c -> fold(c.pagina ?: c.testo) }.toSet()
        d.copy(percorso = (d.percorso?.aggiornato(n) ?: n).let { p -> p.copy(tappe = p.tappe.map { s -> if (s.chiave in done) s.copy(fatto = true) else s }) })
    }

    private val stepCache = ConcurrentHashMap<String, Percorsi.Dettagli>()
    suspend fun tappa(g: Game, api: String, page: String): Percorsi.Dettagli = withContext(Dispatchers.IO) { stepCache["$api|$page"] ?: Percorsi.dettagli(wiki(api), page, titles(g)).also { stepCache["$api|$page"] = it } }

    /** Segna una cosa fatta ovunque compaia; se non c'era ancora, entra nella checklist nel gruppo [gruppo]. */
    suspend fun segna(gameId: String, nome: String, fatto: Boolean, gruppo: String? = null) = update(gameId) { d ->
        val k = fold(nome)
        val known = d.conosce(nome)
        val base = if (known || gruppo == null) d else d.copy(checklist = d.checklist + CheckItem(java.util.UUID.randomUUID().toString().take(8), nome, fatto, pagina = nome, gruppo = gruppo))
        if (k.isEmpty()) base else base.segna(nome, fatto)
    }

    /** Dove si trova una cosa: la mappa (propria o della wiki) che ha un segnaposto con quel nome. */
    data class SuMappa(val mia: String?, val api: String?, val titolo: String, val segnaposto: String)
    suspend fun cercaSuMappa(g: Game, nome: String): SuMappa? = withContext(Dispatchers.IO) {
        val k = fold(nome.substringBefore('#'))
        fun hit(l: List<InteractiveMap.Marker>) = l.firstOrNull { fold(it.link.substringBefore('#')) == k || fold(it.title) == k }
        val d = data(g.id).value
        d.mappe.firstNotNullOfOrNull { m -> hit(m.segnaposti)?.let { SuMappa(m.id, null, m.nome, it.id) } }?.let { return@withContext it }
        for (api in (listOfNotNull(d.wikiApi) + d.wikiTrovate).distinct().take(3)) {
            val l = runCatching { mapList(api, g) }.getOrDefault(emptyList()).filter { it.ofGame }.sortedByDescending { it.markers }.take(8)
            for (i in l) { val m = runCatching { map(api, i.title) }.getOrNull() ?: continue; hit(m.shown)?.let { return@withContext SuMappa(null, api, i.title, it.id) } }
        }
        null
    }

    // ---------- inquadra lo schermo ----------
    /** Le pagine del gioco nominate in quello che si è letto sullo schermo: prima quelle già note, poi la ricerca nella wiki. */
    suspend fun riconosci(g: Game, righe: List<RigaFoto>): List<Foto.Trovato> = withContext(Dispatchers.IO) {
        val d = data(g.id).value
        val api = d.wikiApi
        val names = d.checklist.mapNotNull { it.pagina } + d.recenti.map { it.substringBefore('#') } + d.salvate + d.percorso?.tappe.orEmpty().mapNotNull { it.pagina?.substringBefore('#') } +
            d.mappe.flatMap { it.segnaposti }.map { m -> m.link.ifEmpty { m.title } } +
            (if (api == null) emptyList() else runCatching { wikiHome(api, g).cards.flatMap { c -> c.entries }.filter { !it.category }.map { it.target } }.getOrDefault(emptyList()))
        val local = Foto.conosciuti(righe, names.filter { !it.startsWith("http") })
        val web = if (api == null) emptyList() else Foto.nellaWiki(net, wiki(api), righe) { l -> runCatching { filter(api, g).split(l) { it }.shown }.getOrDefault(l) }
        (local + web).sortedByDescending { it.punti }.distinctBy { fold(it.nome) }.take(10)
    }

    // ---------- mappe della comunità ----------
    val comuni = MappeComuni(net)
    private var comuniElenco: List<MappeComuni.Voce>? = null
    suspend fun mappeComuni(force: Boolean = false): List<MappeComuni.Voce> = withContext(Dispatchers.IO) { comuniElenco?.takeIf { !force } ?: comuni.elenco().also { comuniElenco = it } }

    /** Aggiunge alle proprie una mappa ricevuta (dalla raccolta o da un file). -> il suo id */
    suspend fun aggiungiComune(gameId: String, m: MappaComune): String = withContext(Dispatchers.IO) {
        val id = "m" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)
        val img = if (m.immagineUrl.isNotEmpty()) MapImages.download(ctx, net.client, m.immagineUrl, id)
        else File(MapImages.dir(ctx), "$id.jpg").let { f -> f.writeBytes(android.util.Base64.decode(m.immagineDati, android.util.Base64.DEFAULT)); "file://" + f.absolutePath }
        // un file rovinato non deve lasciare una mappa che non si apre
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(img.removePrefix("file://"), o)
        if (o.outWidth <= 0) { MapImages.delete(img); error("immagine non valida") }
        update(gameId) { d -> d.copy(mappe = d.mappe + m.personale(id, img)) }
        id
    }

    /** Il file da condividere: l'immagine propria si riduce, quella della wiki resta un indirizzo. */
    suspend fun fileMappa(gameId: String, gioco: String, pm: PersonalMap, autore: String, note: String): File = withContext(Dispatchers.IO) {
        val dati = if (pm.fonte.startsWith("http")) "" else {
            val b = Lettore.carica(ctx, android.net.Uri.parse(pm.immagine), 2048)
            val o = java.io.ByteArrayOutputStream(); b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, o)
            android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP)
        }
        val m = MappaComune.da(pm, gioco, autore, note, dati)
        val dir = File(ctx.cacheDir, "mappe").apply { mkdirs() }; dir.listFiles()?.forEach { it.delete() }
        File(dir, m.nomeFile).apply { writeText(JSON.encodeToString(MappaComune.serializer(), m)) }
    }

    // ---------- mappe personali ----------
    suspend fun wikiMapImages(api: String, g: Game): List<MediaWiki.WikiImage> = withContext(Dispatchers.IO) { gameMapImages(api, g) }

    /** Crea una mappa personale. [image] è uno screenshot della galleria oppure l'immagine della wiki da scaricare. */
    suspend fun createMap(gameId: String, name: String, fromGallery: android.net.Uri?, fromWiki: String?, origin: String? = null): PersonalMap {
        val id = "m" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)
        val file = when {
            fromGallery != null -> MapImages.fromUri(ctx, fromGallery, id)
            fromWiki != null -> MapImages.download(ctx, net.client, fromWiki, id)
            else -> error("nessuna immagine")
        }
        val pm = PersonalMap(id, name.ifBlank { "Mappa" }, file, fonte = fromWiki ?: origin ?: "galleria")
        update(gameId) { it.copy(mappe = it.mappe + pm) }
        return pm
    }

    /**
     * Copia una mappa della wiki tra le mappe personali, con immagine, categorie, segnaposti e quelli già trovati.
     * [into]: mappa personale con la stessa immagine a cui aggiungerli (null = mappa nuova). -> id della mappa
     */
    suspend fun copyWikiMap(gameId: String, api: String, view: InteractiveMap, name: String, hidden: Set<String>, into: String?): String {
        val wikiName = withContext(Dispatchers.IO) { runCatching { wiki(api).site().name }.getOrNull() ?: api.substringAfter("://").substringBefore('/') }
        val source = "$wikiName, ${view.title}"
        val base = data(gameId).value.mappe.firstOrNull { it.id == into } ?: run {
            val id = "m" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)
            PersonalMap(id, name.ifBlank { "Mappa" }, MapImages.download(ctx, net.client, view.imageUrl, id), fonte = view.imageUrl, categorie = PersonalMap.NOTES, wiki = api)
        }
        update(gameId) { d ->
            val cur = d.mappe.firstOrNull { it.id == base.id } ?: base
            val credit = listOfNotNull(cur.origine, source).flatMap { it.split(" + ") }.distinct().joinToString(" + ")
            val next = cur.plus(view) { it.category !in hidden }.copy(wiki = cur.wiki ?: api, origine = credit)
            val had = d.trovati[view.title].orEmpty().toSet()
            val got = view.markers.filter { it.id in had }.map { PersonalMap.copiedId(view, it) }.filter { id -> next.segnaposti.any { it.id == id } }
            d.copy(
                mappe = if (d.mappe.any { it.id == next.id }) d.mappe.map { if (it.id == next.id) next else it } else d.mappe + next,
                trovati = if (got.isEmpty()) d.trovati else d.trovati + (next.foundKey to (d.trovati[next.foundKey].orEmpty() + got).distinct()),
            )
        }
        return base.id
    }

    suspend fun updateMap(gameId: String, mapId: String, f: (PersonalMap) -> PersonalMap) =
        update(gameId) { d -> d.copy(mappe = d.mappe.map { if (it.id == mapId) f(it) else it }) }

    suspend fun deleteMap(gameId: String, mapId: String) {
        val pm = data(gameId).value.mappe.firstOrNull { it.id == mapId } ?: return
        update(gameId) { d -> d.copy(mappe = d.mappe.filter { it.id != mapId }, trovati = d.trovati - pm.foundKey) }
        MapImages.delete(pm.immagine)
    }

    /** Dopo un ripristino da backup l'immagine può mancare: se veniva dalla wiki la si riscarica. */
    suspend fun ensureMapImage(gameId: String, pm: PersonalMap): String? {
        if (MapImages.exists(pm.immagine)) return pm.immagine
        if (!pm.fonte.startsWith("http")) return null
        val f = runCatching { MapImages.download(ctx, net.client, pm.fonte, pm.id) }.getOrNull() ?: return null
        updateMap(gameId, pm.id) { it.copy(immagine = f) }
        return f
    }

    // ---------- siti di mappe (elenco in MapSites): si apre il loro sito, non si copia niente ----------
    /** Esito dell'ultima ricerca sui siti di mappe, per gioco (si mostra sotto la sezione). */
    val mapSiteStatus = MutableStateFlow<Map<String, List<MapSites.Result>>>(emptyMap())

    /** Cerca la pagina del gioco sui siti di mappe e la salva nella guida. -> i link trovati */
    suspend fun findMapSites(g: Game): List<SavedLink> = withContext(Dispatchers.IO) {
        val d = data(g.id).value
        val res = runCatching { MapSites.find(net, listOfNotNull(d.titoloEn, g.titolo).distinct()) }.getOrDefault(emptyList())
        mapSiteStatus.value = mapSiteStatus.value + (g.id to res)
        val found = res.mapNotNull { it.link }
        update(g.id) { cur ->
            cur.copy(
                // i risultati nuovi sostituiscono quelli vecchi dello stesso sito; i siti non raggiunti restano com'erano
                mappeWeb = (found + cur.mappeWeb.filter { old -> res.none { r -> r.site == old.nome && r.status != MapSites.UNREACHABLE } }).distinctBy { it.nome },
                mapGenie = found.firstOrNull { it.nome == "Map Genie" }?.url ?: cur.mapGenie,
                // senza rete la ricerca si rifà alla prossima apertura
                mappeVersione = if (cur.fontiCercate && res.count { it.status == MapSites.UNREACHABLE } * 2 < res.size) MapSites.VERSION else cur.mappeVersione,
            )
        }
        found
    }

    /** Compatibilità: la sola pagina di Map Genie. */
    suspend fun findMapGenie(title: String): String? = withContext(Dispatchers.IO) {
        runCatching { MapSites.find(net, listOf(title)) }.getOrDefault(emptyList()).firstOrNull { it.site == "Map Genie" }?.link?.url
    }

    // ---------- obiettivi Steam ----------
    private val achCache = ConcurrentHashMap<String, Pair<Long, List<SteamAchievements.Ach>>>()
    suspend fun achievements(appid: String, force: Boolean = false): List<SteamAchievements.Ach> = withContext(Dispatchers.IO) {
        achCache[appid]?.takeIf { !force && System.currentTimeMillis() - it.first < 10 * 60_000 }?.let { return@withContext it.second }
        val key = repo.steamKey
        if (key.isEmpty() || repo.steamProfile.isEmpty()) throw SteamLibrary.SteamProblem("Inserisci chiave e profilo Steam in Impostazioni → Libreria Steam")
        val sid = repo.steamId64 ?: SteamLibrary(Net()).resolve(key, repo.steamProfile).also { repo.steamId64 = it }
        SteamAchievements(Net()).load(key, sid, appid).also { achCache[appid] = System.currentTimeMillis() to it }
    }
}
