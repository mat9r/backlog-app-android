package it.backlog.core

/**
 * Mappe interattive di una wiki che si possono davvero usare per un gioco: si scartano quelle vuote o senza immagine e,
 * sulle wiki di serie, si separano quelle degli altri giochi guardando di cosa parlano i segnaposti.
 */
object MapFinder {
    data class Info(val title: String, val markers: Int, /** false = potrebbe essere di un altro gioco della serie */ val ofGame: Boolean, /** anteprima, piccola */ val thumb: String? = null)

    fun find(w: MediaWiki, titles: List<String>, own: Boolean): List<Info> {
        val id = GameIdentity(titles, runCatching { w.site().name }.getOrDefault(""), w.api)
        val all = w.maps()
        val others = if (own) OtherGames.on(w, all.map { it.substringAfter(':') }, titles) else null
        val verdict = all.associateWith { t ->
            when { others == null -> id.about(t.substringAfter(':')).first; others.owns(t.substringAfter(':')) -> GameIdentity.About.OTHER; else -> GameIdentity.About.THIS }
        }
        // prima quelle che nominano il gioco; quelle di un altro gioco non si scaricano nemmeno
        val names = verdict.filter { it.value != GameIdentity.About.OTHER }.keys.sortedBy { verdict[it] != GameIdentity.About.THIS }.take(75)
        if (names.isEmpty()) return emptyList()
        val texts = names.chunked(25).parallel(3) { w.contents(it) }.filterNotNull().fold(emptyMap<String, String>()) { a, b -> a + b }
        val parsed = names.parallel(4) { t ->
            val raw = texts[t] ?: return@parallel null
            // le DataMaps possono avere pezzi in altre pagine: si caricano per intero
            t to (if (InteractiveMap.isDataMap(raw)) w.map(t) else InteractiveMap.parse(t, raw))
        }.filterNotNull().filter { (_, m) -> m.markers.size >= 2 && m.imageName.isNotEmpty() }
        val urls = runCatching { w.fileUrls(parsed.filter { it.second.imageUrl.isEmpty() }.map { it.second.imageName }.distinct(), 2560) }.getOrDefault(emptyMap())
        val usable = parsed.filter { (_, m) -> m.imageUrl.isNotEmpty() || m.imageName in urls }
            // meglio nessuna mappa che una con i segnaposti nel posto sbagliato
            .filter { (_, m) -> !(if (m.backgrounds.size > 1) m.withBackground(0, m.markers) else m).misplaced }
        // anteprime per l'elenco: immagini piccole, non quelle della mappa intera
        val thumbs = runCatching { w.fileUrls(usable.map { it.second.imageName }.filter { it.isNotEmpty() }.distinct(), 480) }.getOrDefault(emptyMap())
        val unsure = usable.filter { verdict[it.first] != GameIdentity.About.THIS }
        val asked = unsure.associate { (t, m) -> t to samples(t, m) }
        val cats = if (asked.isEmpty()) emptyMap() else runCatching { w.categoriesOf(asked.values.flatten()) }.getOrDefault(emptyMap())
        return usable.map { (t, m) ->
            val sure = verdict[t] == GameIdentity.About.THIS || aboutGame(asked[t].orEmpty(), cats, id)
            Info(t, m.markers.size, sure, thumbs[m.imageName])
        }.sortedBy { !it.ofGame }
    }

    /** Pagine nominate dalla mappa: il luogo che dà il titolo e un campione dei segnaposti. */
    private fun samples(title: String, m: InteractiveMap): List<String> {
        val pages = m.markers.map { it.link.ifEmpty { it.title }.substringBefore('#').replace('_', ' ').trim() }
            .filter { it.isNotEmpty() && !it.startsWith("http") && it != "Segnaposto" }.distinct()
        val step = maxOf(1, pages.size / 12)
        return (listOf(title.substringAfter(':')) + pages.filterIndexed { i, _ -> i % step == 0 }.take(12)).distinct()
    }

    internal fun aboutGame(pages: List<String>, cats: Map<String, List<String>>, id: GameIdentity): Boolean {
        val known = pages.mapNotNull { cats[it] }.filter { c -> c.any { id.about(it).first != GameIdentity.About.NONE } }
        if (known.isEmpty()) return false
        return known.count { c -> c.any(id::isThis) } * 2 >= known.size
    }
}
