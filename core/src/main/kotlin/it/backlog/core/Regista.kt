package it.backlog.core

import java.time.LocalDate
import kotlin.math.ceil
import kotlin.math.max

/** Il regista del backlog: dalle ore a settimana ricava un calendario di cosa giocare, in che ordine e fino a quando. */
object Regista {
    /** Un gioco in programma. [giocaFino]: il giorno in cui dovrebbe finire, a questo ritmo. */
    data class Turno(val gioco: Game, val dal: LocalDate, val giocaFino: LocalDate, val ore: Double, val stimata: Boolean, val motivo: String, val attesa: Boolean = false)
    /** Un'uscita che si aspetta (dalla lista desideri). [chiudiPrima]: i giochi da finire prima. */
    data class Attesa(val gioco: Game, val data: LocalDate, val precisa: Boolean, val chiudiPrima: List<Game>, val inTempo: Boolean, val testo: String)
    /** Un gioco della lista desideri: comprarlo ora o aspettare? */
    data class Acquisto(val gioco: Game, val aspetta: Boolean, val testo: String)
    data class Piano(val turni: List<Turno>, val attese: List<Attesa>, val acquisti: List<Acquisto>, val fuori: Int, val finito: LocalDate?)

    /** Senza una durata conosciuta si usa una misura media, e lo si dice. */
    private const val ORE_IGNOTE = 15.0
    private fun rimaste(g: Game, giocate: Double): Pair<Double, Boolean> {
        val tot = g.stimaOre
        val done = max(g.ore ?: 0.0, giocate)
        // chi ha già superato la stima probabilmente è vicino alla fine, ma non ha finito
        return if (tot == null) max(ORE_IGNOTE - done, 4.0) to true else max(tot - done, max(1.0, tot * 0.1)) to false
    }

    /**
     * [oreSettimana]: quante ore si gioca a settimana. [giocate]: ore registrate con le sessioni, per gioco.
     * [uscite]: data di uscita dei giochi della lista desideri non ancora usciti (id -> data, precisa?).
     */
    fun piano(games: List<Game>, oreSettimana: Double, oggi: LocalDate, giocate: Map<String, Double> = emptyMap(), uscite: Map<String, Pair<LocalDate, Boolean>> = emptyMap(), mesi: Long = 12): Piano {
        val perDay = max(oreSettimana, 0.5) / 7
        val end = oggi.plusMonths(mesi)
        val now = games.filter { !it.wl && it.statoEnum == Stato.IN_CORSO }.sortedWith(compareByDescending<Game> { it.priorita }.thenBy { rimaste(it, giocate[it.id] ?: 0.0).first }.thenBy { it.titolo })
        val todo = games.filter { !it.wl && it.statoEnum == Stato.DA_GIOCARE && it.formato != "Da comprare" }
            .sortedWith(compareByDescending<Game> { it.priorita }.thenByDescending { voto(it) }.thenBy { it.stimaOre ?: ORE_IGNOTE }.thenBy { it.aggiunto }.thenBy { it.titolo })
        val waits = uscite.entries.mapNotNull { (id, d) -> games.firstOrNull { it.id == id && it.wl }?.let { Triple(it, d.first, d.second) } }.filter { it.second.isAfter(oggi) && it.second.isBefore(end) }.sortedBy { it.second }.toMutableList()

        val out = ArrayList<Turno>()
        var day = oggi.toEpochDay().toDouble()
        val queue = (now + todo).toMutableList()
        fun place(g: Game, why: String, wait: Boolean) {
            val (h, guess) = rimaste(g, giocate[g.id] ?: 0.0)
            val from = LocalDate.ofEpochDay(day.toLong())
            day += h / perDay
            out += Turno(g, from, LocalDate.ofEpochDay(ceil(day).toLong().coerceAtLeast(from.toEpochDay() + 1) - 1), h, guess, why, wait)
        }
        while (LocalDate.ofEpochDay(day.toLong()).isBefore(end) && out.size < 60) {
            // un gioco aspettato entra quando esce, tra un gioco e l'altro
            val w = waits.firstOrNull { it.second.toEpochDay() <= day }
            if (w != null) { waits.remove(w); place(w.first, "L'aspettavi: esce il ${data(w.second)}", true); continue }
            val next = waits.firstOrNull()?.second?.toEpochDay()?.toDouble()
            var g = queue.firstOrNull() ?: break
            var why = when { g.statoEnum == Stato.IN_CORSO -> "Già iniziato: meglio chiuderlo"; g.priorita == 3 -> "Priorità alta"; g.priorita == 2 -> "Priorità media"; else -> "Prossimo del backlog" }
            if (next != null && g.statoEnum != Stato.IN_CORSO && day + rimaste(g, giocate[g.id] ?: 0.0).first / perDay > next + 3) {
                // non si finisce in tempo prima dell'uscita: se c'è un gioco più corto che ci sta, tocca a lui
                queue.filter { it.priorita >= g.priorita - 1 || it.priorita > 0 }.take(25).filter { day + rimaste(it, giocate[it.id] ?: 0.0).first / perDay <= next }.maxByOrNull { it.priorita * 100 + rimaste(it, 0.0).first }
                    .let { short ->
                        if (short != null) { g = short; why = "Ci sta prima di ${waits.first().first.titolo}" }
                        // manca poco all'uscita e niente ci sta: inutile cominciare un gioco lungo per lasciarlo a metà
                        else if (next - day <= 14) { day = next; null }
                        else short
                    }
                if (day == next) continue
            }
            queue.remove(g); place(g, why, false)
        }

        val attese = uscite.entries.mapNotNull { (id, d) -> games.firstOrNull { it.id == id && it.wl }?.let { Triple(it, d.first, d.second) } }.filter { it.second.isAfter(oggi) }.sortedBy { it.second }.map { (g, d, exact) ->
            val before = out.filter { !it.attesa && it.dal.isBefore(d) }
            val must = before.filter { it.gioco.statoEnum == Stato.IN_CORSO }.map { it.gioco }
            val late = before.filter { it.gioco.statoEnum == Stato.IN_CORSO && it.giocaFino.isAfter(d) }
            val extra = before.filter { it.gioco !in must && !it.giocaFino.isAfter(d) }.map { it.gioco }
            val whenTxt = if (exact) "Esce il ${data(d)}" else "Esce intorno a ${mese(d)}"
            val txt = when {
                late.isNotEmpty() -> "$whenTxt: a questo ritmo ${nomi(late.map { it.gioco })} non ${if (late.size == 1) "sarà finito" else "saranno finiti"} in tempo" + late.firstOrNull()?.let { l -> val days = (d.toEpochDay() - oggi.toEpochDay()).coerceAtLeast(1); val need = now.sumOf { rimaste(it, giocate[it.id] ?: 0.0).first } / days * 7; " (servirebbero ${Math.round(need)} ore a settimana)" }.orEmpty() + "."
                must.isNotEmpty() -> "$whenTxt: chiudi prima ${nomi(must)}" + (if (extra.isNotEmpty()) " e avrai tempo anche per ${nomi(extra)}" else "") + "."
                extra.isNotEmpty() -> "$whenTxt: prima fai in tempo a finire ${nomi(extra)}."
                else -> "$whenTxt: hai il campo libero."
            }
            Attesa(g, d, exact, must + extra, late.isEmpty(), txt)
        }
        val acquisti = games.filter { it.wl && it.id !in uscite }.sortedByDescending { it.priorita }.map { g ->
            val backlogDays = (now + todo.filter { it.priorita >= max(g.priorita, 1) }).sumOf { rimaste(it, giocate[it.id] ?: 0.0).first } / perDay
            val free = oggi.plusDays(backlogDays.toLong())
            when {
                backlogDays <= 21 -> Acquisto(g, false, "Puoi prenderlo: lo cominceresti entro ${settimane(backlogDays)}.")
                else -> Acquisto(g, true, "Non ora: prima hai ${now.size + todo.count { it.priorita >= max(g.priorita, 1) }} giochi più urgenti, non lo toccheresti prima di ${mese(free)}. Aspettando può scendere di prezzo.")
            }
        }
        val done = if (queue.isEmpty()) out.lastOrNull()?.giocaFino else null
        return Piano(out, attese, acquisti, queue.size, done)
    }

    private fun voto(g: Game) = g.hltb?.voto ?: 0
    private fun nomi(l: List<Game>): String = l.map { it.titolo }.let { if (it.size <= 1) it.firstOrNull().orEmpty() else if (it.size <= 3) it.dropLast(1).joinToString(", ") + " e " + it.last() else it.take(2).joinToString(", ") + " e altri ${it.size - 2}" }
    private val MESI = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")
    fun data(d: LocalDate) = "${d.dayOfMonth} ${MESI[d.monthValue - 1]}"
    fun mese(d: LocalDate) = "${MESI[d.monthValue - 1]} ${d.year}"
    private fun settimane(days: Double) = if (days < 7) "pochi giorni" else ceil(days / 7).toInt().let { if (it == 1) "una settimana" else "$it settimane" }

    /** Le ore a settimana davvero giocate, dalle sessioni delle ultime quattro settimane intere. null se non ce ne sono abbastanza. */
    fun ritmo(sessioni: List<Sessione>, oggi: LocalDate): Double? {
        val w = PlayTime.perWeek(sessioni, oggi, 5).dropLast(1).map { it.second }
        val used = w.dropWhile { it == 0 }
        return if (used.size < 2 || used.sum() < 60) null else Math.round(used.sum() / 60.0 / used.size * 2) / 2.0
    }
}
