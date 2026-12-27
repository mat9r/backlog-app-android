package it.backlog.core

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Esegue [f] su tutti gli elementi in parallelo; gli errori diventano null. */
internal fun <A, B : Any> List<A>.parallel(threads: Int = 6, f: (A) -> B?): List<B?> {
    if (isEmpty()) return emptyList()
    val ex = Executors.newFixedThreadPool(minOf(threads, size))
    try {
        return map { a -> ex.submit(Callable { runCatching { f(a) }.getOrNull() }) }.map { runCatching { it.get(90, TimeUnit.SECONDS) }.getOrNull() }
    } finally { ex.shutdownNow() }
}

/**
 * Sceglie le fonti della guida di un gioco. Una wiki entra nell'elenco solo se si è VERIFICATO che parla del gioco:
 * o è dedicata proprio a quel gioco, o ha una pagina con il suo titolo. Nel dubbio si scarta.
 */
class SourceFinder(private val net: Net, private val wiki: (String) -> MediaWiki = { MediaWiki(net, it) }) {

    /** Wiki verificata. [own]: dedicata a questo gioco (altrimenti copre una serie). [page]: pagina del gioco. */
    data class Checked(val api: String, val name: String, val own: Boolean, val page: String?, val articles: Int, val score: Int)

    data class Sources(
        val links: GameLinks.Links?, val titles: List<String>, val wikipediaIt: String?, val wikipediaEn: String?,
        val wikis: List<Checked>,
        /** false = la rete non ha risposto: conviene riprovare più tardi */
        val reached: Boolean,
    )

    fun find(g: Game, titleEn: String? = null, extraApis: List<String> = emptyList()): Sources {
        val linksR = runCatching { GameLinks(net).find(g, listOfNotNull(titleEn)) }
        val links = linksR.getOrNull()
        val titles = listOfNotNull(links?.labelEn, titleEn, links?.label, g.titolo).map { cleanTitle(it) }.filter { it.isNotBlank() }.distinctBy { titleKey(it) }
        fun wp(lang: String) = titles.firstNotNullOfOrNull { t -> runCatching { Wikipedia.search(net, lang, t) }.getOrNull() }
        val it0 = links?.wikipediaIt ?: wp("it")
        val en0 = links?.wikipediaEn ?: wp("en")
        val wikis = wikis(titles, links, extraApis)
        return Sources(links, titles, it0, en0, wikis, linksR.isSuccess || it0 != null || en0 != null || wikis.isNotEmpty())
    }

    /** Tutte le wiki candidate (Wikidata, wiki di serie, indirizzi probabili), verificate e in ordine di utilità. */
    fun wikis(titles: List<String>, links: GameLinks.Links?, extraApis: List<String> = emptyList()): List<Checked> {
        val fromWd = links?.fandomApis.orEmpty() + listOfNotNull(links?.fandomApi)
        val series = titles.flatMap { WebWikis.seriesWikis(it) }.distinct().parallel { MediaWiki.discover(net, it)?.api }.filterNotNull()
        val guessed = titles.flatMap { WikiFinder.candidates(it) }
        val apis = (extraApis + fromWd + series + guessed).distinct().take(40)
        val trusted = (fromWd + series).toSet()
        return apis.parallel(10) { api -> check(api, titles, api in trusted, if (links != null && api == links.fandomApi) links.fandomTitle else null) }
            .filterNotNull().sortedByDescending { it.score }.distinctBy { java.net.URI(it.api).host + java.net.URI(it.api).path.substringBefore("api.php") }.take(6)
    }

    /** Controlla una wiki: null se non risponde, è vuota, è un'altra (reindirizzata) o non parla del gioco. */
    fun check(api: String, titles: List<String>, trusted: Boolean = false, knownPage: String? = null): Checked? {
        // su una wiki generica ("Video Game Databank") una pagina sul gioco non basta a farne una guida
        if (GameLinks.isGeneric(api)) return null
        val w = wiki(api)
        val s = w.site()
        val host = java.net.URI(api).host
        // un indirizzo Fandom inesistente finisce su Community Central, uno rinominato su un'altra wiki
        val real = runCatching { java.net.URI(s.base).host }.getOrNull() ?: host
        if (real.startsWith("community.fandom") && !host.startsWith("community.")) return null
        if (s.lang.isNotEmpty() && !(s.lang.startsWith("en") || s.lang.startsWith("it"))) return null
        val name = s.name.replace(Regex("(?i)\\b(wiki|fandom|encyclopedia|wikia|official|the)\\b"), " ")
        val own = titles.any { titleSimilarity(name, it) >= 0.99 }
        val articles = w.articleCount()
        if (articles < 15) return null
        val page = w.gamePage(titles + listOfNotNull(knownPage))
        if (!own && page == null) return null
        val size = (Math.log10(articles + 1.0) * 14).toInt()
        val score = (if (own) 40 else 0) + (if (page != null) 25 else 0) + size + (if (trusted) 8 else 0) - (if (s.lang.startsWith("it")) 15 else 0)
        return Checked(api, s.name, own, page, articles, score)
    }
}
