package it.backlog.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.Game
import it.backlog.core.Uscita
import it.backlog.core.UsciteData
import it.backlog.core.fold
import it.backlog.core.titleKey
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val IT = Locale.ITALIAN
private val MESE = DateTimeFormatter.ofPattern("LLLL yyyy", IT)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReleasesScreen(
    data: UsciteData?, games: List<Game>?, updating: Boolean, onRefresh: () -> Unit,
    onAdd: (Uscita, Boolean) -> Unit, contentPadding: PaddingValues,
) {
    var plats by rememberSaveable { mutableStateOf(setOf("PC", "Switch", "Switch 2")) }
    var minori by rememberSaveable { mutableStateOf(false) }
    var passate by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    val today = LocalDate.now()
    val lib = games.orEmpty().associateBy { titleKey(it.titolo) }
    val fq = fold(q)
    val list = data?.uscite.orEmpty().filter { u ->
        u.piattaforme.any { it in plats } && (minori || !u.minore) &&
            (passate || u.fine.isEmpty() || u.fine >= today.toString()) &&
            (fq.isEmpty() || fold(u.titolo).contains(fq))
    }
    val groups = list.groupBy { u ->
        when {
            u.precisione == "tba" || u.inizio.isEmpty() -> "Da annunciare"
            u.precisione == "g" || u.precisione == "m" -> runCatching { LocalDate.parse(u.inizio).format(MESE).replaceFirstChar { it.titlecase(IT) } }.getOrDefault(u.inizio.take(7))
            else -> u.etichetta.ifEmpty { u.inizio.take(4) }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        data?.aggiornato?.let { "Aggiornato il " + runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMMM yyyy", IT)) }.getOrDefault(it) } ?: "Carico…",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onRefresh, enabled = !updating) { Text(if (updating) "Aggiorno…" else "Aggiorna ora") }
                }
                if (updating) LinearProgressIndicator(Modifier.fillMaxWidth())
                OutlinedTextField(q, { q = it }, placeholder = { Text("Cerca un'uscita") }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PC", "Switch", "Switch 2").forEach { p ->
                        FilterChip(p in plats, { plats = if (p in plats && plats.size > 1) plats - p else plats + p }, label = { Text(p) })
                    }
                    FilterChip(minori, { minori = !minori }, label = { Text("Anche minori") })
                    FilterChip(passate, { passate = !passate }, label = { Text("Già uscite") })
                }
                Text("${list.size} uscite · fonti: sito Nintendo, Steam" + (if (data?.uscite?.any { "Levvvel" in it.fonti || "Nintendo Life" in it.fonti } == true) ", calendario della versione web" else ""),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        groups.forEach { (title, items) ->
            stickyHeader(key = "h-$title") {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                    Text(title, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("${items.size}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(items) { u -> ReleaseRow(u, lib[titleKey(u.titolo)], today, onAdd) }
        }
    }
}

@Composable
private fun ReleaseRow(u: Uscita, inLib: Game?, today: LocalDate, onAdd: (Uscita, Boolean) -> Unit) {
    SectionCard(Modifier.padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val d = if (u.precisione == "g") runCatching { LocalDate.parse(u.inizio) }.getOrNull() else null
                if (d != null) {
                    Text("${d.dayOfMonth}", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    Text(d.format(DateTimeFormatter.ofPattern("EEE", IT)).uppercase(), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else Text(u.etichetta.ifEmpty { if (u.precisione == "m") "mese" else "?" }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(u.titolo, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    u.piattaforme.forEach { Tag(it) }
                    Text(u.fonti.joinToString(" · ").replace("eShop", "Nintendo"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                inLib?.wl == true -> Text("★ in wishlist", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.star)
                inLib != null -> Column(horizontalAlignment = Alignment.End) {
                    Text("✓ nel backlog", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LocalPalette.current.done.fg)
                    TextButton({ onAdd(u, true) }) { Text("+ wishlist", fontSize = 12.sp) }
                }
                else -> Column(horizontalAlignment = Alignment.End) {
                    TextButton({ onAdd(u, true) }) { Text("+ wishlist", fontSize = 13.sp) }
                    TextButton({ onAdd(u, false) }) { Text("+ backlog", fontSize = 13.sp) }
                }
            }
        }
    }
}
