package it.backlog.core

import kotlinx.serialization.Serializable
import org.jsoup.nodes.Element

/** Una tappa del percorso. [pagina]: la pagina della wiki; senza, è una tappa scritta dall'utente. */
@Serializable
data class Tappa(val id: String, val titolo: String, val pagina: String? = null, val sezione: String = "", val fatto: Boolean = false)

/** Il percorso scelto per un gioco: una soluzione a capitoli o un elenco ordinato di missioni della wiki, oppure uno proprio. */
@Serializable
data class Percorso(
    val nome: String, val tappe: List<Tappa> = emptyList(),
    /** wiki e pagina da cui viene (vuoti: percorso scritto dall'utente) */
    val api: String? = null, val fonte: String? = null,
    /** false = i titoli delle tappe più avanti restano coperti */
    val spoiler: Boolean = false,
) {
    val fatte get() = tappe.count { it.fatto }
    /** La tappa di adesso: la prima ancora da fare. */
    val attuale: Tappa? get() = tappe.firstOrNull { !it.fatto }

    /** Il titolo si può mostrare? Le tappe fatte, quella di adesso e la successiva sì; le altre solo se si accettano gli spoiler. */
    fun visibile(t: Tappa): Boolean {
        if (spoiler || t.fatto || t.pagina == null) return true
        val now = tappe.indexOfFirst { !it.fatto }
        val i = tappe.indexOfFirst { it.id == t.id }
        return i in now..(now + 1)
    }

    /** Un percorso riletto dalla wiki tiene le tappe già fatte e quelle aggiunte a mano. */
    fun aggiornato(nuovo: Percorso): Percorso {
        val done = tappe.filter { it.fatto }.map { it.chiave }.toSet()
        return nuovo.copy(tappe = nuovo.tappe.map { if (it.chiave in done) it.copy(fatto = true) else it } + tappe.filter { it.pagina == null }, spoiler = spoiler)
    }
}

val Tappa.chiave get() = fold(pagina ?: titolo)

/** Trova nella wiki i percorsi da seguire: pagine che elencano in ordine capitoli, missioni principali o livelli. */
object Percorsi {
    /** Un percorso possibile. [punti]: quanto è probabile che sia la strada principale del gioco. */
    data class Trovato(val titolo: String, val tipo: Tipo, val tappe: List<Tappa>, val punti: Int, /** false = le missioni giuste, ma la wiki non dice in che ordine */ val ordinato: Boolean = true)
    enum class Tipo(val label: String, val re: Regex, val peso: Int) {
        SOLUZIONE("Soluzione", Regex("(?i)\\bwalkthroughs?\\b|\\bsoluzione\\b|progress(ion)? (route|guide)|\\bgame progress\\b|\\bguide$"), 60),
        STORIA("Missioni principali", Regex("(?i)\\b(main|story|assigned|key|principal[ie]|storia)\\b.*\\b(quests?|missions?|missioni|chapters?|scenarios?)\\b|\\b(quests?|missions?) principal"), 50),
        CAPITOLI("Capitoli", Regex("(?i)\\b(chapters|capitoli|episodes|acts)\\b"), 35),
        LIVELLI("Livelli", Regex("(?i)^(list of )?(levels|stages|worlds|courses|livelli|mondi)\\b"), 28),
        MISSIONI("Missioni", Regex("(?i)\\b(quests?|missions?|missioni)\\b"), 22),
    }
    /** Elenchi che non sono la strada principale. */
    private val NOT_MAIN = Regex("(?i)\\b(side|optional|event|dlc|daily|weekly|multiplayer|hub|arena|guild|special|cut|removed|unused|dialogue|quotes?|translations?|gallery|glitch|speedrun|achievements?|companion|faction|fetch|dummy|npc|collectibles?|enemies|items?|materials?|awards?|series|amiibo|strategy guide|player's guide|official|soundtrack|beginners?|starter|building|trophy|farming|weapons?|style|class|build|combat|boss|adaptations?|newsletter|manga|anime|arc)\\b")
    private val BAD_SECTION = Regex("(?i)\\b(side|optional|event|dlc|see also|references?|trivia|gallery|navigation|notes|external|history|versions?|changelog|patch|media|overview|types? of|^types$|footnotes|mechanics|proficiency|tips|requirements|names? in other|nomenclature|unused|removed|credits|daily|multiplayer)\\b")
    private val BAD_LINK = Regex("(?i)^(file|image|special|template|help|user|category|talk|project|mediawiki):|^(experience|money|rupees?|gold|runes?|xp|level|side quests?|main quests?|quests?|missions?|rewards?)$")
    const val MIN = 4
    const val MAX = 220

    private val VOCAB = ("walkthrough walkthroughs guide guides soluzione progress progression route game main story assigned key village principal principali storia quest quests mission missions missioni chapter chapters capitoli " +
        "scenario scenarios episodes acts levels level stages worlds courses livelli mondi list of in the di del and e low high rank elenco full complete").split(" ").toSet()

    /** Il titolo è quello di un elenco ("Main Quests in Tears of the Kingdom", "MHW: Assigned Quests") e non di una singola missione ("Grimm Troupe (Quest)")? */
    internal fun elenco(title: String, titles: List<String>): Boolean {
        val own = titles.flatMap { fold(it).split(" ") }.toSet()
        val words = title.replace('/', ' ').replace(Regex("[():]"), " ").split(" ").filter { it.isNotBlank() && !(it.length <= 6 && GuideTopics.looksAcronym(it)) }.map(::fold).filter { it.isNotEmpty() && it !in own }
        if (words.isEmpty() || words.any { w -> w !in VOCAB }) return false
        return !Regex("(?i)\\((quest|mission)\\)$").containsMatchIn(title)
    }

    fun tipo(title: String): Tipo? = if (NOT_MAIN.containsMatchIn(title)) null else Tipo.entries.firstOrNull { it.re.containsMatchIn(title) }

    /** I percorsi della wiki per questo gioco, dal più adatto. [mine]: la pagina parla di questo gioco (e non di un altro della serie)? */
    fun cerca(w: MediaWiki, titles: List<String>, own: Boolean, mine: (String) -> Boolean): List<Trovato> {
        val site = w.site()
        // il titolo vero della pagina del gioco: "Pokémon Scarlet" -> "Pokémon Scarlet and Violet"
        val real = if (own) emptyList() else runCatching { HashMap<String, String>().also { w.categoriesOf(titles.take(2), true, it) }.values.distinct() }.getOrDefault(emptyList())
        val short = (titles.take(2) + real + GameIdentity(titles, site.name, w.api).shortNames()).distinct().take(5)
        val sfx = if (own) listOf("") else short.flatMap { t -> listOf(" in $t", " ($t)") }
        val guesses = (titles.take(2) + real).distinct().flatMap { listOf("$it Guide", "$it Walkthrough", "$it/Walkthrough", "Walkthrough:$it", "Appendix:$it walkthrough") } + listOf("Walkthrough", "Main Quests", "Main Quest", "Story Quests", "Main Missions", "Story Missions", "Main Story", "Chapters", "Missions", "Quests", "Levels").flatMap { g -> sfx.map { g + it } }
        val queries = listOf("walkthrough", "main quests", "story missions", "chapters list", "quests").map { q -> if (own) q else q + " " + (short.minByOrNull { it.length } ?: titles.first()) }
        val found = (listOf<() -> List<String>>({ runCatching { w.existing(guesses) }.getOrDefault(emptyList()) }) + queries.map { q -> { runCatching { w.search(q, 12).map { it.title } }.getOrDefault(emptyList()) } })
            .parallel(4, 40) { it() }.filterNotNull().flatten().distinct()
        val cand = found.filter { t -> tipo(t) != null && elenco(t, titles + short) && (own || mine(t)) && !t.substringAfterLast('/').matches(Regex("(?i)dialogue|quotes|[a-z]{2}(-[a-z]+)?")) }
            .sortedByDescending { t -> tipo(t)!!.peso - t.length / 8 }.take(8)
        val pages = cand.parallel(4, 50) { t ->
            runCatching {
                val (real, html) = w.html(t)
                val tp = tipo(real) ?: return@runCatching null
                if (!elenco(real, titles + short)) return@runCatching null
                val steps = estrai(WikiHtml.root(html, site.base, site.articlePath), real).filter { s -> own || mine(s.titolo) || GameIdentity(titles).about(s.titolo).first != GameIdentity.About.OTHER }
                if (steps.size < (if (tp == Tipo.MISSIONI) 8 else MIN)) null else Trovato(real, tp, steps, punti(tp, steps))
            }.getOrNull()
        }.filterNotNull()
        // in mancanza di un elenco scritto, la categoria delle missioni: l'ordine lo danno "precedente" e "successiva" nelle pagine
        val cats = if (pages.any { it.tipo <= Tipo.STORIA }) emptyList() else daCategoria(w, titles, short, own, mine)
        return (pages + cats).distinctBy { p -> p.tappe.map { it.chiave } }.sortedByDescending { it.punti }.take(6)
    }

    private fun punti(t: Tipo, steps: List<Tappa>): Int = t.peso + when (steps.size) { in 8..120 -> 15; in 5..7 -> 8; in 121..MAX -> 2; else -> 0 }

    /**
     * Le voci in ordine: capitoli della soluzione ("Walkthrough/Limgrave"), righe di tabelle ed elenchi (conta il primo link di ogni riga).
     * Le sezioni facoltative o di servizio si saltano.
     */
    fun estrai(root: Element, page: String): List<Tappa> {
        root.select(".navbox, .ranger-navbox, .portable-infobox, .infobox, .toc, #toc, .references, .reflist, .mw-editsection, .hatnote, .gallery, .wikia-gallery, sup, .printfooter, .catlinks").remove()
        val sub = LinkedHashMap<String, Tappa>()
        root.select("a[href]").forEach { a -> link(a)?.takeIf { it.startsWith("$page/") }?.let { t -> sub.getOrPut(fold(t)) { step(a.text().ifBlank { t.substringAfterLast('/') }, t, "") } } }
        if (sub.size >= MIN) return sub.values.take(MAX)
        // una sola pagina con un capitolo per tappa ("Step 2: Limgrave"): ogni titolo è una tappa
        val heads = root.select("h2").map { head(it) to (it.selectFirst(".mw-headline")?.id()?.ifEmpty { null } ?: it.id()) }.filter { it.first.isNotEmpty() && !BAD_SECTION.containsMatchIn(it.first) }
        val numbered = heads.filter { NUMBERED.containsMatchIn(it.first) }
        val chapters = if (numbered.size >= MIN) numbered else if (tipo(page) == Tipo.SOLUZIONE && heads.size >= 6) heads else emptyList()
        if (chapters.isNotEmpty()) return chapters.map { (t, _) -> step(t.replace(NUMBERED, "").ifBlank { t }, "$page#$t", "") }.distinctBy { it.id }.take(MAX)
        val out = LinkedHashMap<String, Tappa>()
        var h2 = ""; var h3 = ""
        for (el in root.select("h1, h2, h3, li, tr")) {
            when (el.tagName()) {
                "h1" -> { h2 = ""; h3 = ""; continue }
                "h2" -> { h2 = head(el); h3 = ""; continue }
                "h3" -> { h3 = head(el); continue }
            }
            if (BAD_SECTION.containsMatchIn(h2) || BAD_SECTION.containsMatchIn(h3)) continue
            if (el.tagName() == "tr" && (el.select("> td").isEmpty() || el.select("table").isNotEmpty())) continue
            if (el.tagName() == "li" && el.parents().any { it.tagName() == "tr" || it.tagName() == "li" }) continue
            val a = el.select("a[href]").firstOrNull { x -> x.selectFirst("img") == null && x.text().isNotBlank() && link(x) != null } ?: continue
            // in un elenco il nome sta all'inizio: un link in mezzo a una frase non è una tappa
            if (el.tagName() == "li" && el.text().indexOf(a.text()) > 24) continue
            val t = link(a)!!
            if (t == page || BAD_LINK.containsMatchIn(t) || a.text().none(Char::isLetter)) continue
            // il nome della missione può essere scritto senza link, con il link solo al mostro o al luogo
            val cell = if (el.tagName() != "tr") null else el.select("> td").map { it.text().trim() }.firstOrNull { c -> c.count(Char::isLetter) >= 3 }?.takeIf { it.length in 4..70 && !it.endsWith(":") && !it.contains(a.text()) }
            out.putIfAbsent(fold(cell ?: t), if (cell == null) step(a.text(), t, h3.ifEmpty { h2 }) else step(cell, t, h3.ifEmpty { h2 }, cell))
        }
        // in una pagina con tutte le missioni conta solo la parte della storia principale
        val main = out.values.filter { tipo(it.sezione) == Tipo.STORIA }
        return (if (main.size >= MIN) main else out.values.toList()).take(MAX)
    }

    private val NUMBERED = Regex("(?i)^(step|chapter|part|act|stage|capitolo|parte|atto|tappa) ?[0-9ivx]+ ?[:.–-]* ?|^\\d{1,2} ?[.):–-] ?")
    private fun head(el: Element) = (el.selectFirst(".mw-headline") ?: el).text().trim()
    private fun step(name: String, target: String, section: String, key: String = target) = Tappa("t" + Integer.toHexString(fold(key).hashCode()), name.trim().trim('"', '“', '”'), target, section)
    private fun link(a: Element): String? {
        if (a.hasClass("new") || a.hasClass("selflink") || a.hasClass("mw-selflink") || a.hasClass("external")) return null
        val m = Regex("^(?:https?://[^/]+)?(?:/[a-z-]{2,5})?/wiki/([^?#]+)").find(a.attr("href")) ?: return null
        val (t, cat) = WikiIndex.target(m.groupValues[1]) ?: return null
        return t.takeIf { !cat && !BAD_LINK.containsMatchIn(it) }
    }

    // ---------------------------------------------------------------- categorie di missioni
    private val PREV = Regex("(?i)^(previous|prev|preceded by|precedente|last|requires?|prerequisites?)\\b")
    private val NEXT = Regex("(?i)^(next|followed by|successiv[ao]|unlocks|leads to)\\b")

    private fun daCategoria(w: MediaWiki, titles: List<String>, short: List<String>, own: Boolean, mine: (String) -> Boolean): List<Trovato> {
        val kinds = listOf("Main Quests", "Main Missions", "Story Missions", "Story Quests", "Main Story Quests", "Walkthroughs", "Walkthrough", "Chapters")
        val direct = kinds.flatMap { k -> if (own) listOf(k) else short.flatMap { listOf("$k in $it", "$k ($it)", "$it $k") } }.chunked(50).parallel(3, 30) { c -> runCatching { w.categorySizes(c) }.getOrNull() }.filterNotNull().flatten()
        val names = (direct + listOf("main quest", "story mission", "walkthrough", "main mission", "chapter").parallel(3, 30) { q -> runCatching { w.searchCategories(q, 20) }.getOrNull() }.filterNotNull().flatten())
            .distinctBy { it.first }.filter { (n, size) -> size in MIN..90 && tipo(n).let { it != null && it <= Tipo.CAPITOLI } && !Regex("(?i)listings?|templates?|images?").containsMatchIn(n) && (own || mine(n) && GameIdentity(titles).isThis(n)) }
            .sortedByDescending { tipo(it.first)!!.peso }.take(2)
        return names.mapNotNull { (cat, _) ->
            runCatching {
                val pages = w.categoryMembers(cat).first.filter { !it.isCategory && !tipoElenco(it.title) }.map { it.title }.take(60)
                if (pages.size < MIN) return@runCatching null
                val links = HashMap<String, Pair<String?, String?>>()
                pages.parallel(5, 50) { p ->
                    val (real, html) = w.html(p); val site = w.site()
                    val box = WikiHtml.parse(html, site.base, site.articlePath).filterIsInstance<Block.Infobox>().firstOrNull()
                    fun of(re: Regex) = box?.rows?.firstOrNull { re.containsMatchIn(it.first) }?.second?.spans?.firstOrNull { it.kind == Rich.Kind.WIKI_LINK }?.target
                    val root = WikiHtml.root(html, site.base, site.articlePath)
                    Triple(real, of(PREV) ?: vicina(root, PREV), of(NEXT) ?: vicina(root, NEXT))
                }.filterNotNull().forEach { (t, a, b) -> links[t] = a to b }
                val ordered = catena(pages, links)
                val t = tipo(cat)!!
                Trovato(cat, t, (ordered ?: pages).map { step(it.replace(Regex("\\s*\\(.*?\\)$"), ""), it, "") }, if (ordered != null) t.peso + 5 else t.peso - 30, ordered != null)
            }.getOrNull()
        }
    }
    /** "Previous Quest | Next Quest" in una tabella: il link sta nella cella accanto oppure nella riga sotto, alla stessa altezza. */
    private fun vicina(root: Element, re: Regex): String? {
        for (th in root.select("th, td").take(120)) {
            if (th.text().length > 24 || !re.containsMatchIn(th.text().trim())) continue
            val row = th.parent() ?: continue
            val cells = row.children().filter { it.tagName() == "th" || it.tagName() == "td" }
            val under = if (cells.all { it.selectFirst("a") == null }) row.nextElementSibling()?.children()?.getOrNull(cells.indexOf(th)) else th.nextElementSibling()
            (under ?: th).select("a[href]").firstNotNullOfOrNull { link(it) }?.let { return it }
        }
        return null
    }
    private fun tipoElenco(t: String) = Regex("(?i)^(main|story|side)? ?(quests?|missions?)( in .*| \\(.*)?$").matches(t)

    /** Mette in fila le pagine seguendo "precedente"/"successiva". null se i collegamenti sono troppo pochi per fidarsi. */
    internal fun catena(pages: List<String>, links: Map<String, Pair<String?, String?>>): List<String>? {
        val by = pages.associateBy { fold(it) }
        val next = HashMap<String, MutableList<String>>(); val before = HashMap<String, Int>()
        val edges = HashSet<Pair<String, String>>()
        for ((p, l) in links) {
            val me = by[fold(p)] ?: continue
            l.first?.let { by[fold(it.substringBefore('#'))] }?.let { edges += it to me }
            l.second?.let { by[fold(it.substringBefore('#'))] }?.let { edges += me to it }
        }
        for ((a, b) in edges) if (a != b) { next.getOrPut(a) { ArrayList() } += b; before[b] = (before[b] ?: 0) + 1 }
        if (edges.size * 10 < pages.size * 6) return null
        // prima le missioni più lontane dalla fine: una diramazione corta finisce accanto al punto in cui si ricongiunge
        val dist = HashMap<String, Int>()
        fun far(p: String, seen: Set<String>): Int = dist[p] ?: (next[p].orEmpty().filter { it !in seen }.maxOfOrNull { 1 + far(it, seen + p) } ?: 0).also { dist[p] = it }
        val linked = pages.filter { it in next || it in before }
        linked.forEach { far(it, setOf(it)) }
        val out = ArrayList<String>(); val left = HashMap(before)
        val ready = linked.filter { (before[it] ?: 0) == 0 }.toMutableList()
        while (ready.isNotEmpty()) {
            val p = ready.sortedWith(compareByDescending<String> { dist[it] ?: 0 }.thenBy { it }).first()
            ready -= p; out += p
            for (n in next[p].orEmpty()) { left[n] = (left[n] ?: 1) - 1; if (left[n] == 0) ready += n }
        }
        return out.takeIf { it.size >= MIN && it.size * 10 >= pages.size * 6 }
    }

    // ---------------------------------------------------------------- cosa c'è in una tappa
    /** Le cose da non perdere in una tappa: le pagine nominate lì che la wiki mette tra boss, collezionabili, personaggi… */
    data class Dettagli(val intro: String, val fatti: List<Pair<String, String>>, val gruppi: List<Pair<GuideTopics.Topic, List<String>>>)
    /** Lascia nella pagina solo quello che sta tra il titolo della sezione e il titolo successivo dello stesso livello. */
    private fun soloSezione(root: Element, title: String) {
        val all = root.select("h1, h2")
        val i = all.indexOfFirst { head(it) == title }.takeIf { it >= 0 } ?: return
        val from = all[i]; val to = all.getOrNull(i + 1)
        // in ordine di pagina: si tolgono gli elementi senza figli di blocco fuori dall'intervallo
        var inside = false
        val drop = ArrayList<Element>()
        for (e in root.allElements) { if (e === from) inside = true; if (to != null && e === to) inside = false; if (!inside && e !== root && from !in e.allElements) drop += e }
        drop.forEach { it.remove() }
    }
    private val INTERESTING = listOf("boss", "collezionabili", "armi", "armature", "oggetti", "personaggi", "luoghi")

    fun dettagli(w: MediaWiki, page: String, titles: List<String> = emptyList()): Dettagli {
        val site = w.site()
        // "Bosses in Hyrule Warriors" non fa di Link un boss di Breath of the Wild
        val id = GameIdentity(titles, site.name, w.api)
        // e il generico "Bosses" vale solo se la wiki non precisa in quale gioco lo è
        fun fits(cs: List<String>, t: GuideTopics.Topic): Boolean {
            val m = cs.filter { GuideTopics.matchScore(it, t) >= 3 }
            if (titles.isEmpty() || m.isEmpty()) return m.isNotEmpty()
            val who = m.map { id.about(it).first }
            return GameIdentity.About.THIS in who || GameIdentity.About.OTHER !in who
        }
        val (real, html) = w.html(page.substringBefore('#'))
        val blocks = WikiHtml.parse(html, site.base, site.articlePath)
        val root = WikiHtml.root(html, site.base, site.articlePath)
        root.select(".navbox, .ranger-navbox, .toc, #toc, .references, .reflist, .hatnote").remove()
        val part = page.substringAfter('#', "")
        if (part.isNotEmpty()) soloSezione(root, part)
        val names = root.select("a[href]").mapNotNull { link(it) }.filter { it != real && !it.startsWith("$real/") && '/' !in it }.distinctBy { fold(it) }.take(100)
        val cats = if (names.isEmpty()) emptyMap() else runCatching { w.categoriesOf(names, visibleOnly = true) }.getOrDefault(emptyMap())
        val topics = GuideTopics.TOPICS.associateBy { it.key }
        val by = LinkedHashMap<String, MutableList<String>>()
        for (n in names) {
            val k = INTERESTING.firstOrNull { k -> fits(cats[n].orEmpty(), topics.getValue(k)) } ?: continue
            by.getOrPut(k) { ArrayList() } += n
        }
        val box = if (part.isEmpty()) blocks.filterIsInstance<Block.Infobox>().firstOrNull() else null
        return Dettagli(
            if (part.isEmpty()) blocks.filterIsInstance<Block.Para>().firstOrNull { it.rich.text.length > 50 }?.rich?.text.orEmpty().take(420)
            else root.select("p, li").map { it.text().trim() }.firstOrNull { it.length > 50 }.orEmpty().take(420),
            box?.rows.orEmpty().filter { it.first.isNotBlank() && !it.second.isBlank && !PREV.containsMatchIn(it.first) && !NEXT.containsMatchIn(it.first) }.map { it.first to it.second.text.replace('\n', ' ').trim().take(110) }.take(4),
            INTERESTING.mapNotNull { k -> by[k]?.let { topics.getValue(k) to it.take(12) } },
        )
    }
}

// -------------------------------------------------------------------- una spunta sola per percorso, checklist e mappe
/** Segna fatta (o da fare) una pagina ovunque compaia: percorso, checklist e segnaposti delle mappe proprie. */
fun GuideData.segna(chiave: String, fatto: Boolean): GuideData {
    val k = fold(chiave)
    if (k.isEmpty()) return this
    val found = trovati.toMutableMap()
    for (m in mappe) m.segnaposti.unico(k)?.let { id ->
        val l = found[m.foundKey].orEmpty()
        if (fatto && id !in l) found[m.foundKey] = l + id else if (!fatto && id in l) found[m.foundKey] = l - id
    }
    return copy(
        percorso = percorso?.let { p -> p.copy(tappe = p.tappe.map { if (it.chiave == k) it.copy(fatto = fatto) else it }) },
        checklist = checklist.map { if (fold(it.pagina ?: it.testo) == k) it.copy(fatto = fatto) else it },
        trovati = found,
    )
}

/** L'unico segnaposto con questo nome o questa pagina (con più segnaposti uguali, come "Seme dorato", non si sa quale sia). */
fun List<InteractiveMap.Marker>.unico(chiave: String): String? {
    val k = fold(chiave)
    return filter { fold(it.link.substringBefore('#')) == k || fold(it.title) == k }.map { it.id }.distinct().singleOrNull()
}

/** È una cosa che si può segnare anche fuori dalla mappa? */
fun GuideData.conosce(chiave: String): Boolean { val k = fold(chiave); return k.isNotEmpty() && (percorso?.tappe.orEmpty().any { it.chiave == k } || checklist.any { fold(it.pagina ?: it.testo) == k }) }

/** Segnaposti di una mappa (anche della wiki) che corrispondono a cose già spuntate nel percorso o nella checklist. */
fun GuideData.giaFatti(segnaposti: List<InteractiveMap.Marker>): List<String> =
    (percorso?.tappe.orEmpty().filter { it.fatto }.map { it.chiave } + checklist.filter { it.fatto }.map { fold(it.pagina ?: it.testo) }).distinct().mapNotNull { segnaposti.unico(it) }
