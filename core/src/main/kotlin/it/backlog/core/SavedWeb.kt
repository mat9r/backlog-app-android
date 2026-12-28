package it.backlog.core

import kotlinx.serialization.Serializable

/**
 * Pagina web salvata dal browser interno. Le mappe interattive senza connessione non funzionano (gli script non girano e il
 * disegno della mappa va perso): per questo con la pagina si salvano anche le immagini di quello che si vedeva.
 */
@Serializable
data class SavedWeb(
    val title: String,
    val url: String,
    /** copia della pagina (.mht); vuoto se si è potuta salvare solo l'immagine */
    val file: String,
    val saved: Long,
    /** collegamento da cui si è partiti: può portare a una pagina con un altro indirizzo */
    val from: String? = null,
    /** gioco dalla cui guida è stata aperta */
    val game: String? = null,
    /** immagini di quello che si vedeva, dalla più recente */
    val images: List<String> = emptyList(),
    /** la pagina contiene una mappa interattiva: senza connessione conta l'immagine */
    val map: Boolean = false,
) {
    /** che cosa aprire toccando la voce */
    val main: String get() = if ((map || file.isEmpty()) && images.isNotEmpty()) images.first() else file

    companion object {
        const val MAX_IMAGES = 12
        private fun norm(u: String) = u.substringBefore('#').substringBefore('?').removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

        /** È una pagina di quel collegamento? Vale anche per le pagine più interne: "…/elden-ring/maps/limgrave" di "…/elden-ring". */
        fun under(url: String, link: String): Boolean {
            val u = norm(url); val l = norm(link)
            return u == l || '/' in l && u.startsWith("$l/")
        }

        /** Le pagine salvate di un gioco: aperte dalla sua guida, oppure da uno dei suoi collegamenti. */
        fun ofGame(all: List<SavedWeb>, gameId: String, links: List<String>): List<SavedWeb> =
            all.filter { p -> p.game == gameId || p.game == null && links.any { l -> p.from == l || under(p.url, l) } }

        /** È una mappa (e non una pagina da leggere)? [mapLinks]: le pagine di mappe del gioco sui siti specializzati. */
        fun isMap(p: SavedWeb, mapLinks: List<String>): Boolean = p.map || mapLinks.any { l -> p.from == l || under(p.url, l) }

        /** La copia da proporre quando [url] non si carica. */
        fun forUrl(all: List<SavedWeb>, vararg url: String): SavedWeb? =
            url.firstNotNullOfOrNull { u -> all.firstOrNull { it.url == u || it.from == u } } ?: url.firstNotNullOfOrNull { u -> all.firstOrNull { under(it.url, u) } }

        /** Aggiunge o aggiorna una pagina: le immagini già salvate (altre zone della mappa) restano. */
        fun add(all: List<SavedWeb>, p: SavedWeb): List<SavedWeb> {
            val old = all.firstOrNull { it.url == p.url }
            return listOf(p.copy(
                file = p.file.ifEmpty { old?.file.orEmpty() }, images = (p.images + old?.images.orEmpty()).distinct().take(MAX_IMAGES),
                game = p.game ?: old?.game, from = p.from ?: old?.from, map = p.map || old?.map == true,
            )) + all.filter { it.url != p.url }
        }
    }
}
