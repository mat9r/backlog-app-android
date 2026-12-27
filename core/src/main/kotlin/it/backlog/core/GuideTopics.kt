package it.backlog.core

/**
 * Argomenti della guida (Boss, Mostri, Armi…) trovati tra le categorie della wiki.
 * Su una wiki di serie (es. Monster Hunter Wiki) si preferiscono le categorie che nominano il gioco ("MHST3 Monsters").
 */
object GuideTopics {
    data class Topic(val key: String, val label: String, val emoji: String, val words: List<String>)
    data class Found(val topic: Topic, val category: String, val size: Int, val alternatives: List<Pair<String, Int>>)

    val TOPICS = listOf(
        Topic("boss", "Boss", "👑", listOf("boss", "bosses", "boss fights", "boss battles", "jefes")),
        Topic("mostri", "Mostri e nemici", "🐉", listOf("monsters", "monster", "enemies", "enemy", "creatures", "mostri", "nemici", "monsties", "bestiary", "large monsters", "small monsters")),
        Topic("armi", "Armi", "⚔️", listOf("weapons", "weapon", "armi")),
        Topic("armature", "Armature ed equipaggiamento", "🛡️", listOf("armor", "armour", "armors", "armor sets", "armature", "equipment", "gear", "outfits", "accessories")),
        Topic("oggetti", "Oggetti e materiali", "🎒", listOf("items", "item", "consumables", "materials", "oggetti", "materiali", "key items", "ingredients")),
        Topic("missioni", "Missioni", "📜", listOf("quests", "quest", "missions", "side quests", "sidequests", "missioni", "subquests", "requests", "side missions")),
        Topic("luoghi", "Luoghi", "🗺️", listOf("locations", "location", "areas", "regions", "places", "zones", "luoghi", "zone", "regioni", "dungeons")),
        Topic("personaggi", "Personaggi", "👤", listOf("characters", "npcs", "npc", "personaggi", "non playable characters")),
        Topic("abilita", "Abilità e poteri", "✨", listOf("skills", "abilities", "genes", "spells", "magic", "techniques", "talents", "abilità", "perks", "powers")),
        Topic("collezionabili", "Collezionabili e segreti", "💎", listOf("collectibles", "collectables", "secrets", "collezionabili", "hidden items")),
        Topic("trofei", "Obiettivi e trofei", "🏆", listOf("achievements", "trophies", "trofei", "obiettivi")),
    )

    private val MAINTENANCE = Regex("(?i)stub|pages with|pages using|images|files|templates|template|articles|candidates|disambig|redirect|hidden|cleanup|delet|needing|missing|infobox|navbox|maintenance|user|sandbox|screenshots|icons|videos|audio|gallery|galleries|translation")
    private val GENERIC = setOf("the", "of", "and", "edition", "remastered", "deluxe", "nintendo", "switch", "game", "definitive", "complete")

    /** Parole e sigle che identificano il gioco: "Monster Hunter Stories 3" -> monster, hunter, stories, mhs3… */
    fun gameTokens(titles: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        for (t in titles.filter { it.isNotBlank() }) {
            val words = baseTitle(t).split(" ").filter { it.isNotEmpty() && it !in GENERIC }
            out += words.filter { it.length >= 4 || it.any(Char::isDigit) }
            // sigle: iniziali delle parole (i numeri restano interi): "monster hunter stories 3" -> "mhs3"
            val head = baseTitle(t.split(Regex("[:–—]| - "))[0]).split(" ").filter { it.isNotEmpty() && it !in GENERIC }
            for (ws in listOf(words, head)) {
                val ac = ws.joinToString("") { w -> if (w.all(Char::isDigit)) w else w.take(1) }
                if (ac.length >= 3) out += ac
            }
        }
        return out
    }

    /** La categoria è di questo argomento? ("Bosses", "MHST3 Monsters", "Elden Ring Bosses", "Boss fights") */
    fun matches(category: String, topic: Topic): Boolean {
        val c = fold(category)
        if (MAINTENANCE.containsMatchIn(category)) return false
        return topic.words.any { w -> val fw = fold(w); c == fw || c.endsWith(" $fw") || c.startsWith("$fw ") && c.split(" ").size <= fw.split(" ").size + 3 }
    }

    private fun mentions(category: String, tokens: Set<String>): Int {
        val words = fold(category).split(" ").toSet()
        return tokens.count { it in words }
    }

    fun find(categories: List<Pair<String, Int>>, titles: List<String>): List<Found> {
        val tokens = gameTokens(titles)
        return TOPICS.mapNotNull { topic ->
            val cands = categories.filter { matches(it.first, topic) && it.second > 0 }
            if (cands.isEmpty()) return@mapNotNull null
            // wiki di serie: se ci sono categorie che nominano il gioco, si usano solo quelle
            val specific = cands.filter { mentions(it.first, tokens) > 0 }
            val pool = specific.ifEmpty { cands.filter { c -> fold(c.first).split(" ").size <= 3 } }.ifEmpty { cands }
            val sorted = pool.sortedWith(compareByDescending<Pair<String, Int>> { mentions(it.first, tokens) }.thenByDescending { it.second }.thenBy { it.first.length })
            Found(topic, sorted[0].first, sorted[0].second, sorted.drop(1).take(6))
        }
    }
}
