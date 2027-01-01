package it.backlog.app.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.MappaRecente
import it.backlog.core.PlayTime
import it.backlog.core.Sessione
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// Guida di un gioco: scheda "Adesso"

/** "Adesso": la sessione, l'ultima mappa e l'ultima pagina, le prossime cose da fare e l'ultima nota. */
@Composable
internal fun NowTab(
    g: Game, data: GuideData, onSearch: () -> Unit, onPage: (String, String) -> Unit, onMap: (String, String) -> Unit, onPersonalMap: (String) -> Unit,
    onOpenGame: () -> Unit, go: (Int, String) -> Unit,
) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val sess by app.sessions.active.collectAsState()
    var noting by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    val api = data.wikiApi
    val mine = sess?.takeIf { it.gameId == g.id }
    val elapsed = rememberElapsed(mine)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onSearch).padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.width(10.dp))
                Text("Cerca boss, oggetto, nota…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // ---- sessione
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mine != null) {
                        Column(Modifier.weight(1f)) {
                            Hint(if (mine.inPausa) "Sessione in pausa" else "Sessione in corso")
                            Text(PlayTime.clock(elapsed), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton({ app.sessions.toggle() }) { Text(if (mine.inPausa) "Riprendi" else "Pausa") }
                        Button({ stopping = true }) { Text("Fine") }
                    } else {
                        Column(Modifier.weight(1f)) {
                            val last = data.sessioni.maxByOrNull { it.inizio }
                            Text(if (last == null) "Stai per giocare?" else "Ultima sessione", fontWeight = FontWeight.SemiBold)
                            Hint(if (last == null) "La sessione aggiunge da sola le ore giocate." else dayLabel(last.inizio) + ", " + PlayTime.fmt(last.minuti))
                        }
                        Button({ app.sessions.start(g) }) { Text("▶ Sessione") }
                    }
                }
            }
        }
        // ---- percorso
        item(key = "percorso") { PathCard(g, data) { go(GuideTabs.PROGRESS, SUB_PATH) } }
        // ---- riprendi
        val map = data.recentMaps().firstOrNull() ?: data.mappe.lastOrNull()?.let { MappaRecente(MappaRecente.MIA, it.id, it.nome, immagine = it.immagine, totale = it.segnaposti.size) }
        val page = data.recenti.firstOrNull()?.takeIf { api != null }
        item { Heading(if (map == null && page == null) "Da dove cominciare" else "Riprendi da dove eri") }
        item {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionCard(Modifier.weight(1f).fillMaxHeight().tap {
                    when (map?.tipo) {
                        null -> go(GuideTabs.MAPS, "")
                        MappaRecente.MIA -> onPersonalMap(map.id)
                        MappaRecente.WIKI -> map.api?.let { onMap(it, map.id) }
                        else -> uri.openUri(map.id)
                    }
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        MapThumb(map?.immagine, Modifier.fillMaxWidth().height(88.dp))
                        Text(map?.nome ?: "Mappe", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Hint(if (map == null) "Trova o crea una mappa" else if (map.totale > 0) "${data.foundOn(map)} di ${map.totale} trovati" else "Ultima mappa aperta")
                    }
                }
                SectionCard(Modifier.weight(1f).fillMaxHeight().tap { if (page != null && api != null) onPage(api, page) else go(GuideTabs.READ, "") }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(Modifier.fillMaxWidth().height(88.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) { Text("📖", fontSize = 30.sp) }
                        Text(page?.substringBefore('#') ?: "Guida", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        Hint(if (page == null) "Boss, oggetti, missioni…" else "Ultima pagina letta")
                    }
                }
            }
        }
        if (api != null && data.salvate.isNotEmpty()) item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                data.salvate.take(10).forEach { t -> AssistChip(onClick = { onPage(api, t) }, label = { Text("★ $t", maxLines = 1) }) }
            }
        }
        // ---- da fare
        item {
            val todo = data.checklist.filter { !it.fatto }
            SectionCard {
                Column {
                    Text("Prossime cose da fare", fontWeight = FontWeight.Bold)
                    if (todo.isEmpty()) Hint(if (data.checklist.isEmpty()) "La checklist è vuota: aggiungi una voce, o apri un argomento nella Guida e trasformalo in checklist." else "Hai fatto tutto quello che c'era in checklist.", Modifier.padding(top = 4.dp))
                    todo.take(3).forEach { c -> CheckRow(g.id, c, api, onPage) }
                    TextButton({ go(GuideTabs.PROGRESS, SUB_CHECKLIST) }) { Text(if (todo.size > 3) "Tutta la checklist (ne restano ${todo.size})" else "Apri la checklist") }
                }
            }
        }
        // ---- nota
        item {
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val n = data.diario.maxByOrNull { it.quando }
                    Column(Modifier.weight(1f).clickable { go(GuideTabs.PROGRESS, SUB_DIARY) }) {
                        Text("Ultima nota", fontWeight = FontWeight.Bold)
                        Hint(if (n == null) "Segnati dove sei arrivato o cosa ti manca." else n.testo.ifEmpty { "(foto)" }.take(160))
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton({ noting = true }) { Text("+ Nota") }
                }
            }
        }
        item { GoRow("Scheda del gioco", listOfNotNull(g.piattaforma, g.ore?.let { fmtOre(it) + " giocate" }).joinToString(" · "), onOpenGame) }
    }
    if (noting) QuickNoteDialog(g.id) { noting = false }
    if (stopping && mine != null) StopSessionDialog(mine, elapsed) { stopping = false }
}

/** "oggi", "ieri", "3 dic" */
internal fun dayLabel(ms: Long): String {
    val day = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (day) {
        java.time.LocalDate.now() -> "Oggi"
        java.time.LocalDate.now().minusDays(1) -> "Ieri"
        else -> day.format(DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ITALIAN))
    }
}
