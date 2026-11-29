package it.backlog.app.data

import android.content.Context
import android.util.LruCache
import it.backlog.core.GameLinks
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.InteractiveMap
import it.backlog.core.JSON
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.SteamAchievements
import it.backlog.core.SteamLibrary
import it.backlog.core.WikiArticle
import it.backlog.core.Wikipedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class GuideRepo(private val ctx: Context, private val repo: Repo) {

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
        if (cur.fontiCercate && !force) return@withContext cur
        val links = runCatching { GameLinks(net).find(g) }.getOrNull()
        val it0 = links?.wikipediaIt ?: runCatching { Wikipedia.search(net, "it", g.titolo) }.getOrNull()
        val en0 = links?.wikipediaEn ?: if (it0 == null) runCatching { Wikipedia.search(net, "en", g.titolo) }.getOrNull() else null
        update(g.id) { d ->
            d.copy(
                wikidata = links?.wikidata ?: d.wikidata,
                wikipediaIt = d.wikipediaIt ?: it0, wikipediaEn = d.wikipediaEn ?: en0,
                wikiApi = d.wikiApi ?: links?.fandomApi, wikiTitle = d.wikiTitle ?: links?.fandomTitle,
                sitoUfficiale = d.sitoUfficiale ?: links?.officialSite,
                fontiCercate = true,
            )
        }
        data(g.id).value
    }

    /** L'utente incolla l'indirizzo di una wiki (qualsiasi pagina): si cerca la sua API. */
    suspend fun setWiki(id: String, url: String): MediaWiki.Site? = withContext(Dispatchers.IO) {
        val w = MediaWiki.discover(net, url) ?: return@withContext null
        val site = w.site()
        wikis[w.api] = w
        update(id) { it.copy(wikiApi = w.api, wikiTitle = null) }
        site
    }

    // ---------- contenuti (in memoria + cache http) ----------
    private val wikis = ConcurrentHashMap<String, MediaWiki>()
    fun wiki(api: String): MediaWiki = wikis.getOrPut(api) { MediaWiki(net, api) }

    private val pages = LruCache<String, MediaWiki.Page>(40)
    suspend fun page(api: String, title: String): MediaWiki.Page = withContext(Dispatchers.IO) {
        pages.get("$api|$title") ?: wiki(api).page(title).also { pages.put("$api|$title", it); pages.put("$api|${it.title}", it) }
    }

    private val maps = LruCache<String, InteractiveMap>(8)
    suspend fun map(api: String, title: String): InteractiveMap = withContext(Dispatchers.IO) {
        maps.get("$api|$title") ?: wiki(api).map(title).also { maps.put("$api|$title", it) }
    }

    private val mapLists = ConcurrentHashMap<String, List<String>>()
    suspend fun mapList(api: String): List<String> = withContext(Dispatchers.IO) { mapLists[api] ?: wiki(api).maps().also { mapLists[api] = it } }

    private val articles = ConcurrentHashMap<String, WikiArticle>()
    suspend fun article(lang: String, title: String): WikiArticle? = withContext(Dispatchers.IO) {
        articles["$lang|$title"] ?: Wikipedia.article(net, lang, title)?.also { articles["$lang|$title"] = it }
    }

    suspend fun fileUrl(api: String, name: String): String? = withContext(Dispatchers.IO) { runCatching { wiki(api).fileUrl(name, 800) }.getOrNull() }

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
