package it.backlog.core

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Esegue [f] su tutti gli elementi in parallelo; gli errori diventano null. */
internal fun <A, B : Any> List<A>.parallel(threads: Int = 6, seconds: Long = 90, f: (A) -> B?): List<B?> {
    if (isEmpty()) return emptyList()
    val ex = Executors.newFixedThreadPool(minOf(threads, size))
    try {
        return map { a -> ex.submit(Callable { runCatching { f(a) }.getOrNull() }) }.map { runCatching { it.get(seconds, TimeUnit.SECONDS) }.getOrNull() }
    } finally { ex.shutdownNow() }
}

/**
 * Sceglie le fonti della guida di un gioco. Una wiki entra nell'elenco solo se si è VERIFICATO che parla del gioco:
 * o è dedicata proprio a quel gioco, o ha una pagina con il suo titolo. Nel dubbio si scarta.
 */
class SourceFinder(private val net: Net, private val wiki: (String) -> MediaWiki = { MediaWiki(net, it) }) {

    /**
     * Wiki verificata. [own]: dedicata a questo gioco (altrimenti copre una serie). [page]: pagina del gioco.
     * [specific]: quanti argomenti ha proprio di questo gioco.
     */
    data class Checked(val api: String, val name: String, val own: Boolean, val page: String?, val articles: Int, val score: Int, val specific: Int = 0)

    data class Sources(
        val links: GameLinks.Links?, val titles: List<String>, val wikipediaIt: String?, val wikipediaEn: String?,
        val wikis: List<Checked>,
        /** false = la rete non ha risposto: conviene riprovare più tardi */
        val reached: Boolean,
        /** wiki esaminate e scartate, con il motivo */
        val rejected: Map<String, String> = emptyMap(),
    )

    private val why = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun no(api: String, reason: String): Checked? { why[api] = reason; return null }

    /** true se qualche wiki ha detto "troppe richieste" o è caduta la connessione durante la ricerca */
    @Volatile private var busy = false

    fun find(g: Game, titleEn: String? = null, extraApis: List<String> = emptyList()): Sources {
        why.clear()
        // decide il titolo scritto dall'utente. Quello inglese salvato in passato può essere sbagliato: serve solo se il
        // primo non basta e se ha gli stessi numeri ("Minecraft Dungeons" non è "Minecraft Dungeons 2")
        val old = titleEn?.takeIf { sameNumbers(it, g.titolo) }
        val linksR = runCatching { GameLinks(net).find(g) ?: old?.let { GameLinks(net).find(g, listOf(it)) } }
        val links = linksR.getOrNull()
        val titles = listOfNotNull(links?.labelEn, old.takeIf { links == null }, links?.label, g.titolo).map { cleanTitle(it) }.filter { it.isNotBlank() }.distinctBy { titleKey(it) }
        // se Wikidata conosce la voce in una lingua, l'altra non esiste: cercarla darebbe la voce di un altro gioco
        val known = links?.wikipediaIt != null || links?.wikipediaEn != null
        // (salvo un rinvio: su Wikipedia "Persona 5 Royal" porta alla voce "Persona 5", che ne parla)
        val it0 = links?.wikipediaIt ?: Wikipedia.redirect(net, "it", titles) ?: if (known) null else Wikipedia.best(net, "it", titles)
        val en0 = links?.wikipediaEn ?: Wikipedia.redirect(net, "en", titles) ?: if (known) null else Wikipedia.best(net, "en", titles)
        busy = false
        val wikis = wikis(titles, links, extraApis)
        // se una wiki non ha risposto e non se ne è trovata nessuna, la ricerca non vale come definitiva
        // e nemmeno se Wikidata e Wikipedia hanno rifiutato tutto: le wiki trovate si usano, ma la prossima volta si riprova
        val reached = !(busy && wikis.none { it.own || it.specific > 0 }) && (linksR.isSuccess || it0 != null || en0 != null)
        return Sources(links, titles, it0, en0, wikis, reached, why.toMap())
    }

    /** Tutte le wiki candidate (Wikidata, wiki di serie, indirizzi probabili), verificate e in ordine di utilità. */
    fun wikis(titles: List<String>, links: GameLinks.Links?, extraApis: List<String> = emptyList()): List<Checked> {
        val fromWd = links?.fandomApis.orEmpty() + listOfNotNull(links?.fandomApi)
        val series = titles.flatMap { WebWikis.seriesWikis(it) }.distinct().parallel(6, 12) { MediaWiki.discover(net, it)?.api }.filterNotNull()
        val trusted = (fromWd + series).toSet()
        fun checkAll(l: List<String>) = l.distinct().parallel(6) { api ->
            try { check(api, titles, api in trusted, listOfNotNull(links?.fandomTitle.takeIf { api == links?.fandomApi }, links?.wikipediaEn?.substringBefore(" ("))) }
            catch (e: NetError) { if (e.code == 429 || e.code >= 500 || e.code == 0 && api in trusted) busy = true; null }
        }.filterNotNull()
        // prima le fonti sicure e i due indirizzi più probabili; altri tentativi solo se non basta. Ogni richiesta in meno
        // conta: Fandom blocca per un po' chi ne fa troppe.
        val guesses = titles.flatMap { WikiFinder.candidates(it) }.distinct()
        fun enough(l: List<Checked>) = l.any { it.own && it.articles >= 100 || it.score >= 100 }
        val asked = LinkedHashSet<String>()
        var ok = emptyList<Checked>()
        for (step in listOf(extraApis + fromWd + series + guesses.take(2), guesses.take(8), guesses.take(28))) {
            ok = ok + checkAll(step.filter { asked.add(it) })
            if (enough(ok) || busy) break
        }
        ok = ok.sortedByDescending { it.score }.distinctBy { it.api }.distinctBy { it.name + it.articles }
        // tra le migliori decide il contenuto: vince la wiki con più argomenti proprio di questo gioco
        val top = ok.take(3).parallel(3) { c ->
            if (c.own) return@parallel c
            val w = wiki(c.api)
            val n = runCatching { GuideTopics.find(GuideTopics.allFor(w, titles, false, c.page), titles, c.name, false, c.api, c.page).count { !it.ofSeries } }.getOrDefault(0)
            c.copy(specific = n, score = c.score + n * 5)
        }
        // una wiki che non c'entra né per nome né per contenuto (es. una raccolta di loghi) non serve
        return (top.filterNotNull() + ok.drop(3)).filter { it.own || it.specific > 0 || GameIdentity(titles, it.name, it.api).overlap() > 0.0 }
            .sortedByDescending { it.score }.take(5)
    }

    /** Controlla una wiki: null se non risponde, è vuota, è un'altra (reindirizzata) o non parla del gioco. */
    fun check(api: String, titles: List<String>, trusted: Boolean = false, knownPages: List<String> = emptyList()): Checked? {
        // su una wiki generica ("Video Game Databank") una pagina sul gioco non basta a farne una guida
        if (GameLinks.isGeneric(api)) return no(api, "generica")
        val s = wiki(api).site()
        val host = java.net.URI(api).host
        // un indirizzo Fandom inesistente finisce su Community Central, uno rinominato sulla wiki vera: si usa quello vero
        val real = runCatching { java.net.URI(s.base).host }.getOrNull() ?: host
        val api2 = if (real != host && real.endsWith(".fandom.com")) api.replaceFirst(host, real) else api
        if (GameLinks.isGeneric(api2)) return no(api, "generica")
        if (s.lang.isNotEmpty() && !(s.lang.startsWith("en") || s.lang.startsWith("it"))) return no(api, "lingua ${s.lang}")
        val w = wiki(api2)
        val label = java.net.URI(api2).host.removePrefix("www.").substringBefore('.').replace("-", "")
        val own = isOwn(s.name, titles) || titles.any { baseTitle(it).replace(" ", "") == label } || runCatching { onlyGame(w, s.name, titles) }.getOrDefault(false)
        val articles = w.articleCount()
        if (articles < 15) return no(api, "$articles articoli")
        val page = w.gamePage((titles + knownPages).distinct())
            // la wiki della serie può parlare di un seguito senza una pagina con il suo titolo esatto
            ?: titles.takeIf { l -> !own && isOwn(s.name, l.mapNotNull(GameIdentity::seriesName)) }?.firstNotNullOfOrNull { t -> runCatching { w.pageNaming(t) }.getOrNull() }
        // un nome uguale non basta se la wiki è minuscola e non ha nemmeno la pagina del gioco; un indirizzo uguale mai
        // ("judgment.fandom.com" è di "Judgment: Apocalypse Survival Simulation")
        if (page == null && (!isOwn(s.name, titles) || articles < 100)) return no(api, "${s.name}: nessuna pagina del gioco")
        // la grandezza conta fino a un certo punto: un'enciclopedia enorme non è una guida migliore
        val size = (Math.log10(minOf(articles, 500) + 1.0) * 14 + Math.log10(articles + 1.0) * 2).toInt()
        val score = (if (own) 30 else 0) + 25 + (GameIdentity(titles, s.name, api2).overlap() * 40).toInt() + size +
            (if (trusted) 8 else 0) - (if (articles < 100) 25 else 0) - (if (s.lang.startsWith("it") && api2.contains("/it/")) 20 else 0)
        return Checked(api2, s.name, own, page, articles, score)
    }

    /**
     * "Clair Obscur Wiki" per "Clair Obscur: Expedition 33": porta solo la prima parte del titolo, ma se quella pagina non
     * esiste o rimanda al gioco stesso non è una serie. ("Hollow Knight" invece è un altro gioco rispetto a Silksong.)
     */
    private fun onlyGame(w: MediaWiki, siteName: String, titles: List<String>): Boolean = titles.any { t ->
        val head = t.split(Regex("[:–—]| - "))[0].trim()
        if (head == t.trim() || !isOwn(siteName, listOf(head))) return@any false
        val game = w.resolve(t) ?: return@any false
        val h = w.resolve(head)
        (h == null || h == game) && w.searchTitles("intitle:\"$head\"", 0).first.none { x -> x.startsWith("$head ") && x.removePrefix("$head ").matches(Regex("(\\d+|II+|IV|V)\\b.*")) }
    }

    companion object {
        /** Il nome della wiki è quello del gioco: "Hades Wiki" per Hades, ma non per Hades II. */
        fun isOwn(siteName: String, titles: List<String>): Boolean {
            val name = siteName.replace(Regex("(?i)\\b(wiki|fandom|encyclopedia|wikia|official)\\b"), " ")
            return titles.any { titleSimilarity(name, it) >= 0.99 }
        }
    }
}

/**
 * Mette nella guida le fonti appena trovate. Le wiki trovate in passato e non confermate spariscono; quella in uso resta
 * se l'ha scelta l'utente o se la guida contiene già pagine prese da lì (checklist, preferiti, segnaposti).
 */
fun GuideData.withSources(s: SourceFinder.Sources, web: List<SavedLink>, version: Int): GuideData {
    val ok = s.wikis.map { WikiInfo(it.api, it.name, it.own, it.page) }
    // la guida era di un altro gioco? (titolo inglese salvato da una versione vecchia che si confondeva)
    val oldOk = titoloEn == null || s.titles.any { sameNumbers(it, titoloEn) }
    val newEn = s.links?.labelEn ?: titoloEn?.takeIf { oldOk }
    val changed = titoloEn != null && newEn?.let { arabic(titleKey(it)) } != arabic(titleKey(titoloEn))
    val used = salvate.isNotEmpty() || trovati.isNotEmpty() || checklist.any { it.pagina != null } || diario.any { it.pagina != null }
    val keep = wikiApi?.takeIf { wikiScelta || (used || ok.isEmpty()) && it !in s.rejected }
    val api = keep ?: ok.firstOrNull()?.api
    // senza risposte dalla rete non si butta via niente
    val found = if (ok.isEmpty() && !s.reached) wikiTrovate else (listOfNotNull(keep) + ok.map { it.api }).distinct()
    return copy(
        wikiApi = api, wikiTrovate = found, wikiVerificate = ok.ifEmpty { wikiVerificate },
        // la pagina verificata vince su quella salvata, che poteva essere di un altro gioco
        wikiTitle = ok.firstOrNull { it.api == api }?.pagina ?: wikiTitle?.takeIf { api == wikiApi && !changed },
        wikiWeb = (wikiWeb + web).distinctBy { it.url },
        wikidata = s.links?.wikidata ?: wikidata?.takeIf { !changed },
        // una voce sbagliata trovata in passato viene corretta (o tolta), se la ricerca ha avuto risposta
        wikipediaIt = if (s.wikipediaIt != null || s.wikipediaEn != null) s.wikipediaIt else wikipediaIt,
        wikipediaEn = if (s.wikipediaIt != null || s.wikipediaEn != null) s.wikipediaEn else wikipediaEn,
        sitoUfficiale = if (changed) s.links?.officialSite else sitoUfficiale ?: s.links?.officialSite,
        titoloEn = newEn,
        // anche le mappe web erano cercate con il titolo sbagliato (quelle salvate dall'utente restano)
        mappeWeb = if (changed) emptyList() else mappeWeb, mapGenie = mapGenie.takeIf { !changed },
        fontiCercate = s.reached, fontiVersione = if (s.reached) version else fontiVersione,
    )
}
