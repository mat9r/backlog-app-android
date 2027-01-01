package it.backlog.core

import kotlinx.serialization.Serializable
import kotlin.math.floor

/** Quanto si può ricavare rivendendo un gioco fisico: stima dagli annunci dell'usato. */
@Serializable
data class Valore(
    val giorno: String,
    /** quanto chiedono i venditori per le copie più economiche, senza spedizione */
    val stima: Double, val annunci: Int,
    /** quanto paga CEX in contanti e in buono, se compra il gioco */
    val cexContanti: Double? = null, val cexBuono: Double? = null,
    val storico: List<PrezzoGiorno> = emptyList(),
) {
    fun con(n: Valore): Valore = n.copy(storico = (storico.filter { it.giorno != n.giorno } + PrezzoGiorno(n.giorno, n.stima)).takeLast(60))

    /** Di quanto è sceso (in percento) rispetto al valore più alto delle ultime letture. 0 se non scende. */
    fun calo(): Int {
        val top = storico.takeLast(12).maxOfOrNull { it.prezzo } ?: return 0
        return if (top <= 0) 0 else ((1 - stima / top) * 100).toInt().coerceAtLeast(0)
    }

    companion object {
        /**
         * Con meno di tre annunci la stima sarebbe un tiro a caso. Si prende un prezzo basso tra quelli chiesti (il
         * primo quarto): è quello a cui si vende davvero in tempi ragionevoli. Le copie in negozio (CEX) costano di
         * più di quanto incassa un privato e non contano.
         */
        fun stima(g: Game, raw: List<UsatoSearch.Raw>, oggi: String): Valore? {
            val ok = UsatoSearch.validi(g, raw)
            val asked = ok.filter { !it.nuovo && it.sito != "CEX" }.map { r -> if (r.sito == "Vinted") (r.prezzo - 0.7) / 1.05 else r.prezzo }.filter { it > 3 }.sorted()
            val cex = ok.filter { it.sito == "CEX" && (it.contanti ?: 0.0) > 0 }.minByOrNull { it.titolo.length }
            val s = if (asked.size >= 3) asked[floor((asked.size - 1) * 0.25).toInt()] else cex?.contanti ?: return null
            return Valore(oggi, Math.round(s * 2) / 2.0, asked.size, cex?.contanti, cex?.buono, listOf(PrezzoGiorno(oggi, Math.round(s * 2) / 2.0)))
        }
        fun rivendibile(g: Game) = !g.wl && g.formato == "Fisico" && g.tuttePiattaforme.any { it.startsWith("Switch") }
    }
}
