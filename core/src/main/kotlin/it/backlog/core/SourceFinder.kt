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
    )

    fun find(g: Game, titleEn: String? = null, extraApis: List<String> = emptyList()): Sources {
        val linksR = runCatching { GameLinks(net).find(g, listOfNotNull(titleEn)) }
        val links = linksR.getOrNull()
        val titles = listOfNotNull(links?.labelEn, titleEn, links?.label, g.titolo).map { cleanTitle(it) }.filter { it.isNotBlank() }.distinctBy { titleKey(it) }
        // se Wikidata conosce la voce in una lingua, l'altra non esiste: cercarla darebbe la voce di un altro gioco
        val known = links?.wikipediaIt != null || links?.wikipediaEn != null
        val it0 = links?.wikipediaIt ?: if (known) null else Wikipedia.best(net, "it", titles)
        val en0 = links?.wikipediaEn ?: if (known) null else Wikipedia.best(net, "en", titles)
        val wikis = wikis(titles, links, extraApis)
        return Sources(links, titles, it0, en0, wikis, linksR.isSuccess || it0 != null || en0 != null || wikis.isNotEmpty())
    }

    /** Tutte le wiki candidate (Wikidata, wiki di serie, indirizzi probabili), verificate e in ordine di utilità. */
    fun wikis(titles: List<String>, links: GameLinks.Links?, extraApis: List<String> = emptyList()): List<Checked> {
        val fromWd = links?.fandomApis.orEmpty() + listOfNotNull(links?.fandomApi)
        val series = titles.flatMap { WebWikis.seriesWikis(it) }.distinct().parallel { MediaWiki.discover(net, it)?.api }.filterNotNull()
        val guessed = titles.flatMap { WikiFinder.candidates(it) }
        val apis = (extraApis + fromWd + series + guessed).distinct().take(44)
        val trusted = (fromWd + series).toSet()
        val ok = apis.parallel(8) { api -> check(api, titles, api in trusted, if (links != null && api == links.fandomApi) links.fandomTitle else null) }
            .filterNotNull().sortedByDescending { it.score }.distinctBy { it.api }.distinctBy { it.name + it.articles }
        // tra le migliori decide il contenuto: vince la wiki con più argomenti proprio di questo gioco
        val top = ok.take(3).parallel(3) { c ->
            if (c.own) return@parallel c
            val w = wiki(c.api)
            val n = runCatching { GuideTopics.find(GuideTopics.allFor(w, titles, false, c.page), titles, c.name, false, c.api).count { !it.ofSeries } }.getOrDefault(0)
            c.copy(specific = n, score = c.score + n * 5)
        }
        // una wiki che non c'entra né per nome né per contenuto (es. una raccolta di loghi) non serve
        return (top.filterNotNull() + ok.drop(3)).filter { it.own || it.specific > 0 || GameIdentity(titles, it.name, it.api).overlap() > 0.0 }
            .sortedByDescending { it.score }.take(5)
    }

    /** Controlla una wiki: null se non risponde, è vuota, è un'altra (reindirizzata) o non parla del gioco. */
    fun check(api: String, titles: List<String>, trusted: Boolean = false, knownPage: String? = null): Checked? {
        // su una wiki generica ("Video Game Databank") una pagina sul gioco non basta a farne una guida
        if (GameLinks.isGeneric(api)) return null
        val s = wiki(api).site()
        val host = java.net.URI(api).host
        // un indirizzo Fandom inesistente finisce su Community Central, uno rinominato sulla wiki vera: si usa quello vero
        val real = runCatching { java.net.URI(s.base).host }.getOrNull() ?: host
        val api2 = if (real != host && real.endsWith(".fandom.com")) api.replaceFirst(host, real) else api
        if (GameLinks.isGeneric(api2)) return null
        if (s.lang.isNotEmpty() && !(s.lang.startsWith("en") || s.lang.startsWith("it"))) return null
        val w = wiki(api2)
        val name = s.name.replace(Regex("(?i)\\b(wiki|fandom|encyclopedia|wikia|official)\\b"), " ")
        val own = titles.any { titleSimilarity(name, it) >= 0.99 }
        val articles = w.articleCount()
        if (articles < 15) return null
        val page = w.gamePage(titles + listOfNotNull(knownPage))
        // un nome uguale non basta se la wiki è minuscola e non ha nemmeno la pagina del gioco
        if (page == null && (!own || articles < 100)) return null
        // la grandezza conta fino a un certo punto: un'enciclopedia enorme non è una guida migliore
        val size = (Math.log10(minOf(articles, 500) + 1.0) * 14 + Math.log10(articles + 1.0) * 2).toInt()
        val score = (if (own) 30 else 0) + 25 + (GameIdentity(titles, s.name, api2).overlap() * 40).toInt() + size +
            (if (trusted) 8 else 0) - (if (articles < 100) 25 else 0) - (if (s.lang.startsWith("it") && api2.contains("/it/")) 20 else 0)
        return Checked(api2, s.name, own, page, articles, score)
    }
}
