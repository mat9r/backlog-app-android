package it.backlog.app.ui

import it.backlog.app.data.GuideRepo
import it.backlog.core.segna
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import it.backlog.app.BacklogApp
import it.backlog.core.CheckItem
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.PlayTime
import it.backlog.core.Sessione
import it.backlog.core.SteamAchievements
import it.backlog.core.SteamLibrary
import it.backlog.core.VoceDiario
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.launch

// Guida di un gioco: scheda "Progressi"

internal const val SUB_CHECKLIST = "checklist"
internal const val SUB_DIARY = "diario"
private const val SUB_STEAM = "obiettivi"

/** "Progressi": in una pagina checklist, segnaposti trovati, diario e obiettivi Steam; ognuno si apre per intero ([sub]). */
@Composable
internal fun ProgressTab(g: Game, data: GuideData, sub: String, onSub: (String) -> Unit, onPage: (String, String) -> Unit, onSpot: (GuideRepo.SuMappa) -> Unit) {
    BackHandler(enabled = sub.isNotEmpty()) { onSub("") }
    if (sub.isEmpty()) { ProgressHome(g, data, onSub, onPage); return }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, top = 4.dp)) {
            IconButton({ onSub("") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Torna a Progressi") }
            Heading(when (sub) { SUB_PATH -> "Percorso"; SUB_CHECKLIST -> "Checklist"; SUB_DIARY -> "Diario"; else -> "Obiettivi Steam" })
        }
        Box(Modifier.weight(1f)) {
            when (sub) { SUB_PATH -> PathPage(g, data, onPage, onSpot); SUB_CHECKLIST -> ChecklistPage(g, data, onPage); SUB_DIARY -> DiaryPage(g, data); else -> SteamPage(g) }
        }
    }
}

@Composable
private fun ProgressHome(g: Game, data: GuideData, onSub: (String) -> Unit, onPage: (String, String) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var noting by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "path") {
            val p = data.percorso
            if (p == null || data.wikiApi == null && p.tappe.isEmpty()) GoRow("Percorso guidato", "Una tappa alla volta, con quello da non perdere") { onSub(SUB_PATH) }
            else SectionCard(Modifier.tap { onSub(SUB_PATH) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Heading("Percorso"); Hint("${p.fatte} di ${p.tappe.size} tappe" + (p.attuale?.let { " · sei a ${it.titolo}" } ?: ""))
                    Bar(if (p.tappe.isEmpty()) 0f else p.fatte / p.tappe.size.toFloat())
                }
            }
        }
        item(key = "check") {
            val done = data.checklist.count { it.fatto }
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading("Checklist")
                            Hint(if (data.checklist.isEmpty()) "Boss, collezionabili, missioni secondarie…" else "$done di ${data.checklist.size}")
                        }
                        FilledTonalButton({ adding = !adding }) { Text(if (adding) "Chiudi" else "+ Voce") }
                    }
                    if (adding) AddCheck(g.id)
                    if (data.checklist.isNotEmpty()) Bar(done / data.checklist.size.toFloat(), Modifier.fillMaxWidth())
                    data.checklist.filter { !it.fatto }.take(4).forEach { c -> CheckRow(g.id, c, data.wikiApi, onPage) }
                    val groups = data.checklist.filter { it.gruppo != null }.groupBy { it.gruppo }
                    if (groups.isNotEmpty()) Hint(groups.entries.joinToString(" · ") { (n, l) -> "$n ${l.count { it.fatto }}/${l.size}" })
                    if (data.checklist.isNotEmpty()) TextButton({ onSub(SUB_CHECKLIST) }) { Text("Mostra tutta la checklist") }
                    else if (data.wikiApi != null) Hint("Puoi anche importare liste intere: apri un argomento nella Guida e trasformalo in checklist.")
                }
            }
        }
        val found = data.foundByMap()
        if (found.isNotEmpty()) item(key = "found") {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Heading("Trovati sulle mappe")
                    found.forEach { f ->
                        Hint(f.name + ": " + if (f.total > 0) "${f.found} di ${f.total}" else "${f.found}")
                        if (f.total > 0) Bar(f.found / f.total.toFloat(), Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item(key = "diary") {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading("Diario")
                            Hint(if (data.sessioni.isEmpty()) "Sessioni e note, anche con foto" else (if (data.sessioni.size == 1) "1 sessione" else "${data.sessioni.size} sessioni") + " · ${PlayTime.fmt(data.sessioni.sumOf { it.minuti })}")
                        }
                        FilledTonalButton({ noting = true }) { Text("+ Nota") }
                    }
                    val note = data.diario.maxByOrNull { it.quando }
                    if (note != null) Text(dayLabel(note.quando) + ": " + note.testo.ifEmpty { "(foto)" }, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    TextButton({ onSub(SUB_DIARY) }) { Text("Apri il diario") }
                }
            }
        }
        item(key = "steam") {
            if (g.steamId != null) GoRow("Obiettivi Steam", "Quali hai e quali ti mancano") { onSub(SUB_STEAM) }
            else Hint("Gli obiettivi Steam compaiono qui per i giochi PC collegati a Steam.")
        }
    }
    if (noting) QuickNoteDialog(g.id) { noting = false }
}

@Composable
private fun AddCheck(gameId: String) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(text, { text = it }, placeholder = { Text("Aggiungi una voce") }, singleLine = true, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Button({
            val t = text.trim(); text = ""
            scope.launch { app.guide.update(gameId) { d -> d.copy(checklist = d.checklist + CheckItem(UUID.randomUUID().toString().take(8), t)) } }
        }, enabled = text.isNotBlank()) { Text("+") }
    }
}

/** Una voce della checklist: si spunta, e se viene dalla wiki apre la sua pagina. */
@Composable
internal fun CheckRow(gameId: String, c: CheckItem, api: String?, onPage: (String, String) -> Unit, delete: Boolean = false) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(c.fatto, { v -> scope.launch { app.guide.update(gameId) { d -> d.copy(checklist = d.checklist.map { if (it.id == c.id) it.copy(fatto = v) else it }).segna(c.pagina ?: c.testo, v) } } })
        val pg = c.pagina
        Text(
            c.testo, modifier = Modifier.weight(1f).then(if (pg != null && api != null) Modifier.clickable { onPage(api, pg) } else Modifier),
            color = when {
                c.fatto -> MaterialTheme.colorScheme.onSurfaceVariant
                pg != null && api != null -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurface
            },
            textDecoration = if (c.fatto) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
        )
        if (delete) IconButton({ scope.launch { app.guide.update(gameId) { d -> d.copy(checklist = d.checklist.filter { it.id != c.id }) } } }) { Icon(Icons.Filled.Clear, "Elimina") }
    }
}

@Composable
private fun ChecklistPage(g: Game, data: GuideData, onPage: (String, String) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { AddCheck(g.id) }
        // voci tue prima, poi i gruppi importati dalla wiki (Boss, Collezionabili…), ognuno con il suo avanzamento
        val groups = data.checklist.groupBy { it.gruppo }
        groups.entries.sortedBy { it.key != null }.forEach { (group, list) ->
            if (group != null) item(key = "cg$group") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Text("$group · ${list.count { it.fatto }}/${list.size}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    TextButton({ collapsed = if (group in collapsed) collapsed - group else collapsed + group }) { Text(if (group in collapsed) "Mostra" else "Nascondi") }
                    TextButton({ scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.filter { it.gruppo != group }) } } }) { Text("Togli", color = LocalPalette.current.danger) }
                }
                Bar(list.count { it.fatto } / list.size.coerceAtLeast(1).toFloat(), Modifier.fillMaxWidth())
            }
            if (group == null || group !in collapsed) items(list, key = { "c" + it.id }) { c ->
                CheckRow(g.id, c, data.wikiApi, onPage, delete = true)
            }
        }
        if (data.wikiApi != null) item { Hint("Puoi importare intere liste dalla wiki (tutti i boss, i collezionabili…) dalla scheda Guida: apri un argomento e tocca la checklist.") }
    }
}

@Composable
private fun SteamPage(g: Game) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val scope = rememberCoroutineScope()
    var ach by remember { mutableStateOf<List<SteamAchievements.Ach>?>(null) }
    var achErr by remember { mutableStateOf<String?>(null) }
    var achBusy by remember { mutableStateOf(false) }
    var showLocked by remember { mutableStateOf(true) }
    val sid = g.steamId
    fun loadAch(force: Boolean) {
        if (sid == null) return
        achBusy = true; achErr = null
        scope.launch {
            try { ach = guide.achievements(sid, force) } catch (e: SteamLibrary.SteamProblem) { achErr = e.message } catch (e: Exception) { achErr = "Steam non raggiungibile: controlla la connessione" }
            achBusy = false
        }
    }
    LaunchedEffect(sid) { if (sid != null && app.repo.steamKey.isNotEmpty()) loadAch(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val a = ach
                Text("Obiettivi Steam" + if (a != null && a.isNotEmpty()) " · ${a.count { it.unlocked }}/${a.size}" else "", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (sid != null) TextButton({ loadAch(true) }, enabled = !achBusy) { Text(if (achBusy) "Carico…" else "Aggiorna") }
            }
        }
        when {
            sid == null -> item { Hint("Disponibili per i giochi PC collegati a Steam (importati dalla libreria Steam o scelti dal catalogo Steam).") }
            app.repo.steamKey.isEmpty() -> item { Hint("Inserisci chiave e profilo Steam in Impostazioni → Libreria Steam.") }
            achErr != null -> item { Text("⚠ $achErr", color = LocalPalette.current.danger, fontSize = 13.sp) }
            ach?.isEmpty() == true -> item { Hint("Questo gioco non ha obiettivi Steam.") }
            ach != null -> {
                val a = ach!!
                item {
                    val pct = a.count { it.unlocked } * 100 / maxOf(1, a.size)
                    Bar(pct / 100f, Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint("$pct% completato")
                        Spacer(Modifier.weight(1f))
                        TextButton({ showLocked = !showLocked }) { Text(if (showLocked) "Nascondi bloccati" else "Mostra bloccati") }
                    }
                }
                items(a.filter { showLocked || it.unlocked }, key = { "a" + it.id }) { x -> AchRow(x) }
            }
        }
    }
}

@Composable
private fun AchRow(a: SteamAchievements.Ach) {
    val fmt = remember { DateTimeFormatter.ofPattern("d/M/yyyy") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(if (a.unlocked) a.icon else a.iconGray, a.name, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (a.unlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            val desc = if (a.description.isNotEmpty()) a.description else if (a.hidden) "Obiettivo nascosto" else ""
            if (desc.isNotEmpty()) Text(desc, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(
                    if (a.unlocked && a.unlockTime > 0) "sbloccato il " + Instant.ofEpochSecond(a.unlockTime).atZone(ZoneId.systemDefault()).format(fmt) else null,
                    a.globalPct?.let { "%.1f%% dei giocatori".format(java.util.Locale.ITALY, it) },
                ).joinToString(" · "),
                fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Diario del gioco: sessioni cronometrate e note (anche con foto), dalla più recente. */
@Composable
private fun DiaryPage(g: Game, data: GuideData) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    val sess by app.sessions.active.collectAsState()
    var noting by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<String?>(null) }
    val zone = java.time.ZoneId.systemDefault()
    val dayFmt = remember { java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.ITALIAN) }
    val timeFmt = remember { java.time.format.DateTimeFormatter.ofPattern("HH:mm") }
    // voci della cronologia: (quando, sessione o nota)
    val entries = (data.sessioni.map { it.inizio to (it as Any) } + data.diario.map { it.quando to (it as Any) }).sortedByDescending { it.first }
    val byDay = entries.groupBy { java.time.Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate() }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val tot = data.sessioni.sumOf { it.minuti }
            val week = PlayTime.perWeek(data.sessioni, java.time.LocalDate.now(), 1).firstOrNull()?.second ?: 0
            Text(
                if (data.sessioni.isEmpty()) "Nessuna sessione ancora" else "In tutto ${PlayTime.fmt(tot)} in ${if (data.sessioni.size == 1) "1 sessione" else "${data.sessioni.size} sessioni"} · questa settimana ${PlayTime.fmt(week)}",
                fontWeight = FontWeight.SemiBold,
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sess?.gameId != g.id) Button({ app.sessions.start(g) }) { Text("▶ Inizia sessione") }
                OutlinedButton({ noting = true }) { Text("✎ Nuova nota") }
            }
            Hint("Le sessioni aggiungono da sole le ore giocate. Usa le note per segnarti dove sei arrivato, cosa ti manca, strategie per i boss…")
        }
        byDay.forEach { (day, list) ->
            item(key = "d$day") { Text(day.format(dayFmt).replaceFirstChar { c -> c.uppercase() }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { e -> (if (e.second is Sessione) "s" else "n") + e.first }) { (whenMs, e) ->
                val hour = java.time.Instant.ofEpochMilli(whenMs).atZone(zone).toLocalTime().format(timeFmt)
                when (e) {
                    is Sessione -> SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("▶ Sessione · ${PlayTime.fmt(e.minuti)}", fontWeight = FontWeight.SemiBold)
                                Text("dalle $hour" + if (e.fine > 0) " alle " + java.time.Instant.ofEpochMilli(e.fine).atZone(zone).toLocalTime().format(timeFmt) else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (e.nota.isNotEmpty()) Text(e.nota, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                            IconButton({ scope.launch { app.guide.update(g.id) { d -> d.copy(sessioni = d.sessioni - e) } } }) { Icon(Icons.Filled.Clear, "Elimina sessione") }
                        }
                    }
                    is VoceDiario -> SectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("✎ $hour", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                IconButton({ scope.launch { app.guide.update(g.id) { d -> d.copy(diario = d.diario.filter { it.id != e.id }) } } }) { Icon(Icons.Filled.Clear, "Elimina nota") }
                            }
                            if (e.testo.isNotEmpty()) Text(e.testo, fontSize = 15.sp)
                            e.foto?.let { f -> AsyncImage(f, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(8.dp)).clickable { photo = f }) }
                            e.pagina?.let { pg -> Text("Pagina: $pg", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
                        }
                    }
                }
            }
        }
    }
    if (noting) QuickNoteDialog(g.id) { noting = false }
    photo?.let { f ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { photo = null }) {
            AsyncImage(f, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().clickable { photo = null })
        }
    }
}
