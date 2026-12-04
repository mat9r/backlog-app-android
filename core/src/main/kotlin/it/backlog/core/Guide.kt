package it.backlog.core

import kotlinx.serialization.Serializable

/** Dati personali della guida di un gioco: fonti scelte, checklist, segnaposti trovati sulle mappe, pagine salvate. */
@Serializable
data class GuideData(
    val wikiApi: String? = null,
    /** tutte le wiki trovate per il gioco (Fandom, wiki.gg…): wikiApi è quella in uso nella scheda Wiki */
    val wikiTrovate: List<String> = emptyList(),
    val wikiTitle: String? = null,
    val wikipediaIt: String? = null,
    val wikipediaEn: String? = null,
    val wikidata: String? = null,
    val sitoUfficiale: String? = null,
    /** true quando le fonti sono già state cercate automaticamente (per non rifarlo a ogni apertura) */
    val fontiCercate: Boolean = false,
    val checklist: List<CheckItem> = emptyList(),
    /** titolo della mappa -> id dei segnaposti segnati come trovati */
    val trovati: Map<String, List<String>> = emptyMap(),
    val salvate: List<String> = emptyList(),
    val recenti: List<String> = emptyList(),
    /** mappe create dall'utente su un'immagine (screenshot, foto o immagine della wiki) */
    val mappe: List<PersonalMap> = emptyList(),
    /** indirizzo della mappa del gioco su Map Genie (si apre nell'app, senza copiarne i dati) */
    val mapGenie: String? = null,
    /** link salvati a singole mappe di Map Genie (es. una regione), da aprire con un tocco */
    val mapGenieMappe: List<SavedLink> = emptyList(),
    /** pagine del gioco trovate sui siti di mappe (Map Genie, Wand, IGN Maps) */
    val mappeWeb: List<SavedLink> = emptyList(),
    /** titolo inglese (da Wikidata): i siti di mappe usano quello */
    val titoloEn: String? = null,
    /** wiki che si aprono nel browser interno (Fextralife, Game8, IGN, wiki con blocchi…) */
    val wikiWeb: List<SavedLink> = emptyList(),
)

@Serializable
data class SavedLink(val nome: String, val url: String)

/**
 * Mappa personale: un'immagine con i segnaposti messi dall'utente.
 * Le posizioni sono frazioni dell'immagine (0..1), così non dipendono dalla risoluzione.
 */
@Serializable
data class PersonalMap(
    val id: String,
    val nome: String,
    /** immagine salvata nell'app ("file://…") */
    val immagine: String,
    /** da dove viene l'immagine: indirizzo della wiki (per riscaricarla dopo un ripristino) oppure "galleria" */
    val fonte: String = "galleria",
    val categorie: List<InteractiveMap.Category> = DEFAULT_CATEGORIES,
    val segnaposti: List<InteractiveMap.Marker> = emptyList(),
) {
    val foundKey get() = "personale:$id"

    fun toInteractive() = InteractiveMap(nome, "", immagine, listOf(0.0, 0.0, 1.0, 1.0), categorie, segnaposti)

    companion object {
        val DEFAULT_CATEGORIES = listOf(
            InteractiveMap.Category("boss", "Boss", "#d23f3f"),
            InteractiveMap.Category("coll", "Collezionabili", "#e3a008"),
            InteractiveMap.Category("ogg", "Oggetti", "#3a4cd6"),
            InteractiveMap.Category("png", "Personaggi e negozi", "#17804c"),
            InteractiveMap.Category("save", "Salvataggi e viaggio rapido", "#8e44ad"),
            InteractiveMap.Category("nota", "Note", "#5f6880"),
        )
        val COLORS = listOf("#d23f3f", "#e3a008", "#3a4cd6", "#17804c", "#8e44ad", "#5f6880", "#e67e22", "#16a6b6", "#d63384", "#000000")
    }
}

@Serializable
data class CheckItem(val id: String, val testo: String, val fatto: Boolean = false)
