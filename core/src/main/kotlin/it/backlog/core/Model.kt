package it.backlog.core

import kotlinx.serialization.Serializable

/** Stati di un gioco, con gli stessi valori usati dal backlog web (così i backup restano compatibili). */
enum class Stato(val key: String, val label: String) {
    DA_GIOCARE("da-giocare", "Da giocare"),
    IN_CORSO("in-corso", "In corso"),
    GIOCATO("giocato", "Giocato"),
    ABBANDONATO("abbandonato", "Abbandonato");

    companion object {
        fun of(key: String?): Stato = entries.firstOrNull { it.key == key } ?: DA_GIOCARE
    }
}

val PIATTAFORME = listOf("PC", "Steam Deck", "Switch", "Switch 2", "Mobile", "Retro", "Altro")
val FORMATI = listOf("", "Fisico", "Digitale", "Abbonamento", "Da comprare")
val GENERI = listOf(
    "Action", "Avventura", "RPG", "JRPG", "Metroidvania", "Platform", "Sparatutto", "Strategia", "Simulazione",
    "Sport", "Corse", "Picchiaduro", "Horror", "Puzzle", "Roguelike", "Indie", "Party", "Musica", "Da tavolo",
)
val PRIORITA = listOf(0 to "Nessuna", 3 to "Alta", 2 to "Media", 1 to "Bassa")

@Serializable
data class Hltb(
    val id: Long? = null,
    val nome: String? = null,
    val storia: Double? = null,
    val extra: Double? = null,
    val completo: Double? = null,
    val voto: Int? = null,
)

/** Un gioco del backlog. I nomi dei campi sono quelli del backup JSON della versione web. */
@Serializable
data class Game(
    val id: String,
    val titolo: String,
    val stato: String = Stato.DA_GIOCARE.key,
    val piattaforma: String = "PC",
    val altrePiattaforme: List<String> = emptyList(),
    val formato: String = "",
    val genere: String = "",
    val anno: Int? = null,
    val sviluppatore: String = "",
    val priorita: Int = 0,
    val ore: Double? = null,
    val stima: Double? = null,
    val inizio: String = "",
    val fine: String = "",
    val note: String = "",
    val voto: Int = 0,
    val copertinaUrl: String? = null,
    val sistema: String? = null,
    val steamId: String? = null,
    val hltb: Hltb? = null,
    val wl: Boolean = false,
    val wlFormato: String = "",
    val wlNegozio: String = "",
    val wlPrezzo: Double? = null,
    val wlLink: String = "",
    val wlAggiunto: String? = null,
    val wlComprato: String? = null,
    val aggiunto: Long = 0,
    /** true finché copertina, durata e dati mancanti non sono stati cercati online. */
    val daCompletare: Boolean = false,
    /** Esito dell'ultima ricerca automatica della copertina (null = mai cercata). */
    val copertinaEsito: String? = null,
) {
    val statoEnum: Stato get() = Stato.of(stato)
    val tuttePiattaforme: List<String> get() = (listOf(piattaforma) + altrePiattaforme).distinct()
    /** Ore stimate per la storia: quella scritta a mano, altrimenti HowLongToBeat. */
    val stimaOre: Double? get() = stima ?: hltb?.storia
}

/** Un risultato della ricerca nei cataloghi (locali o online) con cui precompilare un gioco nuovo. */
data class CatalogHit(
    val titolo: String,
    val piattaforma: String,
    val anno: Int? = null,
    val editore: String = "",
    val genere: String = "",
    val img: String = "",
    val sistema: String? = null,
    val steamId: String? = null,
    val fonte: String,
)

/** Una uscita in calendario. [inizio]/[fine] sono date ISO (AAAA-MM-GG), vuote se "da annunciare". */
@Serializable
data class Uscita(
    val titolo: String,
    val inizio: String,
    val fine: String,
    /** g = giorno esatto, m = mese, q = trimestre/semestre, a = anno, tba = da annunciare */
    val precisione: String,
    val etichetta: String = "",
    val piattaforme: List<String>,
    val fonti: List<String>,
    val minore: Boolean = false,
    val img: String = "",
)

@Serializable
data class UsciteData(val aggiornato: String, val uscite: List<Uscita>)

/** Esito di una fonte online in un aggiornamento: mostrato nelle impostazioni. */
@Serializable
data class EsitoFonte(val fonte: String, val ok: Boolean, val nota: String, val quando: String)
