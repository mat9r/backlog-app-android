package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import it.backlog.core.PlayTime
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.core.Game
import it.backlog.core.Stato

/**
 * "In gioco": i giochi in corso con tutto quello che serve mentre giochi — guida, mappe,
 * ultima pagina letta, checklist e segnaposti trovati.
 */
@Composable
fun PlayingScreen(
    games: List<Game>?, onGuide: (String) -> Unit, onOpenGame: (String) -> Unit, onExplore: (String) -> Unit = {},
    onPage: (String, String, String) -> Unit, onPersonalMap: (String, String) -> Unit, onOpenFile: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val store = (LocalContext.current.applicationContext as BacklogApp).offline
    val webPages by store.webPages.collectAsState()
    val playing = games.orEmpty().filter { it.stato == Stato.IN_CORSO.key }.sortedByDescending { it.inizio }
    val openMaps = rememberMapGenieOpener()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (games != null && playing.isEmpty()) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Nessun gioco in corso", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Segna un gioco come \"In corso\" (nella sua scheda o tenendolo premuto in Libreria): qui trovi la sua guida, le mappe e i tuoi progressi.", fontSize = 14.sp)
                }
            }
        }
        items(playing, key = { it.id }) { g -> PlayingCard(g, onGuide, onOpenGame, onPage, onPersonalMap, onExplore) { openMaps(g) } }
        if (webPages.isNotEmpty()) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Pagine web salvate offline", fontWeight = FontWeight.Bold)
                    Text("Salvate dal browser interno (menu ⋮ → Salva per leggere offline). Le pagine molto interattive offline possono funzionare solo in parte.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    webPages.forEach { w ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { onOpenFile("file://" + w.file) }.padding(vertical = 4.dp)) {
                                Text(w.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(w.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            androidx.compose.material3.IconButton({ store.removeWeb(w.url) }) {
                                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Clear, "Elimina")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayingCard(
    g: Game, onGuide: (String) -> Unit, onOpenGame: (String) -> Unit,
    onPage: (String, String, String) -> Unit, onPersonalMap: (String, String) -> Unit, onExplore: (String) -> Unit, onWebMaps: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val d by guide.data(g.id).collectAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(72.dp).clickable { onOpenGame(g.id) }) { Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.fillMaxWidth(), small = true) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(g.titolo, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { onOpenGame(g.id) })
                    val st = g.stimaOre
                    val ore = g.ore
                    Text(
                        listOfNotNull(
                            g.piattaforma,
                            when {
                                ore != null && st != null && st > 0 -> "${fmtOre(ore)} di ${fmtOre(st)}"
                                ore != null -> "${fmtOre(ore)} giocate"
                                st != null -> "circa ${fmtOre(st)}"
                                else -> null
                            },
                        ).joinToString(" · "),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (ore != null && st != null && st > 0) {
                        LinearProgressIndicator(progress = { (ore / st).coerceIn(0.0, 1.0).toFloat() }, modifier = Modifier.fillMaxWidth().height(5.dp))
                    }
                    val done = d.checklist.count { it.fatto }
                    val found = d.trovati.values.sumOf { it.size }
                    val bits = listOfNotNull(
                        if (d.checklist.isNotEmpty()) "checklist $done/${d.checklist.size}" else null,
                        if (found > 0) "$found segnaposti trovati" else null,
                    )
                    if (bits.isNotEmpty()) Text(bits.joinToString(" · "), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // ---- sessione di gioco
            val sess by app.sessions.active.collectAsState()
            val mine = sess?.takeIf { it.gameId == g.id }
            var noting by remember { mutableStateOf(false) }
            var stopping by remember { mutableStateOf(false) }
            if (mine != null) {
                val el = rememberElapsed(mine)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (mine.inPausa) "Sessione in pausa" else "Sessione in corso", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(PlayTime.clock(el), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    androidx.compose.material3.TextButton({ app.sessions.toggle() }) { Text(if (mine.inPausa) "Riprendi" else "Pausa") }
                    androidx.compose.material3.TextButton({ stopping = true }) { Text("Fine", fontWeight = FontWeight.Bold) }
                }
                if (stopping) StopSessionDialog(mine, el) { stopping = false }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (mine == null) Button({ app.sessions.start(g) }) { Text("▶ Inizia sessione") }
                OutlinedButton({ noting = true }) { Text("✎ Nota") }
            }
            if (noting) QuickNoteDialog(g.id) { noting = false }
            d.sessioni.lastOrNull()?.let { last ->
                val tot = d.sessioni.sumOf { it.minuti }
                val day = java.time.Instant.ofEpochMilli(last.inizio).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                val label = when (day) {
                    java.time.LocalDate.now() -> "oggi"
                    java.time.LocalDate.now().minusDays(1) -> "ieri"
                    else -> day.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ITALIAN))
                }
                Text(
                    "Ultima sessione: $label, ${PlayTime.fmt(last.minuti)}" + (if (last.nota.isNotEmpty()) " · \"${last.nota}\"" else "") +
                        " · in tutto ${PlayTime.fmt(tot)} in ${d.sessioni.size} sessioni",
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            d.checklist.firstOrNull { !it.fatto }?.let { next ->
                val left = d.checklist.count { !it.fatto }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(false, { v ->
                        scope.launch { guide.update(g.id) { dd -> dd.copy(checklist = dd.checklist.map { if (it.id == next.id) it.copy(fatto = v) else it }) } }
                    })
                    Column(Modifier.weight(1f)) {
                        Text("Prossimo: " + next.testo, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.then(next.pagina?.let { pg -> d.wikiApi?.let { a -> Modifier.clickable { onPage(g.id, a, pg) } } } ?: Modifier))
                        Text("ne restano $left" + (next.gruppo?.let { " · $it" } ?: ""), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            d.diario.firstOrNull()?.takeIf { it.testo.isNotEmpty() }?.let { n ->
                Text("✎ " + n.testo, fontSize = 12.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onGuide(g.id) }) { Text("Guida") }
                OutlinedButton({ onExplore(g.id) }) { Text("Esplora") }
                OutlinedButton(onWebMaps) { Text("Mappe") }
                d.mappe.forEach { pm -> OutlinedButton({ onPersonalMap(g.id, pm.id) }) { Text(pm.nome, maxLines = 1) } }
                d.wikiWeb.forEach { l -> OutlinedButton({ uri.openUri(l.url) }) { Text(l.nome, maxLines = 1) } }
            }
            val api = d.wikiApi
            val last = d.recenti.firstOrNull()
            if (api != null && last != null) {
                Text(
                    "Continua a leggere: $last", fontSize = 13.5.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { onPage(g.id, api, last) }.padding(vertical = 2.dp),
                )
            }
            if (d.salvate.isNotEmpty() && api != null) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.salvate.take(8).forEach { t ->
                        androidx.compose.material3.AssistChip(onClick = { onPage(g.id, api, t) }, label = { Text("★ $t", maxLines = 1) })
                    }
                }
            }
        }
    }
}
