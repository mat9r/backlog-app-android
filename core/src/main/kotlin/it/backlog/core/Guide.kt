package it.backlog.core

import kotlinx.serialization.Serializable

/** Dati personali della guida di un gioco: fonti scelte, checklist, segnaposti trovati sulle mappe, pagine salvate. */
@Serializable
data class GuideData(
    val wikiApi: String? = null,
    /** tutte le wiki trovate per il gioco (Fandom, wiki.gg…): wikiApi è quella in uso nella scheda Wiki */
    val wikiTrovate: List<String> = emptyList(),
    /** wiki verificate dalla ricerca automatica: parlano davvero del gioco */
    val wikiVerificate: List<WikiInfo> = emptyList(),
    /** true se la wiki in uso l'ha scelta l'utente: la ricerca automatica non la cambia */
    val wikiScelta: Boolean = false,
    val wikiTitle: String? = null,
    val wikipediaIt: String? = null,
    val wikipediaEn: String? = null,
    val wikidata: String? = null,
    val sitoUfficiale: String? = null,
    /** true quando le fonti sono già state cercate automaticamente (per non rifarlo a ogni apertura) */
    val fontiCercate: Boolean = false,
    /** versione della ricerca delle fonti: quando la ricerca migliora, le guide si aggiornano da sole */
    val fontiVersione: Int = 0,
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
    /** versione dell'elenco dei siti di mappe con cui è stata fatta l'ultima ricerca (MapSites.VERSION) */
    val mappeVersione: Int = 0,
    /** titolo inglese (da Wikidata): i siti di mappe usano quello */
    val titoloEn: String? = null,
    /** wiki che si aprono nel browser interno (Fextralife, Game8, IGN, wiki con blocchi…) */
    val wikiWeb: List<SavedLink> = emptyList(),
    /** sessioni di gioco cronometrate */
    val sessioni: List<Sessione> = emptyList(),
    /** diario di gioco: note veloci, anche con foto */
    val diario: List<VoceDiario> = emptyList(),
)

/** Una wiki verificata. [propria]: dedicata a questo gioco, altrimenti copre tutta una serie. [pagina]: la pagina del gioco. */
@Serializable
data class WikiInfo(val api: String, val nome: String, val propria: Boolean, val pagina: String? = null)

/** Una sessione di gioco: inizio e fine (millisecondi), minuti effettivi (senza le pause) e una nota facoltativa. */
@Serializable
data class Sessione(val inizio: Long, val fine: Long, val minuti: Int, val nota: String = "")

/** Una nota del diario di gioco. [pagina] collega la nota a una pagina della wiki. */
@Serializable
data class VoceDiario(val id: String, val quando: Long, val testo: String, val foto: String? = null, val pagina: String? = null)

/** La sessione in corso (una sola alla volta): tempo accumulato prima dell'ultima pausa e, se in pausa, da quando. */
@Serializable
data class SessioneAttiva(val gameId: String, val titolo: String, val inizio: Long, val accumulatoMs: Long = 0, val ripresaIl: Long? = null) {
    val inPausa get() = ripresaIl == null
    fun elapsedMs(now: Long) = accumulatoMs + (ripresaIl?.let { now - it } ?: 0)
    fun pause(now: Long) = if (inPausa) this else copy(accumulatoMs = elapsedMs(now), ripresaIl = null)
    fun resume(now: Long) = if (!inPausa) this else copy(ripresaIl = now)
}

/** Statistiche del tempo di gioco dalle sessioni. */
object PlayTime {
    /** Minuti giocati in ognuna delle ultime [weeks] settimane (lunedì-domenica), dalla più vecchia alla più recente. */
    fun perWeek(sessions: List<Sessione>, today: java.time.LocalDate, weeks: Int = 8, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): List<Pair<java.time.LocalDate, Int>> {
        val monday = today.with(java.time.DayOfWeek.MONDAY)
        val starts = (weeks - 1 downTo 0).map { monday.minusWeeks(it.toLong()) }
        return starts.map { st ->
            val en = st.plusDays(7)
            st to sessions.filter { s ->
                val d = java.time.Instant.ofEpochMilli(s.inizio).atZone(zone).toLocalDate()
                !d.isBefore(st) && d.isBefore(en)
            }.sumOf { it.minuti }
        }
    }

    fun fmt(min: Int): String = if (min < 60) "${min} min" else "${min / 60} h" + if (min % 60 > 0) " ${min % 60} min" else ""
    fun clock(ms: Long): String { val t = ms / 1000; return "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60) }
}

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
data class CheckItem(
    val id: String, val testo: String, val fatto: Boolean = false,
    /** pagina della wiki collegata (es. la pagina del boss) */
    val pagina: String? = null,
    /** gruppo della checklist (es. "Boss", "Collezionabili"): le voci importate da una categoria della wiki */
    val gruppo: String? = null,
)
