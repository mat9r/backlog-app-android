package it.backlog.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.net.URLDecoder

/**
 * L'indice di una wiki, pronto da sfogliare nell'app: gli argomenti che gli autori hanno messo nel menu del sito, nei
 * riquadri di navigazione e nella pagina del gioco. Su una wiki di serie si tengono solo le voci di questo gioco
 * (o quelle generali, segnate come tali).
 */
object WikiIndex {
    data class Entry(val label: String, val target: String, val category: Boolean = false)
    /** [ofSeries]: voce generale di una wiki che copre più giochi. */
    data class Card(val title: String, val entries: List<Entry>, val ofSeries: Boolean = false, val topic: GuideTopics.Topic? = null, /** pagine della categoria, se si sa */ val size: Int = 0) {
        /** una voce sola si apre direttamente, senza passare dall'elenco */
        val single: Entry? get() = entries.singleOrNull()
    }
    data class Home(
        val page: String?, val intro: String, val image: String?, val facts: List<Pair<String, String>>,
        val sections: List<String>, val cards: List<Card>,
    )

    /** [heading]: solo un titolo del menu, senza un collegamento esplicito. */
    class Node(val label: String, val target: String?, val category: Boolean, val heading: Boolean = false) {
        val children = ArrayList<Node>()
        val name get() = target ?: label
        internal fun all(): List<Node> = children.flatMap { listOf(it) + it.all() }
    }

    private const val MAX_CARDS = 40
    private val SERVICE_NS = Regex("(?i)^(special|speciale|project|help|aiuto|user|utente|template|mediawiki|file|forum|board|blog|user blog|guidelines|message wall|support|module|talk|w|wikipedia|mb|[^:]*wiki)( talk)?:.*")
    private val SERVICE = Regex(
        "(?i)^(search|toolbox|languages|navigation|site navigation|browse|(wiki )?community|community (portal|rules)|wiki|rules and guidelines|meta|help|social( media)?|similar wikis|related wikis|partner.*|affiliate.*|gamepedia|wiki\\.gg|" +
            "getting involved|image requests|wiki maintenance|maintenance|policies|policy|rules|wiki rules|guidelines|editing.*|contribut.*|staff|admin.*|discord|forums?|about|updates?|(game )?versions?|" +
            "main page|random page|recent changes|recent.*|image gallery|videos?|images?|files?|polls?|blogs?|news|official.*|external.*|templates?|sandbox|cargo.*|style guide|.* wiki|to ?do.*|wanted.*)$",
    )
    /** Rami del menu che elencano i giochi della serie: conta solo quello che c'è sotto il nostro. */
    private val GAMES = Regex("(?i)^(games?|game list|(main )?series|all games|franchise|titles)$")
    /** Parti di una pagina che non sono argomenti di gioco. */
    private val NOT_TOPIC = Regex(
        "(?i)\\b(story|plot|synopsis|setting|development|reception|references?|notes?|footnotes|external|gallery|galleries|trailers?|videos?|credits|see also|version|versions|updates?|patch|media|soundtrack|" +
            "music|pre-?release|trivia|staff|sales|requirements|purchase|editions?|names?|languages?|etymology|cast|voice|errors|glitches|quotes|sources|awards|legacy|marketing|localization|differences|changes|bugs|appearances|links|releases?|poll|staff|differenze|promotion.*|merchandise|navigation|(further |game )?info(rmation)?|listings|nomenclature|speedruns?|ports|remakes|brands|description|features|news|controvers.*|criticism|you shouldn.?t see this|transcripts?|timeframe|featured|did you know|credits|projects|recommendations)\\b",
    )

    // ---------------------------------------------------------------- menu del sito
    /** Menu scritto come elenco puntato ("** Bosses (Silksong)|Bosses"): è una pagina di servizio di ogni wiki. */
    fun parseMenu(text: String): List<Node> {
        val root = Node("", null, false)
        val stack = ArrayList<Node>().apply { add(root) }
        for (line in text.replace(Regex("(?s)<!--.*?-->"), "").lines()) {
            val m = Regex("^\\s*(\\*+)\\s*(.*?)\\s*$").find(line) ?: continue
            val depth = m.groupValues[1].length
            val raw = m.groupValues[2].replace("[[", "").replace("]]", "")
            if (raw.isEmpty()) continue
            // certi menu contengono HTML nelle etichette: "<a class="disabled">Gear</a>"
            fun plain(s: String) = if ('<' in s) Jsoup.parse(s).text().trim() else s.trim()
            val left = plain(raw.substringBefore('|')); val right = plain(raw.substringAfter('|', ""))
            val (t, cat) = target(left) ?: (null to false)
            val label = right.ifEmpty { (t ?: left).substringAfterLast('#') }.replace('_', ' ')
                // chiave di un menu senza traduzione: "Useful-pages"
                .let { if (t == null || depth == 1 && right.isEmpty()) it.replace(Regex("(?<=[a-z])-(?=[a-z])"), " ") else it }
            if ("{{" in label || label.isEmpty()) continue
            while (stack.size > depth) stack.removeAt(stack.lastIndex)
            val n = Node(label, t, cat, heading = depth == 1 && right.isEmpty())
            stack.last().children += n
            stack += n
        }
        return root.children
    }

    /** Pagina o categoria a cui porta una voce; null se è un link esterno o una pagina di servizio. */
    fun target(raw: String): Pair<String, Boolean>? {
        val t = runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw).replace('_', ' ').trim().removePrefix(":").trim()
        if (t.isEmpty() || t.startsWith("#") || t.startsWith("//") || "://" in t || "{{" in t || t.endsWith("-url") || t in setOf("mainpage", "portal", "helppage", "aboutpage")) return null
        val c = Regex("(?i)^(category|categoria)\\s*:\\s*(.+)$").find(t)
        if (c != null) return c.groupValues[2].substringBefore('#').trim().let { if (SERVICE.matches(it)) null else it to true }
        return if (SERVICE_NS.matches(t)) null else t to false
    }

    // ---------------------------------------------------------------- di quale gioco si parla
    /** [others]: seguiti e derivati ospitati sulla wiki dedicata a questo gioco. */
    class Scope(val titles: List<String>, siteName: String, api: String, val own: Boolean, private val others: OtherGames, otherNames: Set<String>) {
        private val id = GameIdentity(titles, siteName, api)
        private val topicWords = GuideTopics.TOPICS.flatMap { t -> t.words.flatMap { fold(it).split(" ") } }.toSet()
        private val mine = titles.flatMap { fold(it).split(" ") }.toSet()
        /** ciò che nel nome di un altro gioco lo distingue da questo: "nightreign", "silksong" */
        private val foreign = otherNames.mapNotNull { n -> fold(n).split(" ").lastOrNull { it.length >= 5 && it !in mine && it !in topicWords } }.toSet()

        private val short = (id.shortNames().map { fold(it) }).toSet()
        private val folded = titles.map { arabic(fold(it)) }
        /** Sulla wiki di un gioco il seguito si riconosce dal numero ("Slay the Spire 2") o dalla sigla delle sue pagine ("StS2:Acts"). */
        internal fun sequel(name: String): Boolean {
            Regex("^(?!DLC|NPC|FAQ|PV[PE])([A-Z][A-Za-z]?[A-Z]?[A-Z])(\\d*):\\S").find(name)?.let { m ->
                val (letters, n) = m.destructured
                return folded.none { t ->
                    var i = 0
                    for (ch in t) if (i < letters.length && ch == letters[i].lowercaseChar()) i++
                    i == letters.length && t.split(" ").lastOrNull { it.all(Char::isDigit) }.orEmpty() == n
                }
            }
            val f = arabic(fold(name))
            return folded.isNotEmpty() && folded.all { t ->
                val words = t.split(" "); val mine = words.last().toIntOrNull()
                val base = if (mine != null) words.dropLast(1).joinToString(" ") else t
                val n = f.removePrefix("$base ").takeIf { base.isNotEmpty() && it != f }?.substringBefore(' ')?.toIntOrNull()
                n != null && n in 1..20 && n != (mine ?: 1)
            }
        }
        fun isGame(name: String) = titles.any { titleSimilarity(name.substringBefore(" ("), it) >= 0.85 } || fold(name) in short
        fun about(name: String): GameIdentity.About {
            if (isGame(name)) return GameIdentity.About.THIS
            if (own) return if (sequel(name) || others.owns(name.replace(Regex("[:–—]"), " ").replace(Regex("\\s+"), " ")) || fold(name).split(" ").any { it in foreign }) GameIdentity.About.OTHER else GameIdentity.About.NONE
            return id.about(name).first
        }
        fun other(n: Node): Boolean {
            val a = about(n.name)
            if (a == GameIdentity.About.THIS) return false
            // un ramo senza nome utile si riconosce dalle voci che contiene; se c'è anche questo gioco si guarda dentro
            val abouts = n.all().map { about(it.name) }
            if (abouts.any { it == GameIdentity.About.THIS }) return false
            return a == GameIdentity.About.OTHER || abouts.isNotEmpty() && abouts.count { it == GameIdentity.About.OTHER } * 3 >= abouts.size
        }
    }

    /** Gli argomenti del menu: ogni ramo diventa una scheda, le voci sciolte diventano schede da sole. */
    fun menuCards(nodes: List<Node>, scope: Scope): List<Card> {
        val out = ArrayList<Card>()
        fun entry(n: Node) = if (n.heading && n.children.isNotEmpty()) null else n.target?.let { Entry(n.label, it, n.category) }
        fun walk(l: List<Node>, inGame: Boolean, top: Boolean) {
            // accanto al ramo di questo gioco ci sono i rami degli altri giochi della serie
            val games = !scope.own && l.any { it.children.isNotEmpty() && scope.isGame(it.name) }
            for (n in l) {
                if (games && !scope.isGame(n.name) && scope.about(n.name) != GameIdentity.About.THIS) continue
                if (GAMES.matches(n.label)) { walk(n.children.filter { it.children.isNotEmpty() && (scope.isGame(it.name) || scope.about(it.name) == GameIdentity.About.THIS) }, false, false); continue }
                if (scope.other(n) || SERVICE.matches(n.label) && !(n.all().any { scope.about(it.name) == GameIdentity.About.THIS })) continue
                val mine = inGame || scope.own || scope.about(n.name) == GameIdentity.About.THIS
                val kids = n.children.filter { !scope.other(it) }
                when {
                    kids.isEmpty() -> entry(n)?.takeIf { !scope.isGame(it.target) }?.let { out += card(n.label, listOf(it), !mine) }
                    scope.isGame(n.name) || SERVICE.matches(n.label) || top && kids.any { it.children.isNotEmpty() } -> {
                        // l'introduzione al ramo ("Hornet") resta raggiungibile
                        entry(n)?.takeIf { !scope.isGame(it.target) }?.let { out += card(n.label, listOf(it), !mine) }
                        walk(kids, mine, false)
                    }
                    else -> {
                        val e = (listOfNotNull(entry(n)) + n.all().filter { k -> !scope.other(k) && !SERVICE.matches(k.label) }.mapNotNull(::entry)).distinctBy { fold(it.target) + it.category }
                        if (e.isNotEmpty()) out += card(n.label, e, !mine)
                    }
                }
            }
        }
        walk(nodes, false, true)
        // "Boss" dentro "Personaggi" o "Aree": gli argomenti importanti hanno anche una scheda propria
        val inside = out.filter { !it.ofSeries && it.entries.size > 1 }.flatMap { c -> c.entries.mapNotNull { e -> topicOf(e.label)?.takeIf { it != c.topic }?.let { card(e.label, listOf(e), false) } } }
        return out + inside.filter { i -> out.none { fold(it.title) == fold(i.title) || it.topic == i.topic } }.distinctBy { it.title }
    }

    private fun card(title: String, e: List<Entry>, ofSeries: Boolean): Card {
        // "MHWilds: Locations" -> "Locations"
        val t = title.substringAfter(": ").takeIf { ": " in title && GuideTopics.looksAcronym(title.substringBefore(": ")) && it.isNotBlank() } ?: title
        return Card(t.replaceFirstChar(Char::uppercase), e, ofSeries, topicOf(t))
    }

    /** Se la wiki non ha un menu per questo gioco valgono gli argomenti di Esplora, e in mancanza anche quelli di tutta la serie. */
    fun withTopics(home: Home, topics: List<GuideTopics.Found>): Home {
        val (series, mine) = home.cards.partition { it.ofSeries }
        fun cards(ofSeries: Boolean) = topics.filter { it.ofSeries == ofSeries }.map { f -> Card(f.category, listOf(Entry(f.category, f.category, true)), ofSeries, f.topic) }
        val own = mine + if (mine.size < FEW) cards(false) else emptyList()
        return home.copy(cards = merge(own + series + if (own.size + series.size < FEW) cards(true) else emptyList()))
    }
    const val FEW = 4

    /** Un solo elenco di argomenti: [main] quelli da mostrare subito, [more] tutto il resto (doppioni compresi: spesso sono elenchi diversi). */
    data class Subjects(val main: List<Card>, val more: List<Card>)

    /**
     * Unisce gli argomenti presi dalle categorie ([topics]) e l'indice scritto dalla wiki ([cards]).
     * Ogni argomento riconosciuto compare una volta sola; prima quelli di questo gioco, poi quelli di tutta la serie se sono pochi.
     */
    fun subjects(cards: List<Card>, topics: List<GuideTopics.Found>, max: Int = 14): Subjects {
        val fromTopics = topics.map { f -> Card(f.category, listOf(Entry(f.category, f.category, true)), f.ofSeries, f.topic, f.size) }
        fun same(a: Card, b: Card) = a.single != null && b.single != null && a.single!!.category == b.single!!.category && fold(a.single!!.target) == fold(b.single!!.target)
        val all = ArrayList<Card>()
        for (c in fromTopics + cards) if (all.none { same(it, c) }) all += c
        val main = ArrayList<Card>()
        fun take(l: List<Card>) { for (c in l) if (main.size < max && (c.topic == null || main.none { it.topic == c.topic })) main += c }
        take(all.filter { !it.ofSeries && it.topic != null }); take(all.filter { !it.ofSeries && it.topic == null })
        if (main.size < FEW) take(all.filter { it.ofSeries })
        return Subjects(main, all.filter { c -> main.none { it === c } })
    }

    /** Argomento riconosciuto ("Bosses" -> Boss), per icona e nome italiano. */
    fun topicOf(title: String): GuideTopics.Topic? = GuideTopics.TOPICS.map { it to GuideTopics.matchScore(title, it) }.filter { it.second >= 3 }.maxByOrNull { it.second }?.first

    // ---------------------------------------------------------------- riquadri ed elenchi della pagina del gioco
    private fun links(els: List<Element>): List<Entry> = els.mapNotNull { a ->
        if (a.hasClass("new") || a.hasClass("selflink") || a.hasClass("mw-selflink") || a.hasClass("image")) return@mapNotNull null
        val href = a.attr("href")
        val m = Regex("^(?:https?://[^/]+)?(?:/[a-z-]{2,5})?/wiki/([^?#]+)$").find(href) ?: return@mapNotNull null
        val (t, cat) = target(m.groupValues[1]) ?: return@mapNotNull null
        val label = a.text().trim().ifEmpty { a.attr("title").trim() }.ifEmpty { t }
        if (label.length > 70 || SERVICE.matches(t)) null else Entry(label, t, cat)
    }.distinctBy { fold(it.target) + it.category }

    /** Riquadri di navigazione in fondo alla pagina: ogni riga è un argomento con le sue pagine. */
    fun navboxCards(root: Element, scope: Scope): List<Card> {
        val out = ArrayList<Card>()
        val boxes = root.select(".navbox, .ranger-navbox").filter { b -> b.parents().none { it.hasClass("navbox") || it.hasClass("ranger-navbox") } }
        for (b in boxes) {
            b.select(".navbar, .ranger-meta, .noprint").remove()
            val title = b.selectFirst(".navbox-title, .ranger-title-text, th")?.text()?.trim().orEmpty()
            val aboutBox = scope.about(title)
            if (aboutBox == GameIdentity.About.OTHER || GAMES_LIST.containsMatchIn(title)) continue
            val rows = b.select(".ranger-row").map { it.selectFirst(".ranger-group")?.text() to it.selectFirst(".ranger-listbox") } +
                b.select("tr").filter { tr -> tr.children().size in 2..3 && tr.children().any { it.tagName() == "th" || it.hasClass("navbox-group") } && tr.children().last()!!.tagName() == "td" }
                    .map { it.child(0).text() to it.children().last() }
            for ((g, list) in rows) {
                val name = g?.trim().orEmpty()
                if (name.length !in 2..45 || list == null || NOT_TOPIC.containsMatchIn(name) || SERVICE.matches(name)) continue
                val a = scope.about(name)
                if (a == GameIdentity.About.OTHER || !scope.own && aboutBox != GameIdentity.About.THIS && a != GameIdentity.About.THIS) continue
                val e = links(list.select("a[href]")).filter { scope.about(it.target) != GameIdentity.About.OTHER && !scope.isGame(it.target) }
                if (e.size >= 2) out += card(name, e, false)
            }
        }
        return out
    }
    private val GAMES_LIST = Regex("(?i)\\b(games|series|franchise|releases?|titles|media|staff|developers?|publishers?|consoles?|credits)\\b")

    private fun onlyLinks(el: Element, percent: Int = 80): Boolean {
        val all = el.text().count { it.isLetterOrDigit() }
        return all > 0 && el.select("a[href]").sumOf { a -> a.text().count { it.isLetterOrDigit() } } * 100 >= all * percent
    }

    /** Barra di collegamenti in cima alla pagina del gioco ("Weapons · Armor · Skills · Quests"): ogni voce è un argomento. */
    fun barCards(root: Element, scope: Scope): List<Card> {
        for (el in root.select("p, center, div, td")) {
            if (el.previousElementSiblings().any { it.tagName() == "h2" }) break
            if (el.text().length > 600 || el.select("a[href]").size !in 4..40 || !onlyLinks(el, 65) || el.parents().any { it.hasClass("portable-infobox") || it.hasClass("infobox") } || el.hasClass("portable-infobox")) continue
            val l = links(el.select("a[href]")).filter { scope.about(it.target) != GameIdentity.About.OTHER && !scope.isGame(it.target) }
            val mine = if (scope.own) l else l.filter { scope.about(it.target) == GameIdentity.About.THIS }
            if (mine.size >= 3) return mine.map { card(it.label, listOf(it), false) }
        }
        return emptyList()
    }

    /** Elenchi della pagina: "Characters", "Items"… con almeno quattro voci collegate. */
    fun sectionCards(root: Element, scope: Scope): List<Card> {
        val out = LinkedHashMap<String, LinkedHashMap<String, Entry>>()
        var cur: String? = null
        for (el in root.select("h2, h3, li, tr, .gallerybox, .wikia-gallery-item, .lightbox-caption")) {
            if (el.tagName() == "h2") { cur = (el.selectFirst(".mw-headline") ?: el).text().trim().takeIf { it.length in 3..45 && !NOT_TOPIC.containsMatchIn(it) && !SERVICE.matches(it) }; continue }
            if (el.tagName() == "h3") continue
            val s = cur ?: continue
            if (el.parents().any { it.hasClass("navbox") || it.hasClass("ranger-navbox") || it.hasClass("portable-infobox") || it.hasClass("toc") || it.hasClass("infobox") || it.hasClass("references") }) continue
            // conta il primo link di ogni voce: gli altri sono nella spiegazione. Se la riga è fatta solo di link valgono tutti
            val l = links(el.select("a[href]")).filter { scope.about(it.target) != GameIdentity.About.OTHER && !scope.isGame(it.target) }
            for (e in if (onlyLinks(el)) l else l.take(1)) out.getOrPut(s) { LinkedHashMap() }.putIfAbsent(fold(e.target) + e.category, e)
        }
        return out.filter { it.value.size >= 4 }.flatMap { (k, v) ->
            // un elenco di sole categorie ("Categories") è già un indice: ogni categoria è una scheda
            if (v.values.all { it.category }) v.values.map { card(it.label, listOf(it), false) } else listOf(card(k, v.values.take(150), false))
        }
    }

    /** Unisce le schede uguali e toglie quelle che ripetono voci già presenti. */
    fun merge(cards: List<Card>): List<Card> {
        val cards = cards.filter { c -> !SERVICE.matches(c.title) && c.single?.let { !it.category && SERVICE.matches(it.target) } != true }
        val out = LinkedHashMap<String, Card>()
        for (c in cards) {
            val k = fold(c.title); val old = out[k]
            val keys = { x: Card -> x.entries.map { fold(it.target) + it.category }.toSet() }
            if (old != null) { if (old.ofSeries == c.ofSeries || c.ofSeries) out[k] = old.copy(entries = (old.entries + c.entries).distinctBy { fold(it.target) + it.category }) ; continue }
            val mine = keys(c)
            if (out.values.any { o -> val ko = keys(o); mine.count { it in ko } * 5 >= mine.size * 4 && (mine.size > 1 || ko.size == 1) }) continue
            out[k] = c
        }
        return out.values.sortedBy { it.ofSeries }.take(MAX_CARDS)
    }

    // ---------------------------------------------------------------- tutto insieme
    fun load(w: MediaWiki, titles: List<String>, own: Boolean, gamePage: String?): Home {
        val site = w.site()
        val menus = w.menus().map(::parseMenu)
        val names = menus.flatten().flatMap { listOf(it) + it.all() }.flatMap { listOfNotNull(it.target, it.label) }.distinct()
        // i seguiti ospitati su questa wiki: dal menu e dalle pagine che allungano il titolo ("Hollow Knight: Silksong")
        val near = if (own) names + titles.take(2).flatMap { t -> runCatching { w.prefix(t, 50) }.getOrDefault(emptyList()) } else emptyList()
        val cand = if (own) OtherGames.candidates(near, titles) else emptyMap()
        val others = if (own) OtherGames.on(w, near, titles) else OtherGames(emptySet())
        val scope = Scope(titles, site.name, w.api, own, others, cand.filter { others.owns(it.key) }.keys)
        val page = gamePage?.let { p -> runCatching { w.html(p) }.getOrNull() }
        val cards = ArrayList<Card>()
        // il menu più ricco per questo gioco, poi l'altro
        menus.map { menuCards(it, scope) }.sortedByDescending { l -> l.filter { !it.ofSeries }.sumOf { it.entries.size } }.forEach { cards += it }
        var blocks = emptyList<Block>()
        if (page != null) {
            val root = WikiHtml.root(page.second, site.base, site.articlePath)
            cards += barCards(root, scope)
            cards += navboxCards(root, scope)
            // gli elenchi della pagina servono se menu e riquadri dicono poco
            if (cards.count { !it.ofSeries } < 8) cards += sectionCards(root, scope)
            blocks = WikiHtml.parse(page.second, site.base, site.articlePath)
        }
        // una wiki dedicata senza menu utile: si legge la pagina principale
        if (own && cards.sumOf { it.entries.size } < 12) runCatching { w.html(site.mainPage) }.getOrNull()?.let { (_, h) ->
            val root = WikiHtml.root(h, site.base, site.articlePath)
            cards += navboxCards(root, scope); cards += sectionCards(root, scope)
            val all = links(root.select("a[href]"))
                .filter { scope.about(it.target) != GameIdentity.About.OTHER && !scope.isGame(it.target) && '/' !in it.target && !Regex("(?i)version|history|console|platform|patch").containsMatchIn(it.target) }
            if (all.size >= 4) cards += card("Dalla pagina principale", all.take(120), false)
        }
        val infobox = blocks.filterIsInstance<Block.Infobox>().firstOrNull()
        val paras = blocks.filterIsInstance<Block.Para>()
        return Home(
            page = page?.first,
            intro = (paras.firstOrNull { p -> p.rich.text.length > 60 && p.rich.spans.filter { it.kind == Rich.Kind.WIKI_LINK }.sumOf { it.end - it.start } * 2 < p.rich.text.length } ?: paras.firstOrNull())?.rich?.text.orEmpty().take(900),
            image = infobox?.image ?: blocks.imageUrls().firstOrNull(),
            facts = infobox?.rows.orEmpty().filter { it.first.isNotBlank() && !it.second.isBlank }.map { it.first to it.second.text.replace('\n', ' ').trim().take(140) }.take(8),
            sections = blocks.filterIsInstance<Block.Heading>().filter { it.level == 2 }.map { it.text }.distinct(),
            cards = existing(w, merge(cards.map { c -> c.copy(entries = c.entries.filter { fold(it.target) != fold(site.mainPage) && fold(it.target) != fold(site.name) }) }.filter { it.entries.isNotEmpty() })),
        )
    }

    /** Toglie le schede con una voce sola che portano a pagine o categorie che non esistono. */
    private fun existing(w: MediaWiki, cards: List<Card>): List<Card> {
        val single = cards.mapNotNull { it.single }
        val pages = single.filter { !it.category }.map { it.target.substringBefore('#') }.distinct()
        val cats = single.filter { it.category }.map { it.target }.distinct()
        // se il controllo non riesce si tiene tutto: meglio una voce vuota che un indice sparito
        val okP = if (pages.isEmpty()) emptySet() else runCatching { w.existing(pages).toSet() }.getOrDefault(pages.toSet())
        val okC = if (cats.isEmpty()) emptySet() else runCatching { w.categorySizes(cats).map { fold(it.first) }.toSet() }.getOrDefault(cats.map { fold(it) }.toSet())
        return cards.filter { c -> val e = c.single ?: return@filter true; if (e.category) fold(e.target) in okC else e.target.substringBefore('#') in okP }
    }
}
