package it.backlog.core

import java.util.concurrent.ConcurrentHashMap

/**
 * Tiene, tra le pagine di una wiki, quelle del gioco di cui si legge la guida. È lo stesso filtro per tutte le ricerche:
 * casella di ricerca, elenchi delle categorie, immagini di mappa, pagine offline.
 *
 * Una pagina quasi mai dice nel titolo di quale gioco parla, ma lo dicono le sue categorie: "Bosses in Majora's Mask",
 * "MH4U Monsters", "Paper Mario: The Origami King items". Che un nome sia davvero un gioco lo conferma la wiki stessa,
 * che mette le pagine dei giochi in una categoria "Games".
 */
class GameFilter(private val w: MediaWiki, titles: List<String>, private val own: Boolean, siteName: String = "") {
    /** [mine] = di questo gioco; [general] = la wiki non dice di quale; [others] = di altri giochi. */
    data class Split<T>(val mine: List<T> = emptyList(), val general: List<T> = emptyList(), val others: List<T> = emptyList()) {
        val shown get() = mine + general
        val all get() = mine + general + others
        operator fun plus(o: Split<T>) = Split(mine + o.mine, general + o.general, others + o.others)
    }

    private val titles = titles.filter { it.isNotBlank() }
    private val id = GameIdentity(this.titles, siteName, w.api)
    private val scope = WikiIndex.Scope(this.titles, siteName, w.api, own, OtherGames(emptySet()), emptySet())
    /** Titoli del capostipite: su una pagina di Hades II, "(Hades)" è l'altro gioco. */
    private val roots = this.titles.flatMap { t -> listOfNotNull(GameIdentity.seriesName(t), t.split(Regex("[:–—]| - "))[0].trim().takeIf { it != t && it.none(Char::isDigit) }) }
        .map { fold(it) }.filter { r -> this.titles.none { fold(it) == r } }.toSet()
    /** Parole del titolo che sono anche nel nome della wiki: "mario", "hunter". */
    private val franchise = this.titles.flatMap { GameIdentity.tokens(it) }.filter { t -> t.length >= 4 && !t.all(Char::isDigit) && t in fold(siteName).replace(" ", "") }.toSet()
    private val nums = this.titles.flatMap { GameIdentity.tokens(it) }.filter { it.all(Char::isDigit) }.toSet()

    /** "MH", "XC": le sigle degli altri giochi della serie cominciano come quella di questo. */
    private val initials = this.titles.firstOrNull().orEmpty().split(" ").mapNotNull { it.firstOrNull()?.takeIf(Char::isUpperCase) }.take(2).joinToString("").ifEmpty { "-" }
    private val folded = this.titles.map(::fold).toSet()
    private val smash = "smash" in folded.joinToString() || "mario" in fold(siteName) || "smash" in fold(siteName)

    /** Nomi già controllati sulla wiki. */
    private val known = ConcurrentHashMap<String, GameIdentity.About>()

    private fun mine(name: String): Boolean = fold(name) in folded || !own && id.isThis(name)

    /** La pagina [title] della wiki, chiesta come [asked]: è un altro gioco, questo (o una sua espansione) o altro? */
    internal fun judge(asked: String, title: String, cats: List<String>): GameIdentity.About {
        val t = fold(title); val words = GameIdentity.tokens(asked)
        // "Game" può portare alla pagina del gioco: conta solo se il nome è davvero quello
        if (!GuideTopics.looksAcronym(asked) && (words.isEmpty() || !GameIdentity.tokens(title).containsAll(words)) || GENERATION.matches(asked)) return GameIdentity.About.NONE
        if (t in folded) return GameIdentity.About.THIS
        if (!smash && t.startsWith("super smash bros")) return GameIdentity.About.NONE
        val game = cats.any { GAME_PAGE.containsMatchIn(it) }
        val longer = titles.any { t.startsWith(fold(it) + " ") && sameNumbers(it, title) }
        // "Xenoblade Chronicles 2: Torna", "Monster Hunter Rise: Sunbreak" sono espansioni; "Elden Ring Nightreign" un altro gioco
        if (longer && (cats.any { fold(it) in folded } || !own && game)) return GameIdentity.About.THIS
        return if (game || longer && cats.any { fold(it) == t }) GameIdentity.About.OTHER else GameIdentity.About.NONE
    }

    /** Pezzi di un nome che potrebbero essere il titolo di un gioco. */
    private fun qualifiers(name: String, category: Boolean): List<Pair<String, Boolean>> {
        val out = LinkedHashSet<String>()
        PAREN.findAll(name).forEach { out += it.groupValues[1].trim() }
        val bare = name.replace(PAREN, " ").trim()
        IN.find(bare)?.let { out += it.groupValues[1].trim() }
        val sure = out.toSet() + bare.split('/').drop(1).map { it.trim() }
        if (category) {
            // "Paper Mario: The Origami King items": il titolo è tutto tranne le ultime parole, che sono minuscole
            val ws = bare.split(" ").filter { it.isNotEmpty() }
            for (k in 0..3) if (ws.size - k >= 2 || k > 0 && ws.size - k == 1 && ws[0].length >= 4) out += ws.dropLast(k).joinToString(" ")
        } else out += sure
        return out.filter { it.length in 2..70 && it.first().let { c -> c.isUpperCase() || c.isDigit() } && '|' !in it && '#' !in it }.map { it to (it in sure) }
    }

    private fun acronyms(name: String, category: Boolean): List<String> {
        val first = name.trim().split(" ", ":").first()
        val lead = first.takeIf { (category || name.trim().startsWith("$first:")) && name.length > first.length }
        return (listOfNotNull(lead) + PAREN.findAll(name).map { it.groupValues[1].trim() }).filter(GuideTopics::looksAcronym)
    }

    /** Controlla sulla wiki, tutti insieme, i nomi che potrebbero essere giochi. */
    private fun learn(names: List<Pair<String, Boolean>>) {
        val count = LinkedHashMap<String, Int>()
        for ((n, cat) in names) for (q in qualifiers(n, cat).map { it.first } + acronyms(n, cat)) if (!mine(q)) count.merge(q, 1, Int::plus)
        val ask = count.entries.filter { !known.containsKey(fold(it.key)) }.sortedByDescending { it.value }.map { it.key }.distinctBy { fold(it) }.take(200)
        ask.chunked(50).parallel(4) { l ->
            val real = HashMap<String, String>()
            val c = w.categoriesOf(l, true, real)
            l.forEach { n -> known[fold(n)] = real[n]?.let { judge(n, it, c[n].orEmpty()) } ?: GameIdentity.About.NONE }
            l.size
        }
    }

    /** Di chi parla un nome; [acr] = sigle che in questo gruppo di pagine compaiono in più categorie. */
    private fun about(name: String, category: Boolean, acr: Set<String>): GameIdentity.About {
        if (own) { if (scope.sequel(name)) return GameIdentity.About.OTHER } else if (id.isThis(name)) return GameIdentity.About.THIS
        // dal pezzo più lungo al più corto: "Elden Ring Nightreign" prima di "Elden Ring"
        for ((q, sure) in qualifiers(name, category)) {
            if (mine(q)) return GameIdentity.About.THIS
            known[fold(q)]?.takeIf { it != GameIdentity.About.NONE }?.let { return it }
            if (sure && fold(q) in roots) return GameIdentity.About.OTHER
        }
        for (a in acronyms(name, category)) {
            known[fold(a)]?.takeIf { it != GameIdentity.About.NONE }?.let { return it }
            if (!own && a in acr) return GameIdentity.About.OTHER
        }
        // "Super Mario Bros. 3 music", "Kingdom Hearts II bosses": il numero di un altro capitolo
        if (!own) {
            val t = GameIdentity.tokens(name)
            if (t.any { it in franchise } && t.any { n -> n.toIntOrNull() in 1..30 && n !in nums }) return GameIdentity.About.OTHER
        }
        return GameIdentity.About.NONE
    }

    /** Divide delle voci qualsiasi: [category] dice quali sono categorie, che si giudicano solo dal nome. */
    fun <T> split(items: List<T>, category: (T) -> Boolean = { false }, name: (T) -> String): Split<T> {
        if (items.isEmpty()) return Split()
        val pages = items.filter { !category(it) }.map(name).distinct()
        val cats = pages.chunked(50).parallel(4) { runCatching { w.categoriesOf(it, true) }.getOrNull() }.filterNotNull().fold(emptyMap<String, List<String>>()) { a, b -> a + b }
        return split(items, cats, category, name)
    }

    internal fun <T> split(items: List<T>, cats: Map<String, List<String>>, category: (T) -> Boolean, name: (T) -> String): Split<T> {
        val allCats = cats.values.flatten().distinct()
        val catNames = (allCats + items.filter(category).map(name)).distinct()
        runCatching { learn(items.map { name(it) to category(it) } + allCats.map { it to true }) }
        val acr = catNames.flatMap { c -> acronyms(c, true).distinct() }.groupingBy { it }.eachCount()
            .filter { (a, n) -> n >= 2 || a.length >= 3 && a.any(Char::isDigit) || a.take(2) == initials }.keys.filter { !GuideTopics.acronymMatches(it, titles) }.toSet()
        val verdict = catNames.associateWith { about(it, true, acr) }
        val by = items.groupBy { x ->
            val n = name(x)
            if (category(x)) return@groupBy verdict.getValue(n)
            val t = about(n, false, acr)
            if (t != GameIdentity.About.NONE) return@groupBy t
            val c = cats[n].orEmpty()
            val v = c.map { verdict[it] }
            when {
                GameIdentity.About.THIS in v -> GameIdentity.About.THIS
                // sulla wiki del gioco una pagina con anche categorie comuni ("Enemies") è un nemico riusato nel seguito, non del seguito
                own && c.indices.any { v[it] == GameIdentity.About.NONE && !SERVICE.containsMatchIn(c[it]) } -> GameIdentity.About.NONE
                // la pagina di un altro gioco, o una pagina che la wiki assegna solo ad altri giochi
                GameIdentity.About.OTHER in v || c.any { GAME_PAGE.containsMatchIn(it) } -> GameIdentity.About.OTHER
                else -> GameIdentity.About.NONE
            }
        }
        fun g(a: GameIdentity.About) = by[a].orEmpty()
        // sulla sua wiki è tutto del gioco, tranne quello che nomina un altro titolo
        if (own) {
            val out = g(GameIdentity.About.OTHER); val skip = out.map(name).toSet()
            return Split(items.filter { name(it) !in skip }, emptyList(), out)
        }
        return Split(g(GameIdentity.About.THIS), g(GameIdentity.About.NONE), g(GameIdentity.About.OTHER))
    }

    /** Nomi da giudicare così come sono: categorie, immagini. */
    fun names(l: List<String>): Split<String> = split(l, emptyMap(), { true }) { it }

    /** La categoria nomina proprio questo gioco: dentro è tutto suo. */
    fun isMine(category: String) = !own && id.isThis(category)

    /** Nome del gioco da aggiungere alla ricerca: le wiki di serie altrimenti rispondono con i capitoli più scritti. */
    private val label = titles.firstOrNull()?.let { t -> GameIdentity.shortForms(t).firstOrNull()?.takeIf { it.contains(' ') && it.length > 6 } ?: t.replace(":", "") }.orEmpty()

    fun search(q: String, limit: Int = 40): Split<MediaWiki.SearchHit> {
        val text = q.trim()
        val found = (if (own || label.isEmpty()) listOf(text) else listOf(text, "$text $label")).parallel(2) { runCatching { w.search(it, limit) } }.filterNotNull()
        if (found.all { it.isFailure }) throw found.firstOrNull()?.exceptionOrNull() ?: NetError(-1, "nessuna risposta")
        val lists = found.mapNotNull { it.getOrNull() }
        // le due ricerche si alternano, prima i titoli che contengono quello che si è scritto
        val mixed = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }.distinctBy { it.title }
            // "Bosses/vi", "Bosses/cs": traduzioni della stessa pagina
            .filter { !LANG.containsMatchIn(it.title) }
        val fq = fold(text)
        return split(mixed.sortedBy { h -> fold(h.title).let { if (it == fq || it.startsWith("$fq ")) 0 else if (fq in it) 1 else 2 } }) { it.title }
    }

    companion object {
        private val PAREN = Regex("\\(([^()]+)\\)")
        private val IN = Regex("(?:^| )(?:in|from|of) ([A-Z0-9].+)$")
        private val LANG = Regex("/[a-z]{2}(-[a-z]{2,4})?$")
        private val SERVICE = Regex("(?i)\\b(articles?|pages?|stubs?|verif\\w*|images?|files?|needed|needs?|spoilers?|content|history)\\b")
        private val GENERATION = Regex("(?i)generations?( .{1,5})?")
        private val GAME_PAGE = Regex("(?i)(^|\\s)(games|spin-?offs)$")
    }
}
