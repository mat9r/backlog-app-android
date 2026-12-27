package it.backlog.core

/**
 * Trova le wiki di un gioco su Fandom e su wiki.gg (dove si sono spostate molte comunità),
 * provando gli indirizzi più probabili e tenendo solo le wiki che rispondono e il cui nome somiglia al gioco.
 */
object WikiFinder {

    data class Found(val api: String, val name: String, val host: String)

    /** Nomi brevi probabili della wiki: "Hollow Knight: Silksong" -> silksong, hollowknightsilksong, hollowknight… */
    fun slugs(rawTitle: String): List<String> {
        // come negli indirizzi: "Assassin's Creed" -> assassinscreed, "Ratchet & Clank" -> ratchetandclank
        val title = rawTitle.replace("'", "").replace("’", "").replace("&", " and ")
        val full = baseTitle(title)
        val head = baseTitle(title.split(Regex("[:–—]| - "))[0])
        val tail = title.split(Regex("[:–—]| - "), limit = 2).getOrNull(1)?.let { baseTitle(it) }.orEmpty()
        val noThe = full.removePrefix("the legend of ").removePrefix("the ")
        val out = LinkedHashSet<String>()
        // anche le prime parole del titolo: "Elden Ring Nightreign" -> eldenring, "Mario Kart World" -> mariokart
        val words = noThe.split(" ").filter { it.isNotBlank() }
        val prefixes = listOfNotNull(words.take(3).joinToString(" ").takeIf { words.size > 3 && words[1] == "and" }, words.take(2).joinToString(" ").takeIf { words.size > 2 && words[1] != "and" }, words.firstOrNull()?.takeIf { it.length >= 5 && words.size > 1 })
        // senza il numero della serie: "Devil May Cry 5" -> devilmaycry, "Ys VIII" -> ys
        val noNum = head.removePrefix("the legend of ").removePrefix("the ").replace(Regex(" (\\d+|ii|iii|iv|v|vi|vii|viii|ix|x|xi|xii|xiii|xiv|xv|xvi)( .*)?$"), "")
        for (b in listOf(full, noNum, noThe, head, head.removePrefix("the legend of ").removePrefix("the "), tail) + prefixes) {
            if (b.length < 2) continue
            out += b.replace(" ", "")
            out += b.replace(" ", "-")
        }
        return out.filter { it.length in 2..40 && it.all { c -> c.isLetterOrDigit() || c == '-' } }.take(12)
    }

    fun candidates(title: String, known: List<String> = emptyList()): List<String> {
        val s = slugs(title)
        // un nome alla volta su Fandom e su wiki.gg (che non usa trattini)
        return (known + s.flatMap { listOfNotNull(MediaWiki.fandom(it), if ('-' in it) null else "https://$it.wiki.gg/api.php") }).distinct()
    }

    /** Il nome della wiki somiglia al gioco? (evita wiki omonime di altro) */
    fun relevant(siteName: String, title: String): Boolean {
        val site = " " + fold(siteName) + " "
        val words = baseTitle(title).split(" ").filter { it.length >= 4 && it !in setOf("legend", "edition", "remastered", "deluxe") }
        if (words.isEmpty()) return fold(siteName).replace(" ", "").contains(baseTitle(title).replace(" ", ""))
        return words.any { site.contains(" $it") } || fold(siteName).replace(" ", "").contains(words.joinToString(""))
    }

    fun find(net: Net, title: String, known: List<String> = emptyList(), max: Int = 4): List<Found> {
        val out = ArrayList<Found>()
        val hosts = HashSet<String>()
        for (api in candidates(title, known)) {
            if (out.size >= max) break
            val host = java.net.URI(api).host
            if (host in hosts) continue
            val site = runCatching { MediaWiki(net, api).site() }.getOrNull() ?: continue
            // un indirizzo sbagliato su Fandom può finire su un'altra wiki: si confronta il server vero
            val realHost = runCatching { java.net.URI(site.base).host }.getOrNull() ?: host
            if (realHost in hosts) continue
            if (api !in known && !relevant(site.name, title)) continue
            hosts += host; hosts += realHost
            out += Found(api, site.name, realHost)
        }
        return out
    }
}
