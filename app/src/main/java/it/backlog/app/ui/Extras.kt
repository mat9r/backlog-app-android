package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.Game
import it.backlog.core.PIATTAFORME
import it.backlog.core.PRIORITA
import it.backlog.core.Stato
import java.time.LocalDate
import kotlin.random.Random

/** Azioni sui giochi selezionati. */
sealed interface BulkAction {
    data class SetStato(val stato: Stato) : BulkAction
    data class SetPriorita(val p: Int) : BulkAction
    data class SetPiattaforma(val p: String) : BulkAction
    data class Wishlist(val on: Boolean) : BulkAction
    data object Delete : BulkAction
}

fun BulkAction.label(): String = when (this) {
    is BulkAction.SetStato -> "Stato \"${stato.label}\""
    is BulkAction.SetPriorita -> "Priorità " + PRIORITA.first { it.first == p }.second.lowercase()
    is BulkAction.SetPiattaforma -> "Piattaforma $p"
    is BulkAction.Wishlist -> if (on) "Aggiunti alla wishlist" else "Tolti dalla wishlist"
    BulkAction.Delete -> "Eliminati"
}

fun BulkAction.apply(g: Game): Game = when (this) {
    is BulkAction.SetStato -> {
        val today = LocalDate.now().toString()
        g.copy(
            stato = stato.key,
            inizio = if (stato == Stato.IN_CORSO && g.inizio.isEmpty()) today else g.inizio,
            fine = if (stato == Stato.GIOCATO && g.fine.isEmpty()) today else g.fine,
        )
    }
    is BulkAction.SetPriorita -> g.copy(priorita = p)
    is BulkAction.SetPiattaforma -> g.copy(piattaforma = p, altrePiattaforme = g.altrePiattaforme - p)
    is BulkAction.Wishlist -> g.copy(wl = on, wlAggiunto = if (on) g.wlAggiunto ?: LocalDate.now().toString() else g.wlAggiunto)
    BulkAction.Delete -> g
}

@Composable
fun SelectionBar(count: Int, onAll: () -> Unit, onClose: () -> Unit, onAction: (BulkAction) -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    val on = MaterialTheme.colorScheme.background
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.onBackground).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (count == 1) "1 selezionato" else "$count selezionati", color = on, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.weight(1f))
            TextButton(onAll) { Text("Tutti", color = on) }
            TextButton(onClose) { Text("Fine", color = on, fontWeight = FontWeight.Bold) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BarMenu("Stato", Stato.entries, { it.label }, count > 0) { onAction(BulkAction.SetStato(it)) }
            BarMenu("Priorità", PRIORITA, { it.second }, count > 0) { onAction(BulkAction.SetPriorita(it.first)) }
            BarMenu("Piattaforma", PIATTAFORME, { it }, count > 0) { onAction(BulkAction.SetPiattaforma(it)) }
            BarMenu("Wishlist", listOf(true, false), { if (it) "Aggiungi alla wishlist" else "Togli dalla wishlist" }, count > 0) { onAction(BulkAction.Wishlist(it)) }
            Button({ confirmDelete = true }, enabled = count > 0, colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = LocalPalette.current.danger)) { Text("Elimina") }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Eliminare $count giochi?") },
        text = { Text("Potrai annullare subito dopo dal messaggio in basso.") },
        confirmButton = { TextButton({ confirmDelete = false; onAction(BulkAction.Delete) }) { Text("Elimina") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Annulla") } },
    )
}

@Composable
private fun <T> BarMenu(label: String, options: List<T>, show: (T) -> String, enabled: Boolean, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, enabled = enabled,
            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.background)) { Text("$label ▾") }
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(show(o)) }, onClick = { onPick(o); open = false }) }
        }
    }
}

/** "Cosa gioco adesso?": sceglie a caso tra i giochi da giocare, con i filtri scelti (la priorità alta pesa di più). */
@Composable
fun PickDialog(games: List<Game>, onDismiss: () -> Unit, onStart: (Game) -> Unit, onOpen: (Game) -> Unit) {
    var plat by remember { mutableStateOf<String?>(null) }
    var maxOre by remember { mutableStateOf<Int?>(null) }
    var anche by remember { mutableStateOf(false) }
    var seed by remember { mutableStateOf(Random.nextLong()) }
    val pool = games.filter { g ->
        (g.stato == Stato.DA_GIOCARE.key || (anche && g.stato == Stato.IN_CORSO.key)) && !g.wl &&
            (plat == null || plat in g.tuttePiattaforme) &&
            (maxOre == null || (g.stimaOre ?: Double.MAX_VALUE) <= maxOre!!)
    }
    val pick = remember(pool, seed) {
        if (pool.isEmpty()) null else {
            val r = Random(seed)
            val weights = pool.map { 1 + it.priorita * 2 }
            var x = r.nextInt(weights.sum())
            pool.first { g -> x -= 1 + g.priorita * 2; x < 0 }
        }
    }
    val plats = games.flatMap { it.tuttePiattaforme }.distinct().sortedBy { PIATTAFORME.indexOf(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cosa gioco adesso?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(plat == null, { plat = null }, label = { Text("Tutte") })
                    plats.forEach { p -> FilterChip(plat == p, { plat = if (plat == p) null else p }, label = { Text(p) }) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf<Int?>(null, 10, 20, 40).forEach { h ->
                        FilterChip(maxOre == h, { maxOre = h }, label = { Text(if (h == null) "Qualsiasi durata" else "≤ $h h") })
                    }
                    FilterChip(anche, { anche = !anche }, label = { Text("Anche in corso") })
                }
                if (pick == null) Text("Nessun gioco con questi filtri.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Cover(pick.titolo, pick.copertinaUrl, pick.piattaforma, Modifier.width(96.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(pick.titolo, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(listOfNotNull(pick.piattaforma, pick.genere.ifEmpty { null }, pick.stimaOre?.let { "circa " + fmtOre(it) }).joinToString(" · "),
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Scelto tra ${pool.size} giochi", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ onOpen(pick) }) { Text("Apri la scheda") }
                    }
                }
            }
        },
        confirmButton = { if (pick != null && pick.stato != Stato.IN_CORSO.key) TextButton({ onStart(pick) }) { Text("Inizio adesso") } },
        dismissButton = { TextButton({ seed = Random.nextLong() }, enabled = pool.size > 1) { Text("Un altro") } },
    )
}
