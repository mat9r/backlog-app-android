package it.backlog.core

/**
 * Argomenti della guida (Boss, Mostri, Armi…) trovati tra le categorie della wiki.
 * Su una wiki di serie (es. Monster Hunter Wiki) si preferiscono le categorie che nominano il gioco ("MHST3 Monsters").
 */
object GuideTopics {
    data class Topic(val key: String, val label: String, val emoji: String, val words: List<String>)
    /** [ofSeries]: la categoria raccoglie le pagine di tutti i giochi della serie, non solo di questo. */
    data class Found(val topic: Topic, val category: String, val size: Int, val alternatives: List<Pair<String, Int>>, val ofSeries: Boolean = false)

    val TOPICS = listOf(
        Topic("guida", "Soluzione e guide", "🧭", listOf("walkthroughs", "walkthrough", "guides", "guide", "soluzione")),
        Topic("boss", "Boss", "👑", listOf("boss", "bosses", "boss fights", "boss battles", "jefes")),
        Topic("mostri", "Mostri e nemici", "🐉", listOf("monsters", "monster", "enemies", "enemy", "creatures", "mostri", "nemici", "monsties", "bestiary", "large monsters", "small monsters")),
        Topic("armi", "Armi", "⚔️", listOf("weapons", "weapon", "armi")),
        Topic("armature", "Armature ed equipaggiamento", "🛡️", listOf("armor", "armour", "armors", "armor sets", "armature", "equipment", "gear", "outfits", "accessories")),
        Topic("oggetti", "Oggetti e materiali", "🎒", listOf("items", "item", "consumables", "materials", "oggetti", "materiali", "key items", "ingredients")),
        Topic("missioni", "Missioni", "📜", listOf("quests", "quest", "missions", "side quests", "sidequests", "missioni", "subquests", "requests", "side missions")),
        Topic("luoghi", "Luoghi", "🗺️", listOf("locations", "location", "areas", "regions", "places", "zones", "luoghi", "zone", "regioni", "dungeons")),
        Topic("personaggi", "Personaggi", "👤", listOf("characters", "npcs", "npc", "personaggi", "non playable characters", "town npcs")),
        Topic("abilita", "Abilità e poteri", "✨", listOf("skills", "abilities", "genes", "spells", "magic", "techniques", "talents", "abilità", "perks", "powers")),
        Topic("collezionabili", "Collezionabili e segreti", "💎", listOf("collectibles", "collectables", "secrets", "collezionabili", "hidden items")),
        Topic("trofei", "Obiettivi e trofei", "🏆", listOf("achievements", "trophies", "trofei", "obiettivi")),
    )

    private val MAINTENANCE = Regex("(?i)stub|pages with|pages using|images|files|templates|template|articles|candidates|disambig|redirect|hidden|cleanup|delet|needing|missing|infobox|navbox|maintenance|user|sandbox|screenshots|icons|videos|audio|gallery|galleries|translation|artwork|sprites|models|renders|logos|media|concept|by game|lists? of|/[a-z]{2}$|/id$|requests? for|info requests|unreleased|cut content|removed|database|by area|by level|by region|by category|by type|needing")
    private val GENERIC = setOf("the", "of", "and", "edition", "remastered", "deluxe", "nintendo", "switch", "game", "definitive", "complete", "legend", "video")
    /** Parole che, davanti al nome, spostano la categoria su un altro argomento: "Enemy NPCs" sono nemici, "Boss NPCs" boss. */
    private val MODIFIERS = mapOf("boss" to "boss", "bosses" to "boss", "enemy" to "mostri", "enemies" to "mostri", "hostile" to "mostri", "monster" to "mostri")

    /** Parole e sigle che identificano il gioco, con un peso: il sottotitolo distingue il gioco dagli altri della serie. */
    fun gameWeights(titles: List<String>): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        for (t in titles.filter { it.isNotBlank() }) {
            val parts = t.split(Regex("[:–—]| - "), limit = 2)
            val words = baseTitle(t).split(" ").filter { it.isNotEmpty() && it !in GENERIC }
            val sub = parts.getOrNull(1)?.let { baseTitle(it).split(" ").filter { w -> w.isNotEmpty() && w !in GENERIC } }.orEmpty()
            for (w in words) if (w.length >= 4 || w.any(Char::isDigit)) out[w] = maxOf(out[w] ?: 0, if (w in sub || w.any(Char::isDigit)) 3 else 1)
            // sigle: "monster hunter stories 3" -> mhs3, "tears of the kingdom" -> totk
            val all = baseTitle(t).split(" ").filter { it.isNotEmpty() }
            val head = baseTitle(parts[0]).split(" ").filter { it.isNotEmpty() && it !in GENERIC }
            val subAll = parts.getOrNull(1)?.let { baseTitle(it).split(" ").filter { w -> w.isNotEmpty() } }.orEmpty()
            for ((ws, weight) in listOf(words to 3, head to 2, subAll to 3, all to 3)) {
                val ac = ws.joinToString("") { w -> if (w.all(Char::isDigit)) w else w.take(1) }
                if (ac.length >= 3) out[ac] = maxOf(out[ac] ?: 0, weight)
            }
        }
        return out
    }

    fun gameTokens(titles: List<String>): Set<String> = gameWeights(titles).keys

    /** Nome della categoria senza il gioco: "Bosses in Tears of the Kingdom" -> "bosses", "Bosses (Hollow Knight)" -> "bosses". */
    fun core(category: String, tokens: Set<String>): String {
        val first = category.trim().split(" ").firstOrNull().orEmpty()
        var c = fold(category.replace(Regex("\\(.*?\\)"), " "))
        c = c.split(Regex(" (in|from|for|di) ")).first().trim()
        if (looksAcronym(first) && category.trim().contains(' ')) c = c.substringAfter(' ')
        // sigle o nome del gioco davanti: "MHST3 Monsters", "Elden Ring Bosses"
        val ws = c.split(" ").filter { it.isNotBlank() }.toMutableList()
        while (ws.size > 1 && ws.first() in tokens) ws.removeAt(0)
        return ws.joinToString(" ")
    }

    /** Quanto la categoria corrisponde all'argomento: 3 = nome esatto, 2 = nome con un aggettivo, 0 = no. */
    fun matchScore(category: String, topic: Topic, tokens: Set<String> = emptySet()): Int {
        if (MAINTENANCE.containsMatchIn(category)) return 0
        val c = core(category, tokens)
        val ws = c.split(" ")
        // "Boss NPCs", "Enemy NPCs": la prima parola decide
        MODIFIERS[ws.first()]?.let { owner -> if (ws.size > 1) return if (owner == topic.key) 2 else 0 }
        var best = 0
        for (w in topic.words) {
            val fw = fold(w)
            when {
                c == fw -> best = maxOf(best, 3)
                c.endsWith(" $fw") && ws.size <= fw.split(" ").size + 2 -> best = maxOf(best, 2)
            }
        }
        // le categorie dei contenuti aggiuntivi vengono dopo quelle del gioco base
        if (best > 1 && Regex("\\bdlc\\b").containsMatchIn(c)) best -= 1
        return best
    }

    fun matches(category: String, topic: Topic): Boolean = matchScore(category, topic) > 0

    private fun mentions(category: String, weights: Map<String, Int>): Int {
        val words = fold(category).split(" ").toSet()
        return weights.entries.sumOf { (t, w) -> if (t in words && w >= 2) w else 0 }
    }

    private val NOT_ACRONYMS = setOf("NPC", "NPCs", "DLC", "DLCs", "RPG", "HP", "MP", "AI", "UI", "XP", "EXP", "TV", "PC", "DS", "3DS", "GBA", "GBC", "GB", "NES", "SNES", "N64", "PS", "PS1", "PS2", "PS3", "PS4", "PS5", "PSP", "VR", "HD", "MMO", "OST", "US", "UK", "EU", "JP")

    /** "MHST3", "XC3FR", "TOTK", "BotW": sigla di un gioco usata come prefisso delle categorie. */
    fun looksAcronym(w: String): Boolean {
        if (w.length !in 2..10 || w in NOT_ACRONYMS || !w.all { it.isLetterOrDigit() }) return false
        // almeno due maiuscole all'inizio: "MHST3", "XC3FR", "MHWilds", "MHRise", "BotW" no (troppo ambiguo)
        return w[0].isUpperCase() && w[1].let { it.isUpperCase() || it.isDigit() }
    }

    /**
     * La sigla corrisponde al titolo? Ogni parola dà l'inizio di sé (una o più lettere), le parole vuote si possono
     * saltare, i numeri devono coincidere: "MHST3" = Monster Hunter STories 3, "XC3" = Xenoblade Chronicles 3, "TotK" = Tears of the Kingdom.
     */
    fun acronymMatches(acr: String, titles: List<String>): Boolean {
        val a = acr.lowercase()
        fun words(t: String) = baseTitle(t).replace(Regex("\\bii\\b"), "2").replace(Regex("\\biii\\b"), "3").split(" ").filter { it.isNotBlank() }
        val skippable = setOf("s", "the", "of", "a", "and", "de", "di")
        fun rec(i: Int, ws: List<String>, j: Int): Boolean {
            if (i == a.length) return j == ws.size || ws.drop(j).all { it in skippable }
            if (j >= ws.size) return false
            val w = ws[j]
            if (w in skippable && rec(i, ws, j + 1)) return true
            if (w.all(Char::isDigit)) return a.startsWith(w, i) && rec(i + w.length, ws, j + 1)
            var k = 1
            while (k <= w.length && i + k <= a.length && a[i + k - 1] == w[k - 1]) { if (rec(i + k, ws, j + 1)) return true; k++ }
            return false
        }
        return titles.any { t ->
            val parts = t.split(Regex("[:–—]| - "), limit = 2)
            // la sigla della sola prima parte ("DS" = "Digimon Story") indica la serie, non il gioco, a meno che abbia il numero
            val head = parts[0].takeIf { parts.size == 1 || a.any(Char::isDigit) }
            listOfNotNull(t, head, parts.getOrNull(1)).any { x -> val ws = words(x); ws.isNotEmpty() && rec(0, ws, 0) }
        }
    }

    private sealed interface Kind { data class Specific(val w: Int) : Kind; object Other : Kind; object Generic : Kind }

    /** La categoria è del gioco (Specific), di un altro gioco della serie (Other) o generica? */
    private fun kind(category: String, titles: List<String>, weights: Map<String, Int>): Kind {
        val first = category.trim().split(" ").first()
        // sigla del gioco: più è lunga più è precisa ("MHWilds" batte "MHW", che è un altro gioco)
        if (category.trim().contains(' ') && looksAcronym(first)) return if (acronymMatches(first, titles)) Kind.Specific(4 + first.length) else Kind.Other
        val m = mentions(category, weights)
        if (m > 0) return Kind.Specific(m)
        val qual = Regex("\\((.*?)\\)").find(category)?.groupValues?.get(1)
            ?: Regex("(?i) (?:in|from) (.+)$").find(category)?.groupValues?.get(1)
        // "Quests (Hollow Knight)" non è di "Hollow Knight: Silksong": il qualificatore deve essere quasi il titolo intero
        if (qual != null) return if (titles.any { titleSimilarity(qual, it) >= 0.75 }) Kind.Specific(2) else Kind.Other
        return Kind.Generic
    }

    /** Anche il titolo della pagina del gioco è un suo nome: "Pokémon Scarlet and Violet" per "Pokémon Scarlatto". */
    fun withPage(titles: List<String>, page: String?) = (titles + listOfNotNull(page?.replace(Regex("\\s*\\(.*?\\)"), ""))).distinct()

    /** Quanto è adatta una categoria: il nome esatto ("Weapons") vince su quelli con un aggettivo ("4-Star Weapons"). */
    private fun rank(score: Int, size: Int) = when {
        score >= 3 && size >= 5 -> 6
        score >= 2 && size >= 15 -> 4
        else -> score
    }

    /** Wiki di serie: solo categorie di questo gioco, oppure quelle generali con il nome esatto, segnate come "di tutta la wiki". */
    private fun findInSeries(cats: List<Pair<String, Int>>, id: GameIdentity): List<Found> {
        val about = cats.associate { it.first to id.about(it.first) }.toMutableMap()
        // sigle ambigue: se la wiki usa "MHWilds", allora "MHW" è un altro gioco (World)
        fun acr(c: String) = c.trim().split(" ").first().takeIf { looksAcronym(it) && c.trim().contains(' ') }
        val acrs = about.filter { it.value.first == GameIdentity.About.THIS }.keys.mapNotNull(::acr).distinct()
        acrs.maxByOrNull { it.length }?.let { long ->
            for (c in about.keys.toList()) acr(c)?.let { a -> if (a.length + 1 < long.length && long.startsWith(a, true)) about[c] = GameIdentity.About.OTHER to 0 }
        }
        // la categoria che porta il nome del gioco raccoglie le sue pagine: "Hades II" sulla Hades Wiki
        val whole = id.titles.map { GameIdentity.tokens(it) }
        val game = cats.filter { it.second >= 5 && GameIdentity.tokens(it.first).let { t -> t.isNotEmpty() && t in whole } }.maxByOrNull { it.second }
            ?.let { Found(Topic("gioco", "Tutte le pagine del gioco", "🎮", emptyList()), it.first, it.second, emptyList()) }
        val names = id.titles.flatMap { GameIdentity.tokens(it) }.toSet() + id.titles.flatMap { fold(it).split(" ") }
        val used = HashSet<String>()
        return TOPICS.mapNotNull { topic ->
            val cands = cats.filter { it.first !in used }.mapNotNull { c -> matchScore(c.first, topic, names).takeIf { it > 0 }?.let { c to it } }
            val mine = cands.filter { about[it.first.first]!!.first == GameIdentity.About.THIS && it.first.second >= 2 }
            val sorted = if (mine.isNotEmpty()) mine.sortedWith(
                compareByDescending<Pair<Pair<String, Int>, Int>> { rank(it.second, it.first.second) + about[it.first.first]!!.second }.thenByDescending { it.first.second },
            ) else cands.filter { about[it.first.first]!!.first == GameIdentity.About.NONE && it.first.second >= 5 && fold(it.first.first) in topic.words.map(::fold) }
                .sortedByDescending { it.first.second }
            val best = sorted.firstOrNull()?.first ?: return@mapNotNull null
            used += best.first
            Found(topic, best.first, best.second, sorted.drop(1).map { it.first }.take(6), ofSeries = mine.isEmpty())
        } + listOfNotNull(game)
    }

    /** Le categorie più ricche di una wiki dedicata al gioco che non rientrano negli argomenti soliti (es. "Jokers" di Balatro). */
    fun extras(categories: List<Pair<String, Int>>, found: List<Found>, max: Int = 6): List<Found> {
        val used = found.flatMap { f -> listOf(f.category) + f.alternatives.map { it.first } }.toSet()
        return categories.filter { (n, size) -> size >= 5 && n !in used && !MAINTENANCE.containsMatchIn(n) && !NOT_GUIDE.containsMatchIn(n) && TOPICS.none { matches(n, it) } }
            .distinctBy { it.first }.sortedByDescending { it.second }.take(max)
            .map { Found(Topic("extra:" + it.first, it.first, "📁", emptyList()), it.first, it.second, emptyList()) }
    }
    private val NOT_GUIDE = Regex("(?i)wiki|blog|polic|copyright|licen|public domain|fair use|communit|content|pages|help|script|error|module|browse|version|update|patch|developer|publisher|people|staff|cast|merch|music|soundtrack|quotes|dialogue|history|real|transclu|notice|season|copy|semantic|property|date|stock|icon|self|random|introduced|rarity|platform|portrait|picture|stills|infographic|screens|spotlight|release|generated|license|permission|fairuse|\\d|unused|missing|incomplete|out ?dated|work in progress|protected|accounts|admin|\\bpage\\b|gender|\\bmales?\\b|females?|deceased|sound|animation|\\btable|elements|cosplay|sprites|assets|render|stub|gadget")

    /** Nomi di categoria probabili per questo gioco: "Bosses in Echoes of Wisdom", "Bayonetta 3 Weapons", "Items (RF5)"… */
    fun guesses(id: GameIdentity, gamePage: String?): List<String> {
        val names = (id.titles.flatMap(GameIdentity::shortForms) + id.shortNames() + listOfNotNull(gamePage?.replace(Regex("\\s*\\(.*?\\)"), "")) + id.titles.take(1)).distinct().take(5)
        val out = LinkedHashSet<String>(id.titles + names)
        val short = id.titles.mapNotNull(GameIdentity::compact).distinct().take(2)
        for (t in TOPICS) for (w in t.words.take(2).filter { it[0] in 'a'..'z' }) {
            val up = w.replaceFirstChar { it.uppercase() }
            out += up
            for (c in short) { out += "$up ($c)"; out += "$c $up" }
            for (n in names) { out += "$up in $n"; out += "$n $w"; out += "$n $up"; out += "$up ($n)"; out += "$n: $up" }
        }
        return out.toList()
    }

    /**
     * @param own la wiki è dedicata a questo gioco; se copre una serie si usano solo le categorie di questo gioco e,
     * in mancanza, quelle generali, segnate con [Found.ofSeries].
     */
    fun find(categories: List<Pair<String, Int>>, titles: List<String>, siteName: String = "", own: Boolean = true, api: String = "", gamePage: String? = null): List<Found> {
        val cats = categories.filter { it.second > 0 }.distinctBy { it.first }
        if (!own) return findInSeries(cats, GameIdentity(withPage(titles, gamePage), siteName, api))
        val weights = gameWeights(titles)
        val tokens = weights.keys
        val kinds = cats.associate { it.first to kind(it.first, titles, weights) }.toMutableMap()
        // sigle ambigue: se la wiki usa "MHWilds", allora "MHW" e "MHWI" sono altri giochi (World, Iceborne)
        val acrs = cats.mapNotNull { c -> c.first.trim().split(" ").first().takeIf { c.first.contains(' ') && looksAcronym(it) && kinds[c.first] is Kind.Specific } }.distinct()
        val longest = acrs.maxByOrNull { it.length }
        if (longest != null) for (c in cats) {
            val a = c.first.trim().split(" ").first()
            if (a in acrs && a.length + 1 < longest.length && longest.startsWith(a, ignoreCase = true)) kinds[c.first] = Kind.Other
        }
        val used = HashSet<String>()
        return TOPICS.mapNotNull { topic ->
            val cands = cats.mapNotNull { c -> matchScore(c.first, topic, tokens).takeIf { it > 0 }?.let { c to it } }
                .filter { kinds[it.first.first] != Kind.Other }   // mai le categorie di un altro gioco della serie
            if (cands.isEmpty()) return@mapNotNull null
            // se ci sono categorie proprio di questo gioco si usano solo quelle
            val specific = cands.filter { kinds[it.first.first] is Kind.Specific && it.first.second >= 2 }
            val pool = if (specific.isNotEmpty()) {
                val top = specific.maxOf { (kinds[it.first.first] as Kind.Specific).w }
                specific.filter { (kinds[it.first.first] as Kind.Specific).w == top }
            } else cands
            val sorted = pool.sortedWith(
                compareByDescending<Pair<Pair<String, Int>, Int>> { rank(it.second, it.first.second) }
                    .thenByDescending { it.first.second }.thenBy { it.first.first.length },
            ).map { it.first }.filter { it.first !in used }
            val best = sorted.firstOrNull() ?: return@mapNotNull null
            used += best.first
            Found(topic, best.first, best.second, sorted.drop(1).take(6))
        }.let { l -> if (siteName.isNotEmpty() && l.size < 7) {
            val id = GameIdentity(titles, siteName, api)
            l + extras(cats.filter { id.about(it.first).first != GameIdentity.About.OTHER }, l)
        } else l }
    }
}

/** Categorie da esaminare: l'elenco generale della wiki più quelle che nominano il gioco (cercate per titolo e sigla). */
fun GuideTopics.allFor(w: MediaWiki, titles: List<String>, own: Boolean = true, gamePage: String? = null): List<Pair<String, Int>> {
    // le categorie dai nomi più probabili si chiedono per nome: l'elenco generale è alfabetico e nelle wiki grandi si ferma prima
    val id = GameIdentity(if (own) titles else withPage(titles, gamePage), runCatching { w.site().name }.getOrDefault(""), w.api)
    val guessed = if (own) TOPICS.flatMap { t -> t.words.map { it.replaceFirstChar(Char::uppercase) } } else guesses(id, gamePage)
    val parts = guessed.chunked(50).parallel(4) { w.categorySizes(it) }
    val direct = parts.filterNotNull().flatten()
    val general = runCatching { w.categories(pages = if (own) 4 else 1) }.getOrDefault(emptyList())
    val queries = LinkedHashSet<String>()
    titles.flatMap(GameIdentity::shortForms).distinct().take(2).forEach { queries += it }
    for (t in titles) {
        val parts = t.split(Regex("[:–—]| - "), limit = 2)
        parts.getOrNull(1)?.trim()?.takeIf { it.length >= 3 }?.let { queries += it }   // sottotitolo: "Tears of the Kingdom"
        queries += cleanTitle(t).replace(Regex("[:–—]"), " ")
    }
    // sigle ("totk", "mhs3"): sono le chiavi che non sono parole del titolo
    val words = titles.flatMap { baseTitle(it).split(" ") }.toSet()
    gameWeights(titles).filter { (k, v) -> v >= 3 && k.length in 3..6 && k !in words }.keys.take(3).forEach { queries += it }
    val specific = queries.take(6).flatMap { q -> runCatching { w.searchCategories(q) }.getOrDefault(emptyList()) }.toMutableList()
    // categorie con la sigla della serie davanti ("MHST3 Monsters", "XC3 Bosses"): le iniziali delle prime due parole
    for (t in titles.take(1)) {
        val ws = baseTitle(t).split(" ").filter { it.isNotBlank() && it !in setOf("the", "of", "legend", "a") }
        val ini2 = ws.take(2).joinToString("") { it.take(1) }.uppercase()
        val ini3 = ws.take(3).joinToString("") { it.take(1) }.uppercase()
        if (ws.size >= 3 && ini3.length == 3) runCatching { specific += w.categoriesWithPrefix(ini3, 2) }
        if (ws.size >= 2 && ini2.length == 2) runCatching { specific += w.categoriesWithPrefix(ini2, 6) }
        // sigla con l'ultima parola intera: "Monster Hunter Wilds" -> "MHWilds"
        if (ws.size >= 3 && ws.last().all(Char::isLetter)) {
            val full = ws.dropLast(1).joinToString("") { it.take(1) }.uppercase() + ws.last().replaceFirstChar { it.uppercase() }
            runCatching { specific += w.categoriesWithPrefix(full, 1) }
        }
    }
    if (general.isEmpty() && specific.isEmpty() && direct.isEmpty()) throw NetError(0, "categorie non disponibili")
    val all = (direct + specific + general).distinctBy { it.first }
    if (!own) return all
    val others = OtherGames.on(w, all.map { it.first }, titles)
    return all.filter { !others.owns(it.first) }
}
