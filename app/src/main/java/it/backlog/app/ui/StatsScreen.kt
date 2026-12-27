package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.PlayTime
import it.backlog.app.BacklogApp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import it.backlog.core.PIATTAFORME
import it.backlog.core.Stato
import java.time.LocalDate
import java.util.Locale

private val MESI = listOf("gen", "feb", "mar", "apr", "mag", "giu", "lug", "ago", "set", "ott", "nov", "dic")

/** Anno in cui un gioco è stato finito: dalla data "Finito il", altrimenti sconosciuto. */
private fun Game.annoFine(): Int? = fine.take(4).toIntOrNull()
private fun Game.meseFine(): Int? = fine.takeIf { it.length >= 7 }?.substring(5, 7)?.toIntOrNull()

@Composable
fun StatsScreen(games: List<Game>?, obiettivo: Int, onObiettivo: (Int) -> Unit, contentPadding: PaddingValues) {
    val list = games.orEmpty()
    val now = LocalDate.now().year
    var anno by remember { mutableIntStateOf(now) }
    var editGoal by remember { mutableStateOf(false) }
    val pal = LocalPalette.current
    val finitiAnno = list.filter { it.stato == Stato.GIOCATO.key && it.annoFine() == anno }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // ---------- obiettivo annuale ----------
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ anno-- }) { Text("◀") }
                    Text("$anno", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    TextButton({ if (anno < now) anno++ }, enabled = anno < now) { Text("▶") }
                    Spacer(Modifier.weight(1f))
                    TextButton({ editGoal = true }) { Text(if (obiettivo > 0) "Obiettivo: $obiettivo" else "Imposta obiettivo") }
                }
                val n = finitiAnno.size
                Text(
                    if (obiettivo > 0) "$n di $obiettivo giochi finiti" else "$n giochi finiti",
                    fontSize = 26.sp, fontWeight = FontWeight.Bold,
                )
                if (obiettivo > 0) {
                    val f = (n.toFloat() / obiettivo).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(4.dp)).background(pal.todo.bg)) {
                        Box(Modifier.fillMaxWidth(f).height(12.dp).background(pal.done.fg))
                    }
                    if (anno == now) {
                        val today = LocalDate.now()
                        val atteso = obiettivo * today.dayOfYear / today.lengthOfYear().toFloat()
                        Text(
                            when {
                                n >= obiettivo -> "Obiettivo raggiunto!"
                                n >= atteso -> "Sei in anticipo sul ritmo (a oggi ne servivano ${"%.0f".format(atteso)})."
                                else -> "Ti mancano ${obiettivo - n} giochi; per stare al passo ne servivano ${"%.0f".format(Locale.ITALY, atteso)} a oggi."
                            },
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text("Conta i giochi \"Giocato\" con la data \"Finito il\" nell'anno.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // grafico per mese
                val perMese = IntArray(12).also { a -> finitiAnno.forEach { g -> g.meseFine()?.let { m -> if (m in 1..12) a[m - 1]++ } } }
                val max = (perMese.maxOrNull() ?: 0).coerceAtLeast(1)
                Row(Modifier.fillMaxWidth().height(130.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                    perMese.forEachIndexed { i, v ->
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                            if (v > 0) Text("$v", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Box(
                                Modifier.fillMaxWidth().height((90f * v / max).coerceAtLeast(2f).dp)
                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                    .background(if (v > 0) pal.done.fg else pal.line),
                            )
                            Text(MESI[i], fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
                val ore = finitiAnno.sumOf { it.ore ?: 0.0 }
                if (ore > 0) Text("Ore sui giochi finiti nel $anno: ${Math.round(ore)}", fontSize = 13.sp)
            }
        }

        // ---------- tempo di gioco dalle sessioni ----------
        PlayTimeCard(list)

        // ---------- numeri generali ----------
        SectionCard {
            val voti = list.filter { it.voto > 0 }
            val resto = list.filter { it.stato == Stato.DA_GIOCARE.key || it.stato == Stato.IN_CORSO.key }
            val oreRes = resto.sumOf { maxOf(0.0, (it.stimaOre ?: 0.0) - (it.ore ?: 0.0)) }
            val senzaStima = resto.count { it.stimaOre == null }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("In generale", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Row(Modifier.fillMaxWidth()) {
                    Tile("Giochi", "${list.size}", Modifier.weight(1f))
                    Tile("Finiti", "${list.count { it.stato == Stato.GIOCATO.key }}", Modifier.weight(1f))
                    Tile("Voto medio", if (voti.isEmpty()) "–" else "%.1f ★".format(Locale.ITALY, voti.map { it.voto }.average()), Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth()) {
                    Tile("Ore giocate", "${Math.round(list.sumOf { it.ore ?: 0.0 })}", Modifier.weight(1f))
                    Tile("Ore da fare", "${Math.round(oreRes)}", Modifier.weight(1f), if (senzaStima > 0) "$senzaStima senza stima" else null)
                    Tile("In wishlist", "${list.count { it.wl }}", Modifier.weight(1f))
                }
            }
        }

        // ---------- per piattaforma ----------
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Per piattaforma", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val maxN = PIATTAFORME.maxOf { p -> list.count { it.piattaforma == p } }.coerceAtLeast(1)
                PIATTAFORME.forEach { p ->
                    val gs = list.filter { it.piattaforma == p }
                    if (gs.isNotEmpty()) StackRow(p, gs, maxN)
                }
                Legend()
            }
        }

        // ---------- per genere ----------
        val generi = list.filter { it.genere.isNotEmpty() }.groupBy { it.genere }.entries.sortedByDescending { it.value.size }.take(10)
        if (generi.isNotEmpty()) SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Generi più presenti", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val maxN = generi.first().value.size
                generi.forEach { (g, gs) -> StackRow(g, gs, maxN) }
                Legend()
            }
        }
    }

    if (editGoal) {
        var t by remember { mutableStateOf(if (obiettivo > 0) obiettivo.toString() else "") }
        AlertDialog(
            onDismissRequest = { editGoal = false },
            title = { Text("Obiettivo annuale") },
            text = {
                OutlinedTextField(t, { v -> t = v.filter { it.isDigit() }.take(3) }, label = { Text("Giochi da finire in un anno") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
            },
            confirmButton = { TextButton({ onObiettivo(t.toIntOrNull() ?: 0); editGoal = false }) { Text("Salva") } },
            dismissButton = { TextButton({ editGoal = false }) { Text("Annulla") } },
        )
    }
}

@Composable
private fun Tile(k: String, v: String, modifier: Modifier, d: String? = null) {
    Column(modifier) {
        Text(k.uppercase(), fontSize = 10.sp, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        d?.let { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Una riga con barra divisa per stato (giocato, in corso, da giocare, abbandonato). */
@Composable
private fun StackRow(name: String, gs: List<Game>, maxN: Int) {
    val pal = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(96.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.weight(1f).height(14.dp)) {
            val order = listOf(Stato.GIOCATO, Stato.IN_CORSO, Stato.DA_GIOCARE, Stato.ABBANDONATO)
            order.forEach { s ->
                val n = gs.count { it.stato == s.key }
                if (n > 0) Box(Modifier.weight(n.toFloat()).fillMaxHeight().padding(end = 2.dp).clip(RoundedCornerShape(3.dp)).background(pal.of(s).fg))
            }
            val empty = maxN - gs.size
            if (empty > 0) Spacer(Modifier.weight(empty.toFloat()))
        }
        Text("  ${gs.size}", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Legend() {
    val pal = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(Stato.GIOCATO, Stato.IN_CORSO, Stato.DA_GIOCARE, Stato.ABBANDONATO).forEach { s ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(pal.of(s).fg))
                Text(" " + s.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Ore giocate per settimana (ultime 8) e giochi più giocati negli ultimi 30 giorni, dalle sessioni cronometrate. */
@Composable
private fun PlayTimeCard(games: List<Game>) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as BacklogApp
    val active by app.sessions.active.collectAsState()
    var all by remember { mutableStateOf<Map<String, GuideData>?>(null) }
    LaunchedEffect(active) { all = app.guide.all() }
    val data = all ?: return
    val sessions = data.values.flatMap { it.sessioni }
    if (sessions.isEmpty()) {
        SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Tempo di gioco", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("Avvia una sessione dalla scheda In gioco: qui vedrai le ore giocate settimana per settimana.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }
    val pal = LocalPalette.current
    val weeks = PlayTime.perWeek(sessions, LocalDate.now(), 8)
    val max = (weeks.maxOfOrNull { it.second } ?: 0).coerceAtLeast(1)
    val since = System.currentTimeMillis() - 30L * 86_400_000
    val names = games.associate { it.id to it.titolo }
    val top = data.mapValues { (_, d) -> d.sessioni.filter { it.inizio >= since }.sumOf { it.minuti } }.filterValues { it > 0 }
        .entries.sortedByDescending { it.value }.take(5)
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Tempo di gioco", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Questa settimana: ${PlayTime.fmt(weeks.last().second)} · media ${PlayTime.fmt(weeks.sumOf { it.second } / weeks.size)} a settimana",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                weeks.forEach { (start, min) ->
                    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                        if (min > 0) Text("${(min + 30) / 60}h", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height((80f * min / max).coerceAtLeast(2f).dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(if (min > 0) MaterialTheme.colorScheme.primary else pal.line))
                        Text("${start.dayOfMonth}/${start.monthValue}", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            if (top.isNotEmpty()) {
                Text("Più giocati negli ultimi 30 giorni", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                top.forEach { (id, min) ->
                    Row {
                        Text(names[id] ?: "Gioco eliminato", fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(PlayTime.fmt(min), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
