package it.backlog.core

/**
 * Riconosce se un nome (categoria, pagina, mappa) di una wiki parla proprio di questo gioco, di un altro gioco della
 * serie o di nessuno in particolare. Conta solo ciò che distingue il gioco: sulla "Super Mario Wiki" le parole
 * "super mario" non dicono niente, "odyssey" sì; i numeri devono coincidere ("Kingdom Hearts II" non è il III).
 */
class GameIdentity(titles: List<String>, siteName: String = "", api: String = "") {
    enum class About { THIS, OTHER, NONE }

    private val site = fold(siteName).replace(" ", "") + " " + runCatching { java.net.URI(api).host.removePrefix("www.").substringBefore('.').replace("-", "") }.getOrDefault("")

    private class Title(val all: Set<String>, val nums: Set<String>, val dist: Set<String>, val subs: List<Set<String>>)

    /** I titoli veri, senza abbreviazioni: "MH3" somiglia a "MHS 3" ma non è "Monster Hunter Stories 3". */
    private val full = titles.filter { it.isNotBlank() }
    val titles = titles.filter { it.isNotBlank() }.let { l -> (l + l.flatMap(::shortForms)).distinct() }
    private val parsed = this.titles.map { t ->
        val all = tokens(t)
        val parts = t.split(Regex("[:–—]| - "))
        Title(
            all, all.filter(::isNum).toSet(), all.filter { !isNum(it) && !(it.length >= 3 && it in site) }.toSet(),
            parts.drop(1).map { tokens(it) }.filter { s -> s.isNotEmpty() && s.any { it.length >= 4 && it !in site } },
        )
    }.filter { it.all.isNotEmpty() }
    private val allNums = parsed.flatMap { it.nums }.toSet()

    /** Nome breve che distingue il gioco nelle categorie: "Odyssey", "Tears of the Kingdom", "Forgotten Land". */
    fun shortNames(): List<String> {
        val out = LinkedHashSet<String>()
        for (t in titles) {
            val parts = t.split(Regex("[:–—]| - ")).map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size > 1) out += parts.drop(1).joinToString(": ")
            // il titolo senza le parole iniziali che sono anche nel nome della wiki: "Super Mario Odyssey" -> "Odyssey"
            val ws = t.split(" ")
            val rest = ws.dropWhile { w -> fold(w).replace(" ", "").let { it.isEmpty() || it in site || it in STOP } }
            if (rest.isNotEmpty() && rest.size < ws.size) rest.joinToString(" ").takeIf { it.length >= 4 }?.let { out += it }
        }
        return out.toList()
    }

    /** Di chi parla questo nome, e con quanta precisione (più alto = più preciso). */
    fun about(name: String): Pair<About, Int> {
        val acr = name.split(Regex("[\\s():]+")).filter { GuideTopics.looksAcronym(it) && !ROMAN.matches(it) }
        val good = acr.filter { GuideTopics.acronymMatches(it, full) }
        if (good.isNotEmpty()) return About.THIS to 20 + good.maxOf { it.length }
        // gli anni tra parentesi ("Resident Evil 4 (2005)") non sono numeri della serie
        // e nemmeno "2-Handed weapons"
        val cat = tokens(name.replace(Regex("\\((19|20)\\d\\d[^)]*\\)"), " ").replace(Regex("\\b\\d+-(?=[A-Za-z]{3})"), " "))
        // "Bosses in Final Fantasy Tactics Advance": contiene il titolo ma con una parola in più, è un altro gioco
        Regex("(?i)^.+ in (.+)$").find(name)?.groupValues?.get(1)?.takeIf { '(' !in it }?.let { tokens(it) }?.let { q ->
            val extra = q.filter { w -> w.length >= 4 && !isNum(w) && w !in GENERIC && parsed.none { w in it.all } }
            if (extra.isNotEmpty() && parsed.any { t -> t.all.any { !isNum(it) && it in q } }) return About.OTHER to 0
        }
        // "2-Handed weapons (The Outer Worlds)": tra parentesi c'è il primo capitolo, quel 2 non è del titolo
        Regex("\\(([^)]*)\\)").findAll(name).map { tokens(it.groupValues[1]) }.lastOrNull { it.isNotEmpty() }?.let { q ->
            val named = parsed.filter { t -> t.dist.isNotEmpty() && t.dist.all { it in q } || t.all.any { !isNum(it) && it in q } }
            if (named.isNotEmpty() && q.none(::isNum) && parsed.all { it.nums.isNotEmpty() } && parsed.none { t -> t.subs.any { q.containsAll(it) } }) return About.OTHER to 0
        }
        val nums = cat.filter(::isNum).toSet()
        if (nums.any { it !in allNums }) return About.OTHER to 0
        var best = 0
        for (t in parsed) {
            if (t.subs.any { cat.containsAll(it) }) best = maxOf(best, 12 + t.all.count { it in cat })
            val words = t.dist.count { it in cat }
            val ratio = if (t.dist.isEmpty()) 0.0 else words.toDouble() / t.dist.size
            val franchise = t.all.any { !isNum(it) && it in cat }
            val ok = if (t.nums.isNotEmpty()) nums.any { it in t.nums } && franchise && (t.dist.isEmpty() || ratio >= 0.5)
            else t.dist.isNotEmpty() && ratio > 0.5
            if (ok) best = maxOf(best, t.all.count { it in cat } + 4)
        }
        if (best > 0) return About.THIS to best
        // sigla di un altro gioco: "MHGU Quests"
        if (acr.isNotEmpty() && GuideTopics.looksAcronym(name.trim().split(" ").first())) return About.OTHER to 0
        // "Bosses in Skyward Sword", "Quests (Hollow Knight)": nominano un altro gioco
        if (QUALIFIER.containsMatchIn(name)) return About.OTHER to 0
        return About.NONE to 0
    }

    fun isThis(name: String) = about(name).first == About.THIS

    /** Quanta parte del titolo si ritrova nel nome o nell'indirizzo della wiki (0..1). */
    fun overlap(): Double = parsed.maxOfOrNull { t ->
        val ws = t.all.filter { !isNum(it) }
        if (ws.isEmpty()) 0.0 else ws.count { it.length >= 2 && it in site }.toDouble() / ws.size
    } ?: 0.0

    companion object {
        private val STOP = setOf("the", "of", "a", "and", "in", "to", "il", "la", "lo", "di", "del", "della", "e", "edition", "deluxe", "definitive", "complete", "remastered", "remaster", "remake", "hd", "game", "video", "nintendo", "switch")
        private val ROMAN = Regex("(?i)(ii|iii|iv|v|vi|vii|viii|ix|x|xi|xii|xiii|xiv|xv|xvi)")
        private val ROMANS = listOf("", "i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii", "xiii", "xiv", "xv", "xvi")
        private val GENERIC = setOf("expansion", "series", "mode", "version", "images", "world", "story", "original")
        private val QUALIFIER = Regex("\\(.+\\)|(?i) (in|from) ")
        private fun isNum(s: String) = s.all(Char::isDigit)

        /**
         * Come le wiki abbreviano i titoli con il numero: "The Witcher 3: Wild Hunt" -> "The Witcher 3",
         * "Grand Theft Auto V" -> "GTA V". Senza numero no: "Hollow Knight" è un altro gioco rispetto a Silksong.
         */
        fun shortForms(title: String): List<String> {
            val head = title.split(Regex("[:–—]| - "))[0].trim()
            val ws = head.split(" ").filter { it.isNotBlank() }
            val num = ws.lastOrNull()?.takeIf { ws.size >= 2 && (it.all(Char::isDigit) || ROMAN.matches(it)) } ?: return emptyList()
            val main = ws.dropLast(1).filter { fold(it) !in STOP }
            val acr = if (main.size >= 3) main.joinToString("") { it.take(1).uppercase() } + " " + num else null
            return listOfNotNull(head.takeIf { it != title.trim() }, acr)
        }
        /** Nome della serie di un seguito numerato: "Slay the Spire 2" -> "Slay the Spire". */
        fun seriesName(title: String): String? {
            val ws = title.split(Regex("[:–—]| - "))[0].trim().split(" ").filter { it.isNotBlank() }
            return ws.dropLast(1).joinToString(" ").takeIf { ws.size >= 2 && (ws.last().all(Char::isDigit) || ROMAN.matches(ws.last())) }
        }
        /** Sigla tutta attaccata: "Baldur's Gate 3" -> "BG3". */
        fun compact(title: String): String? {
            val ws = title.split(Regex("[:–—]| - "))[0].trim().split(" ").filter { it.isNotBlank() }
            val n = ws.lastOrNull()?.takeIf { ws.size >= 3 }?.let { w -> if (w.all(Char::isDigit)) w else ROMANS.indexOf(w.lowercase()).takeIf { it >= 2 }?.toString() } ?: return null
            return ws.dropLast(1).filter { fold(it) !in STOP }.takeIf { it.size >= 2 }?.joinToString("") { it.take(1).uppercase() }?.plus(n)
        }
        fun tokens(s: String): Set<String> = baseTitle(s.replace("(", " ").replace(")", " ").replace("'", "").replace("’", "")).split(" ")
            .filter { it.isNotEmpty() && it !in STOP }.map { w -> ROMANS.indexOf(w).takeIf { it >= 2 }?.toString() ?: w }.toSet()
    }
}
