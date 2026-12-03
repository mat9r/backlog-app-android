package it.backlog.core

import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Siti specializzati in mappe interattive (Map Genie, Wand, IGN Maps). L'app NON copia i loro dati:
 * controlla solo se esiste la pagina del gioco e la apre nel browser interno, con il sito originale.
 */
object MapSites {
    data class Site(val name: String, val url: (String) -> String)

    val SITES = listOf(
        Site("Map Genie") { "https://mapgenie.io/$it" },
        Site("Wand") { "https://wand.com/maps/$it" },
        Site("IGN Maps") { "https://www.ign.com/maps/$it" },
    )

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
            // Map Genie usa spesso "zelda-…" senza "the-legend-of-"
            if (full.startsWith("the legend of zelda")) out += full.removePrefix("the legend of ").replace(' ', '-')
        }
        return out.take(6)
    }

    /** Le pagine dei siti di mappe che esistono per il gioco (una per sito). */
    fun find(net: Net, titles: List<String>): List<SavedLink> {
        val client = net.client.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
        val slugs = slugs(titles)
        val out = ArrayList<SavedLink>()
        for (site in SITES) {
            for (sl in slugs) {
                val url = site.url(sl)
                val ok = runCatching {
                    client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Accept", "text/html").build()).execute().use { r ->
                        // deve rispondere 200 e restare sulla pagina del gioco (un rinvio alla home vuol dire "non c'è")
                        r.code == 200 && r.request.url.encodedPath.contains(sl)
                    }
                }.getOrDefault(false)
                if (ok) { out += SavedLink(site.name, url); break }
            }
        }
        return out
    }
}
