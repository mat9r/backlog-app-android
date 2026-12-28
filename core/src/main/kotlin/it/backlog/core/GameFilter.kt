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
    private val site = fold(siteName)
    private val folded = this.titles.map(::fold).toSet()

    /** Come la wiki chiama il gioco ("Pokémon Scarlet" -> "Pokémon Scarlet and Violet") e, per le raccolte, i giochi che contengono. */
    private class Alias(titles: List<String>, val parts: List<String>, site: String, api: String) {
        /** Nomi più lunghi di un altro della lista: "Mass Effect 2" sì, "Mass Effect" no, perché lo contiene anche "Mass Effect: Andromeda". */
        val precise = titles + parts.filter { p -> p.any(Char::isDigit) || Regex("[:–—]| (I{2,3}|I?V|VI{0,3}|I?X)$").containsMatchIn(p) }
        val names = (titles + parts).map(::fold).toSet()
        val ids = precise.map { GameIdentity(listOf(it), site, api) }
        val nums = (titles + parts).flatMap { GameIdentity.tokens(it) }.filter { it.all(Char::isDigit) }
    }
    @Volatile private var alias = Alias(emptyList(), emptyList(), siteName, w.api)
    @Volatile private var ready = own || this.titles.isEmpty()
    private val name = siteName

    @Synchronized private fun prepare() {
        if (ready) return
        runCatching {
            val real = HashMap<String, String>()
            w.categoriesOf(titles.take(4), true, real)
            // il titolo vero deve contenere quello chiesto: se il gioco non ha una pagina il rinvio porta alla serie
            val also = titles.mapNotNull { t -> real[t]?.takeIf { fold(it) !in folded && GameIdentity.tokens(it).containsAll(GameIdentity.tokens(t)) } }.distinct()
            val page = titles.firstNotNullOfOrNull { real[it] }
            val parts = page?.let(::partsOf).orEmpty()
            // con "Mass Effect 2" c'è anche il primo, che si chiama come la serie
            val first = parts.mapNotNull { GameIdentity.seriesName(it) }.filter { b -> bundle && titles.any { fold(it).startsWith(fold(b) + " ") } }
            alias = Alias(also, (parts + first).distinctBy(::fold), name, w.api)
            ready = true
        }
    }

    /** Il titolo stesso dice che è una raccolta. */
    private val bundle = this.titles.any { BUNDLE.containsMatchIn(it) }

    /** "… is a compilation of Mass Effect, Mass Effect 2 and Mass Effect 3": le pagine di quei giochi sono anche di questo. */
    private fun partsOf(page: String): List<String> {
        val paras = w.page(page).blocks.filterIsInstance<Block.Para>().take(12)
        val i = paras.indexOfFirst { COMPILATION.containsMatchIn(it.rich.text) }.takeIf { it >= 0 } ?: if (bundle) 0 else return emptyList()
        val links = paras.drop(i).take(if (bundle) 5 else 2).flatMap { p -> p.rich.spans.filter { it.kind == Rich.Kind.WIKI_LINK }.mapNotNull { it.target } }
            .map { it.substringBefore('#').replace('_', ' ').trim() }.filter { it.isNotEmpty() && fold(it) !in folded }.distinct().take(50)
        if (links.isEmpty()) return emptyList()
        val real = HashMap<String, String>()
        val cats = w.categoriesOf(links, true, real)
        val words = titles.flatMap { GameIdentity.tokens(it) }.filter { t -> t.length >= 3 }
        return links.filter { l -> cats[l].orEmpty().any { GAME_PAGE.containsMatchIn(it) } }.map { real[it] ?: it }.filter { l -> GameIdentity.tokens(l).any { it in words } }.distinct()
    }

    private fun isThis(n: String) = id.isThis(n) || alias.ids.any { it.isThis(n) } && !MEDIA.containsMatchIn(n)
    private val smash = "smash" in folded.joinToString() || "mario" in fold(siteName) || "smash" in fold(siteName)

    /** Nomi già controllati sulla wiki. */
    private val known = ConcurrentHashMap<String, GameIdentity.About>()

    private fun mine(name: String): Boolean = fold(name).let { it in folded || it in alias.names } || !own && isThis(name)

    /** La pagina [title] della wiki, chiesta come [asked]: è un altro gioco, questo (o una sua espansione) o altro? */
    internal fun judge(asked: String, title: String, cats: List<String>): GameIdentity.About {
        val t = fold(title)
        // "GTA San Andreas" porta a "Grand Theft Auto: San Andreas": la sigla nel titolo non c'è
        val words = GameIdentity.tokens(asked.split(" ").filter { it.length < 2 || !GuideTopics.looksAcronym(it) || ROMAN.matches(it) }.joinToString(" "))
        // "Game" può portare alla pagina del gioco: conta solo se il nome è davvero quello
        if (!GuideTopics.looksAcronym(asked) && (words.isEmpty() || !GameIdentity.tokens(title).containsAll(words)) || GENERATION.matches(asked)) return GameIdentity.About.NONE
        if (t in folded || t in alias.names) return GameIdentity.About.THIS
        if (!smash && t.startsWith("super smash bros")) return GameIdentity.About.NONE
        val game = cats.any { GAME_PAGE.containsMatchIn(it) }
        val longer = (titles + alias.precise).any { t.startsWith(fold(it) + " ") && sameNumbers(it, title) }
        // "Xenoblade Chronicles 2: Torna", "Monster Hunter Rise: Sunbreak" sono espansioni; "Elden Ring Nightreign" un altro gioco
        if (longer && (cats.any { fold(it) in folded || fold(it) in alias.names } || !own && game)) return GameIdentity.About.THIS
        // "World of Final Fantasy", nella categoria "World of Final Fantasy": ha il nome della serie e una categoria tutta sua
        val named = !own && franchise.size >= 2 && GameIdentity.tokens(title).let { it.size > franchise.size && it.containsAll(franchise) } && !SAGA.containsMatchIn(title)
        return if (game || (longer || named) && cats.any { fold(it) == t }) GameIdentity.About.OTHER else GameIdentity.About.NONE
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
        // "Ys IX: Monstrum Nox/Areas", "Ghost of Yōtei: Most Wanted": il gioco è davanti
        if (!category && '/' in bare) out += bare.substringBefore('/').trim()
        for (s in out.toList() + bare) s.substringBefore(": ", "").trim().takeIf { f -> f.length >= 4 && titles.none { fold(it).startsWith(fold(f)) } }?.let { out += it }
        return out.filter { it.length in 2..70 && it.first().let { c -> c.isUpperCase() || c.isDigit() } && '|' !in it && '#' !in it }.map { it to (it in sure) }
    }

    private fun acronyms(name: String, category: Boolean): List<String> {
        val first = name.trim().split(" ", ":").first()
        val lead = first.takeIf { (category || name.trim().startsWith("$first:")) && name.length > first.length }
        return (listOfNotNull(lead) + PAREN.findAll(name).map { it.groupValues[1].trim() }).filter(GuideTopics::looksAcronym)
    }

    /** La sigla è di questo gioco? Il numero può essere romano: "KHIII" = "KH3". */
    private fun ours(a: String): Boolean = GuideTopics.acronymMatches(a, titles) ||
        Regex("^([A-Z]{2,}?)(I{2,3}|IV|VI{0,3}|IX|XI{0,3}|XIV|XVI?)$").find(a)?.destructured?.let { (h, n) ->
            GuideTopics.acronymMatches(h + GameIdentity.tokens(n).firstOrNull().orEmpty(), titles)
        } == true

    /** Controlla sulla wiki, tutti insieme, i nomi che potrebbero essere giochi. */
    private fun learn(names: List<Pair<String, Boolean>>) {
        val count = LinkedHashMap<String, Int>()
        for ((n, cat) in names) {
            for (q in qualifiers(n, cat)) if (!mine(q.first)) count.merge(q.first, 1, Int::plus)
            // le sigle si controllano sempre: "MHW" potrebbe essere Wilds, ma per la wiki è World
            for (a in acronyms(n, cat)) count.merge(a, 1, Int::plus)
        }
        val ask = count.entries.filter { !known.containsKey(fold(it.key)) }.sortedByDescending { it.value }.map { it.key }.distinctBy { fold(it) }.take(200)
        lookUp(ask)
        // "Shadow the Hedgehog bosses": la pagina con quel nome è un personaggio, il gioco è "Shadow the Hedgehog (game)"
        if (!own) {
            val games = ConcurrentHashMap.newKeySet<String>()
            val again = ask.filter { known[fold(it)] == GameIdentity.About.NONE && fold(it) in pages && '(' !in it && !GuideTopics.looksAcronym(it) }.take(75)
            again.flatMap { n -> listOf("$n (game)" to n, "$n (video game)" to n) }.chunked(50).parallel(3) { l ->
                val c = w.categoriesOf(l.map { it.first }, true)
                l.forEach { (asked, n) -> if (c[asked].orEmpty().any { GAME_PAGE.containsMatchIn(it) }) games += n }
                l.size
            }
            games.forEach { n -> if (fold(n) !in roots && !mine(n)) known[fold(n)] = GameIdentity.About.OTHER }
        }
    }

    /** Nomi che sulla wiki sono una pagina. */
    private val pages: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun lookUp(ask: List<String>) {
        ask.chunked(50).parallel(4) { l ->
            val real = HashMap<String, String>()
            val c = runCatching { w.categoriesOf(l, true, real) }.getOrElse { Thread.sleep(1200); real.clear(); w.categoriesOf(l, true, real) }
            real.keys.forEach { pages += fold(it) }
            l.forEach { n -> known[fold(n)] = real[n]?.let { t ->
                judge(n, t, c[n].orEmpty()).let { if (it == GameIdentity.About.OTHER && !own && isThis(t)) GameIdentity.About.THIS else it }
            } ?: GameIdentity.About.NONE }
            l.size
        }
    }

    /** Di chi parla un nome; [acr] = sigle che in questo gruppo di pagine compaiono in più categorie. */
    private fun about(name: String, category: Boolean, acr: Set<String>): GameIdentity.About {
        if (site.isNotEmpty() && fold(name) == site || fold(name) in alias.names) return GameIdentity.About.THIS
        if (own) { if (scope.sequel(name)) return GameIdentity.About.OTHER } else {
            if (acronyms(name, category).any { known[fold(it)] == GameIdentity.About.OTHER }) return GameIdentity.About.OTHER
            if (alias.ids.isNotEmpty() && MEDIA.containsMatchIn(name)) return GameIdentity.About.NONE
            if (isThis(name) || acronyms(name, category).any(::ours)) return GameIdentity.About.THIS
        }
        // dal pezzo più lungo al più corto: "Elden Ring Nightreign" prima di "Elden Ring"
        for ((q, sure) in qualifiers(name, category)) {
            if (mine(q)) return GameIdentity.About.THIS
            known[fold(q)]?.takeIf { it != GameIdentity.About.NONE }?.let { return it }
            if (sure && fold(q) in roots && fold(q) !in alias.names) return GameIdentity.About.OTHER
        }
        for (a in acronyms(name, category)) {
            known[fold(a)]?.takeIf { it != GameIdentity.About.NONE }?.let { return it }
            if (!own && a in acr) return GameIdentity.About.OTHER
        }
        // "Super Mario Bros. 3 music", "Kingdom Hearts II bosses": il numero di un altro capitolo
        if (!own) {
            val t = GameIdentity.tokens(name)
            if (t.any { it in franchise } && t.any { n -> n.toIntOrNull() in 1..30 && n !in nums && n !in alias.nums }) return GameIdentity.About.OTHER
        }
        return GameIdentity.About.NONE
    }

    /** Divide delle voci qualsiasi: [category] dice quali sono categorie, che si giudicano solo dal nome. */
    fun <T> split(items: List<T>, category: (T) -> Boolean = { false }, name: (T) -> String): Split<T> {
        if (items.isEmpty()) return Split()
        prepare()
        val pages = items.filter { !category(it) }.map(name).distinct()
        val cats = pages.chunked(50).parallel(4) { runCatching { w.categoriesOf(it, true) }.getOrNull() }.filterNotNull().fold(emptyMap<String, List<String>>()) { a, b -> a + b }
        return split(items, cats, category, name)
    }

    internal fun <T> split(items: List<T>, cats: Map<String, List<String>>, category: (T) -> Boolean, name: (T) -> String): Split<T> {
        val allCats = cats.values.flatten().distinct()
        val catNames = (allCats + items.filter(category).map(name)).distinct()
        runCatching { learn(items.map { name(it) to category(it) } + allCats.map { it to true }) }
        val inTitles = items.filter { !category(it) }.flatMap { acronyms(name(it), false) }.filter { it.length >= 3 && it.take(2) == initials }
        val acr = (catNames.flatMap { c -> acronyms(c, true).distinct() } + inTitles).groupingBy { it }.eachCount()
            .filter { (a, n) -> n >= 2 || a.length >= 3 && a.any(Char::isDigit) || a.take(2) == initials }.keys.filter { !ours(it) }.toSet()
        val twins = if (own) emptySet() else twins(catNames + items.map(name)).let { t -> if (t.isEmpty()) t else t - runCatching { expansions(t) }.getOrDefault(emptySet()) }
        // le espansioni appena riconosciute valgono già qui
        val verdict = catNames.associateWith { about(it, true, acr) }
        fun twin(n: String) = if (forms(n).any { fold(it.second) in twins }) GameIdentity.About.OTHER else GameIdentity.About.NONE
        val by = items.groupBy { x ->
            val n = name(x)
            if (category(x)) return@groupBy verdict.getValue(n).let { if (it == GameIdentity.About.NONE) twin(n) else it }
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
                c.any { twin(it) == GameIdentity.About.OTHER } -> GameIdentity.About.OTHER
                else -> twin(n)
            }
        }
        fun g(a: GameIdentity.About) = by[a].orEmpty()
        // sulla sua wiki è tutto del gioco, tranne quello che nomina un altro titolo
        if (own) {
            val out = g(GameIdentity.About.OTHER); val skip = out.map(name).toSet()
            return Split(items.filter { name(it) !in skip }, emptyList(), out)
        }
        // una raccolta di cui non si sa cosa contiene: meglio mostrare tutto che nascondere i suoi giochi
        if (bundle && alias.parts.isEmpty()) g(GameIdentity.About.THIS).let { m -> return Split(m, items - m.toSet(), emptyList()) }
        return Split(g(GameIdentity.About.THIS), g(GameIdentity.About.NONE), g(GameIdentity.About.OTHER))
    }

    /** "Weapons (Skyrim)", "Skyrim: Weapons" -> (weapons, Skyrim). */
    private fun forms(n: String): List<Pair<String, String>> = listOfNotNull(
        Regex("^(.+) \\(([A-Z0-9][^()]+)\\)$").find(n)?.destructured?.let { (a, b) -> "p" + fold(a) to b },
        Regex("^([A-Z0-9][^:]+): ?(\\S.*)$").find(n)?.destructured?.let { (a, b) -> "c" + fold(b) to a },
    )

    /** Se c'è "Weapons (Skyrim)" anche l'"Oblivion" di "Weapons (Oblivion)" è un gioco, pure se la sua pagina non lo dice. */
    private fun twins(names: List<String>): Set<String> {
        val f = names.distinct().flatMap(::forms); val plain = names.map(::fold).toSet()
        val rest = f.filter { mine(it.second) }.map { it.first }.toSet()
        return f.filter { it.first in rest && !mine(it.second) }.map { fold(it.second) }.filter { y -> known[y] != GameIdentity.About.THIS && listOf(y, y + "s", y + "es").none { it in plain } }.toSet()
    }

    /** "Weapons (Dragonborn)" accanto a "Weapons (Skyrim)": se la wiki ha "The Elder Scrolls V: Dragonborn" è un'espansione, non un altro gioco. */
    private fun expansions(names: Set<String>): Set<String> {
        val ask = names.filter { asked.add(it) }.take(24)
        val forms = ask.flatMap { y ->
            val n = y.split(" ").joinToString(" ") { w -> w.replaceFirstChar(Char::uppercase) }
            titles.take(2).flatMap { t -> listOf("$t: $n", "$t – $n", "$t - $n", t.substringBefore(": ") + ": $n") }.distinct().map { it to y }
        }.filter { (f, _) -> fold(f) !in folded }
        forms.chunked(50).parallel(3) { l ->
            val real = HashMap<String, String>()
            w.categoriesOf(l.map { it.first }, true, real)
            // solo se il nome davanti ha un numero o è il titolo intero: "The Legend of Zelda: X" può essere un altro gioco
            l.forEach { (f, y) -> if (real.containsKey(f) && titles.any { t -> fold(f).startsWith(fold(t) + " ") || t.substringBefore(": ").let { h -> h != t && GameIdentity.seriesName(h) != null && sameNumbers(h, f) } }) known[y] = GameIdentity.About.THIS }
            l.size
        }
        return names.filter { known[it] == GameIdentity.About.THIS }.toSet()
    }
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Nomi da giudicare così come sono: categorie, immagini. */
    fun names(l: List<String>): Split<String> { prepare(); return split(l, emptyMap(), { true }) { it } }

    /** La categoria nomina proprio questo gioco: dentro è tutto suo. */
    fun isMine(category: String) = !own && isThis(category)

    /** Nome del gioco da aggiungere alla ricerca: le wiki di serie altrimenti rispondono con i capitoli più scritti. */
    private val label = titles.firstOrNull()?.let { t -> GameIdentity.shortForms(t).firstOrNull()?.takeIf { it.contains(' ') && it.length > 6 } ?: t.replace(":", "") }.orEmpty()

    fun search(q: String, limit: Int = 40): Split<MediaWiki.SearchHit> {
        val text = q.trim()
        val prep = if (ready) null else java.util.concurrent.CompletableFuture.runAsync { prepare() }
        val found = (if (own || label.isEmpty()) listOf(text) else listOf(text, "$text $label")).parallel(2) { runCatching { w.search(it, limit) } }.filterNotNull()
        if (found.all { it.isFailure }) throw found.firstOrNull()?.exceptionOrNull() ?: NetError(-1, "nessuna risposta")
        prep?.let { runCatching { it.get(12, java.util.concurrent.TimeUnit.SECONDS) } }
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
        /** "Scarlet & Violet cards" sono le carte da collezione, non il videogioco. */
        private val MEDIA = Regex("(?i)\\b(TCG|cards|manga|anime|volume)\\b")
        private val ROMAN = Regex("[IVX]+")
        private val COMPILATION = Regex("(?i)\\b(is|was|are) (an? |the )?([^.]{0,90}\\b)?(compilations?|collections? (of|that|which|containing|featuring|for)|(video )?game collection|bundle of|(trilogy|anthology) (of|that|containing)|remasters? of|remastered (version|collection|edition|compilation)s? of)\\b")
        private val SAGA = Regex("(?i)\\b(series|franchise|universe|wiki)\\b")
        private val BUNDLE = Regex("(?i)\\b(compilation|collection|trilogy|anthology|legendary edition|all-stars|raccolta|collezione|trilogia|antologia)\\b")
        private val LANG = Regex("/[a-z]{2}(-[a-z]{2,4})?$")
        private val SERVICE = Regex("(?i)\\b(articles?|pages?|stubs?|verif\\w*|images?|files?|needed|needs?|spoilers?|content|history)\\b")
        private val GENERATION = Regex("(?i)generations?( .{1,5})?")
        private val GAME_PAGE = Regex("(?i)(^|\\s)(games|spin-?offs)$")
    }
}
