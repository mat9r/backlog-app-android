package it.backlog.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.Game
import it.backlog.core.PIATTAFORME
import it.backlog.core.Stato
import it.backlog.core.fold

private val ORDINI = listOf("recenti" to "Aggiunti di recente", "titolo" to "Titolo A-Z", "priorita" to "Priorità", "anno" to "Anno di uscita", "durata" to "Più brevi")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    games: List<Game>?, enriching: Boolean, onOpen: (String) -> Unit, onGuide: (String) -> Unit,
    selected: Set<String>?, onSelected: (Set<String>?) -> Unit, onVisible: (List<String>) -> Unit,
    contentPadding: PaddingValues,
) {
    var q by rememberSaveable { mutableStateOf("") }
    var stato by rememberSaveable { mutableStateOf<String?>(null) }
    var plat by rememberSaveable { mutableStateOf<String?>(null) }
    var ordine by rememberSaveable { mutableStateOf("recenti") }
    val list = games.orEmpty()
    val openMG = rememberMapGenieOpener()

    val fq = fold(q)
    val filtered = list.asSequence()
        .filter { stato == null || it.stato == stato }
        .filter { plat == null || plat in it.tuttePiattaforme }
        .filter { fq.isEmpty() || fold(it.titolo + " " + it.sviluppatore + " " + it.genere).contains(fq) }
        .let { s ->
            when (ordine) {
                "titolo" -> s.sortedBy { it.titolo.lowercase() }
                "priorita" -> s.sortedWith(compareByDescending<Game> { it.priorita }.thenBy { it.titolo.lowercase() })
                "anno" -> s.sortedWith(compareByDescending<Game> { it.anno ?: 0 }.thenBy { it.titolo.lowercase() })
                "durata" -> s.sortedWith(compareBy<Game> { it.stimaOre ?: Double.MAX_VALUE }.thenBy { it.titolo.lowercase() })
                else -> s.sortedByDescending { it.aggiunto }
            }
        }.toList()
    androidx.compose.runtime.LaunchedEffect(filtered) { onVisible(filtered.map { it.id }) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(118.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 88.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { Hud(list) }
        val playing = list.filter { it.stato == Stato.IN_CORSO.key }.sortedByDescending { it.inizio }
        if (playing.isNotEmpty() && selected == null) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("GUIDE DEI GIOCHI IN CORSO", fontSize = 10.sp, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    playing.forEach { g ->
                        androidx.compose.material3.AssistChip(
                            onClick = { onGuide(g.id) },
                            label = { Text("📖 " + g.titolo, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                        androidx.compose.material3.AssistChip(onClick = { openMG(g) }, label = { Text("🗺 Map Genie") })
                    }
                }
            }
        }
        if (enriching) item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Cerco copertine e durate online…", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    q, { q = it }, placeholder = { Text("Cerca nel backlog") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Filled.Clear, "Cancella") } },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(stato == null, { stato = null }, label = { Text("Tutti ${list.size}") })
                    Stato.entries.forEach { s ->
                        val n = list.count { it.stato == s.key }
                        FilterChip(stato == s.key, { stato = if (stato == s.key) null else s.key }, label = { Text("${s.label} $n") })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MenuButton(plat ?: "Tutte le piattaforme", listOf<String?>(null) + PIATTAFORME, { it ?: "Tutte le piattaforme" }) { plat = it }
                    Spacer(Modifier.width(8.dp))
                    MenuButton(ORDINI.first { it.first == ordine }.second, ORDINI.map { it.first }, { k -> ORDINI.first { it.first == k }.second }) { ordine = it }
                }
                if (filtered.size != list.size) Text("${filtered.size} giochi su ${list.size}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (games != null && list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Il backlog è vuoto", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text("Aggiungi un gioco con il pulsante +, oppure importa il backup della versione web da Impostazioni.")
                }
            }
        }
        items(filtered, key = { it.id }) { g ->
            val sel = selected
            GameCard(
                g, isSelected = sel?.contains(g.id) == true, selecting = sel != null,
                onClick = { if (sel == null) onOpen(g.id) else onSelected(if (g.id in sel) sel - g.id else sel + g.id) },
                onLong = { onSelected((sel ?: emptySet()) + g.id) },
            )
        }
    }
}

@Composable
private fun Hud(list: List<Game>) {
    val done = list.count { it.stato == Stato.GIOCATO.key }
    val play = list.count { it.stato == Stato.IN_CORSO.key }
    val ore = list.sumOf { it.ore ?: 0.0 }
    val pct = if (list.isEmpty()) 0 else done * 100 / list.size
    val resto = list.filter { it.stato == Stato.DA_GIOCARE.key || it.stato == Stato.IN_CORSO.key }
        .sumOf { maxOf(0.0, (it.stimaOre ?: 0.0) - (it.ore ?: 0.0)) }
    val pal = LocalPalette.current
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("Completato", "$pct%")
                Stat("Giochi", "${list.size}")
                Stat("Ore giocate", "${Math.round(ore)}")
                Stat("Ore da fare", "${Math.round(resto)}")
            }
            Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp)).background(pal.todo.bg)) {
                if (list.isNotEmpty()) {
                    if (done > 0) Box(Modifier.weight(done.toFloat()).height(10.dp).background(pal.done.fg))
                    if (play > 0) Box(Modifier.weight(play.toFloat()).height(10.dp).background(pal.play.fg))
                    val rest = list.size - done - play
                    if (rest > 0) Spacer(Modifier.weight(rest.toFloat()))
                }
            }
        }
    }
}

@Composable
private fun Stat(k: String, v: String) {
    Column {
        Text(k.uppercase(), fontSize = 10.sp, letterSpacing = 0.8.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun <T> MenuButton(label: String, options: List<T>, show: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton({ open = true }) { Text("$label ▾", maxLines = 1) }
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(show(o)) }, onClick = { onPick(o); open = false }) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameCard(g: Game, isSelected: Boolean, selecting: Boolean, onClick: () -> Unit, onLong: () -> Unit) {
    val s = g.statoEnum
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLong),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(if (isSelected) Modifier.border(3.dp, accent, RoundedCornerShape(11.dp)).padding(3.dp) else Modifier) {
            Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.fillMaxWidth())
            StatusPill(s, Modifier.padding(6.dp))
            if (g.wl) Text("★ wishlist", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color(0xFF2A1D00),
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(99.dp)).background(LocalPalette.current.star).padding(horizontal = 6.dp, vertical = 2.dp))
            val st = g.stimaOre
            if (s == Stato.IN_CORSO && st != null && st > 0 && g.ore != null) {
                val f = (g.ore!! / st).coerceIn(0.0, 1.0).toFloat()
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(5.dp).background(androidx.compose.ui.graphics.Color(0x8C0F1118))) {
                    Box(Modifier.fillMaxWidth(f).height(5.dp).background(LocalPalette.current.play.fg))
                }
            }
            if (selecting) Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).clip(CircleShape)
                    .background(if (isSelected) accent else androidx.compose.ui.graphics.Color(0x730F1118))
                    .border(2.dp, androidx.compose.ui.graphics.Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (isSelected) Text("✓", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        }
        Text(g.titolo, fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(g.tuttePiattaforme.joinToString(" · "), g.anno?.toString(), g.stimaOre?.let { fmtOre(it) }).joinToString(" · "),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (g.voto > 0) Stars(g.voto, size = 12)
    }
}
