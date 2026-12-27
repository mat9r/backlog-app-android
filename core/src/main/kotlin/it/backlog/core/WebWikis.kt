package it.backlog.core

import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Wiki che non si possono leggere nell'app (non sono MediaWiki: Fextralife, Game8, IGN…):
 * si aprono nel browser interno, con il sito originale. Qui solo il riconoscimento e la ricerca dell'indirizzo.
 */
object WebWikis {
    private val KNOWN = listOf(
        "wiki.fextralife.com" to "Fextralife", "game8.co" to "Game8", "ign.com" to "IGN Wiki", "gamerguides.com" to "Gamer Guides",
        "gamefaqs.gamespot.com" to "GameFAQs", "powerpyx.com" to "PowerPyx", "neoseeker.com" to "Neoseeker", "thegamer.com" to "TheGamer",
        "polygon.com" to "Polygon", "eurogamer.net" to "Eurogamer", "gamerant.com" to "Game Rant", "serebii.net" to "Serebii",
    )

    /** Nome leggibile della wiki da un indirizzo: "eldenring.wiki.fextralife.com" -> "Fextralife (eldenring)". */
    fun label(url: String): String {
        val host = runCatching { java.net.URI(url.trim().let { if (it.startsWith("http")) it else "https://$it" }).host.removePrefix("www.") }.getOrDefault(url)
        val k = KNOWN.firstOrNull { host == it.first || host.endsWith("." + it.first) }
        return when {
            k == null -> host
            host.endsWith(".wiki.fextralife.com") -> "Fextralife (" + host.removeSuffix(".wiki.fextralife.com") + ")"
            else -> k.second
        }
    }

    /**
     * Grandi wiki MediaWiki di serie con un indirizzo proprio (non indovinabile dal titolo): si provano da sole.
     * Chiave = parole che devono comparire nel titolo del gioco.
     */
    val SERIES_WIKIS = listOf(
        "monster hunter" to "https://monsterhunterwiki.org/wiki/Main_Page",
        "zelda" to "https://zeldawiki.wiki/wiki/Main_Page",
        "pokemon" to "https://bulbapedia.bulbagarden.net/wiki/Main_Page",
        "mario" to "https://www.mariowiki.com/Main_Page",
        "luigi" to "https://www.mariowiki.com/Main_Page", "yoshi" to "https://www.mariowiki.com/Main_Page", "wario" to "https://www.mariowiki.com/Main_Page",
        "hollow knight" to "https://hollowknight.wiki/mw/api.php", "silksong" to "https://hollowknight.wiki/mw/api.php",
        "baldur s gate 3" to "https://bg3.wiki/", "factorio" to "https://wiki.factorio.com/", "balatro" to "https://balatrowiki.org/",
        "portal" to "https://theportalwiki.com/wiki/Main_Page", "team fortress" to "https://wiki.teamfortress.com/wiki/Main_Page",
        "undertale" to "https://undertale.wiki/", "fallout" to "https://fallout.wiki/",
        "elder scrolls" to "https://en.uesp.net/wiki/Main_Page", "skyrim" to "https://en.uesp.net/wiki/Main_Page",
        "persona" to "https://megatenwiki.com/wiki/Main_Page", "shin megami tensei" to "https://megatenwiki.com/wiki/Main_Page", "metaphor refantazio" to "https://megatenwiki.com/wiki/Main_Page",
        "animal crossing" to "https://nookipedia.com/wiki/Main_Page",
        "minecraft" to "https://minecraft.wiki/",
        "stardew" to "https://stardewvalleywiki.com/Stardew_Valley_Wiki",
        "fire emblem" to "https://fireemblemwiki.org/wiki/Main_Page",
        "kirby" to "https://wikirby.com/wiki/Kirby_Wiki",
        "metroid" to "https://www.metroidwiki.org/wiki/Main_Page",
        "xenoblade" to "https://www.xenoserieswiki.org/wiki/Main_Page",
        "splatoon" to "https://splatoonwiki.org/wiki/Main_Page",
        "smash bros" to "https://www.ssbwiki.com/",
        "pikmin" to "https://www.pikminwiki.com/",
        "donkey kong" to "https://donkeykong.fandom.com/wiki/Donkey_Kong_Wiki",
        "kingdom hearts" to "https://www.khwiki.com/",
        "dragon quest" to "https://dragon-quest.org/wiki/Main_Page",
        "final fantasy" to "https://finalfantasywiki.com/wiki/Main_Page",
    )

    /** Siti-guida noti che non sono MediaWiki (si aprono nel browser interno), per serie. */
    val SERIES_WEB = listOf(
        "monster hunter stories 3" to SavedLink("Monster Buddy (MHS3)", "https://monsterbuddy.app/3/monsters"),
        "monster hunter stories 2" to SavedLink("Monster Buddy (MHS2)", "https://monsterbuddy.app/"),
        "pokemon" to SavedLink("Serebii", "https://www.serebii.net/"),
    )

    private fun matches(title: String, key: String) = (" " + fold(title) + " ").contains(" $key")

    fun seriesWikis(title: String): List<String> = SERIES_WIKIS.filter { matches(title, it.first) }.map { it.second }
    fun seriesWeb(title: String): List<SavedLink> = SERIES_WEB.filter { matches(title, it.first) }.map { it.second }

    fun normalize(url: String) = url.trim().let { if (it.startsWith("http")) it else "https://$it" }

    /** Wiki di Fextralife per il gioco (es. eldenring.wiki.fextralife.com), se esiste. */
    fun findFextralife(net: Net, titles: List<String>): SavedLink? {
        val client = net.client.newBuilder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()
        val slugs = LinkedHashSet<String>()
        for (t in titles.filter { it.isNotBlank() }) {
            val full = baseTitle(t); val head = baseTitle(t.split(Regex("[:–—]| - "))[0])
            listOf(full, full.removePrefix("the legend of "), head).forEach { b -> b.replace(" ", "").takeIf { it.length >= 4 }?.let(slugs::add) }
        }
        for (sl in slugs.take(4)) {
            val url = "https://$sl.wiki.fextralife.com/"
            val ok = runCatching {
                client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
                    r.code == 200 && r.request.url.host == "$sl.wiki.fextralife.com"
                }
            }.getOrDefault(false)
            if (ok) return SavedLink(label(url), url)
        }
        return null
    }
}
