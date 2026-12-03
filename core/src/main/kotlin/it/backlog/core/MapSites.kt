package it.backlog.core

import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Siti specializzati in mappe interattive (Map Genie, Wand, IGN Maps). L'app NON copia i loro dati:
 * legge solo l'elenco pubblico dei giochi di ogni sito per trovare la pagina giusta, e la apre nel browser interno.
 */
object MapSites {
    data class Site(val name: String, val index: String, val linkRx: Regex, val url: (String) -> String)

    /** Esito della ricerca su un sito: trovato (con link), non presente, oppure sito non raggiungibile. */
    data class Result(val site: String, val link: SavedLink?, val status: String)

    private val NOT_GAMES = setOf(
        "login", "register", "pro", "about", "contact", "privacy", "terms", "faq", "blog", "news", "maps", "games", "search",
        "account", "settings", "upgrade", "api", "static", "assets", "images", "img", "css", "js", "app", "apps", "download", "discord",
        "en", "es", "fr", "de", "it", "ja", "ko", "pt", "ru", "zh", "hi", "th", "pl", "tr", "cookie-policy", "sitemap",
    )

    val SITES = listOf(
        Site("Map Genie", "https://mapgenie.io/", Regex("(?:https?://mapgenie\\.io)?/([a-z0-9]+(?:-[a-z0-9]+)*)(?:/maps/[a-z0-9-]+)?[\"'/?#]")) { "https://mapgenie.io/$it" },
        Site("Wand", "https://wand.com/maps", Regex("/maps/([a-z0-9]+(?:-[a-z0-9]+)+)")) { "https://wand.com/maps/$it" },
        Site("IGN Maps", "https://www.ign.com/maps", Regex("/maps/([a-z0-9]+(?:-[a-z0-9]+)*)")) { "https://www.ign.com/maps/$it" },
    )

    /** Gli identificativi dei giochi presenti nella pagina-elenco di un sito (anche dentro i dati JSON della pagina). */
    fun parseIndex(site: Site, html: String): Set<String> =
        site.linkRx.findAll(html.replace("\\/", "/")).map { it.groupValues[1] }
            .filter { it.length >= 3 && it !in NOT_GAMES && !it.all(Char::isDigit) }.toCollection(LinkedHashSet())

    private val STOP = setOf("the", "of", "and", "a", "an", "edition", "remastered", "deluxe", "complete", "definitive", "nintendo", "switch", "2", "game")

    /** Quanto un identificativo ("monster-hunter-stories-3") somiglia ai titoli del gioco: 0..1. */
    fun score(slug: String, titles: List<String>): Double {
        val s = slug.split('-').filter { it !in STOP }.toSet()
        if (s.isEmpty()) return 0.0
        var best = 0.0
        for (t in titles) {
            val full = baseTitle(t).split(" ").filter { it.isNotEmpty() && it !in STOP }.toSet()
            if (full.isEmpty()) continue
            val inter = (s intersect full).size.toDouble()
            // tutte le parole dell'identificativo devono essere nel titolo, e il titolo non deve avere molte parole in più
            // ("hollow-knight" non è "Hollow Knight: Silksong")
            val v = if (inter < s.size) inter / s.size * 0.5 else inter / maxOf(full.size, s.size).toDouble()
            best = maxOf(best, v)
        }
        return best
    }

    fun bestMatch(slugs: Collection<String>, titles: List<String>): String? =
        slugs.map { it to score(it, titles) }.filter { it.second >= 0.74 }.maxWithOrNull(compareBy({ it.second }, { it.first.length }))?.first

    /** "Monster Hunter Stories 3: Twisted Reflection" -> monster-hunter-stories-3-twisted-reflection, monster-hunter-stories-3 … */
    fun slugs(titles: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (t in titles.filter { it.isNotBlank() }) {
            val full = baseTitle(t)
            val head = baseTitle(t.split(Regex("[:–—]| - "))[0])
            for (b in listOf(full, full.removePrefix("the legend of "), head, head.removePrefix("the legend of "))) {
                val s = b.trim().replace(Regex("\\s+"), "-")
                if (s.length >= 3) out += s
            }
            if (full.startsWith("the legend of zelda")) out += full.removePrefix("the legend of ").replace(' ', '-')
        }
        return out.take(6)
    }

    /** Cerca il gioco su tutti i siti: prima nell'elenco dei giochi del sito, poi provando gli indirizzi più probabili. */
    fun find(net: Net, titles: List<String>): List<Result> {
        val client = net.client.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build()
        fun get(url: String): Pair<Int, String>? = runCatching {
            client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Accept", "text/html").header("Accept-Language", "en-US,en;q=0.9").build())
                .execute().use { r -> r.code to (if (r.code == 200) r.body?.string().orEmpty() else "") }
        }.getOrNull()
        return SITES.map { site ->
            val idx = get(site.index)
            val slugsInIndex = if (idx?.first == 200) parseIndex(site, idx.second) else emptySet()
            if (slugsInIndex.size >= 10) {
                val m = bestMatch(slugsInIndex, titles)
                return@map if (m != null) Result(site.name, SavedLink(site.name, site.url(m)), "trovato")
                else Result(site.name, null, "non ha questo gioco")
            }
            // elenco non leggibile: si provano gli indirizzi più probabili
            var reached = idx != null
            for (sl in slugs(titles)) {
                val r = get(site.url(sl)) ?: continue
                reached = true
                if (r.first == 200) return@map Result(site.name, SavedLink(site.name, site.url(sl)), "trovato")
            }
            Result(site.name, null, if (reached) "non trovato" else "sito non raggiungibile")
        }
    }
}
