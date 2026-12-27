package it.backlog.core

/**
 * Sulla wiki dedicata a un gioco possono esserci anche i suoi seguiti e derivati: "Elden Ring Nightreign", "Minecraft
 * Dungeons". Si riconoscono perché il nome allunga il titolo del gioco e la wiki ha una pagina con quel nome più lungo.
 */
class OtherGames internal constructor(private val names: Set<String>) {
    fun owns(name: String): Boolean = fold(name).let { n -> names.any { n == it || n.startsWith("$it ") } }

    companion object {
        private val COMMON = GuideTopics.TOPICS.flatMap { it.words }.flatMap { fold(it).split(" ") }.toSet() + setOf("the", "of", "in", "and", "wiki", "map", "maps", "main", "side")

        /** Nomi più lunghi del titolo (fino a tre parole in più) che potrebbero essere altri giochi. */
        internal fun candidates(names: List<String>, titles: List<String>): Map<String, String> {
            val out = LinkedHashMap<String, String>()   // forma semplificata -> come è scritto
            val ts = titles.map { fold(it) }.filter { it.isNotEmpty() }.distinct()
            val whole = names.map { fold(it) }.toSet()
            for (n in names) {
                if ('(' in n) continue
                val words = n.trim().split(Regex("\\s+"))
                for (t in ts) {
                    val start = (1..words.size).firstOrNull { fold(words.take(it).joinToString(" ")) == t } ?: continue
                    for (k in 1..3) {
                        if (start + k > words.size) break
                        val w = words.take(start + k).joinToString(" ")
                        // "Elden Ring bosses" no; "Minecraft Dungeons" sì, perché altri nomi ("Minecraft Dungeons II quests") lo allungano ancora
                        if (fold(words[start + k - 1]) in COMMON && whole.none { it.startsWith(fold(w) + " ") }) break
                        // un titolo che il gioco ha già non è un altro gioco
                        if (fold(w).isNotEmpty() && ts.none { it.startsWith(fold(w)) }) out.putIfAbsent(fold(w), w)
                    }
                }
            }
            return out
        }

        fun on(w: MediaWiki, names: List<String>, titles: List<String>): OtherGames {
            val c = candidates(names, titles)
            if (c.isEmpty()) return OtherGames(emptySet())
            val real = c.values.take(100).chunked(50).flatMap { runCatching { w.existing(it) }.getOrDefault(emptyList()) }.map { fold(it) }.toSet()
            return OtherGames(c.keys.filter { it in real }.toSet())
        }
    }
}
