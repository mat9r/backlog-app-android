package it.backlog.app.ui

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.app.MainViewModel
import it.backlog.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import it.backlog.app.data.GuideRepo

// Guida di un gioco: il percorso, tappa per tappa

internal const val SUB_PATH = "percorso"

/** In "Adesso": la tappa a cui si è, con il tasto per dirla fatta. */
@Composable
internal fun PathCard(g: Game, data: GuideData, onOpen: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    val p = data.percorso
    if (p == null) {
        if (data.wikiApi != null) GoRow("Percorso guidato", "Dove andare adesso e cosa non perdere, una tappa alla volta", onOpen)
        return
    }
    val now = p.attuale
    SectionCard(Modifier.tap(onClick = onOpen)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Text(if (now == null) "Percorso finito" else "Sei qui", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f)); Hint("${p.fatte} di ${p.tappe.size}") }
            AnimatedContent(now, transitionSpec = { (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 4 } + fadeOut()) }, label = "tappa") { t ->
                Column {
                    Text(t?.titolo ?: "Hai fatto tutte le tappe.", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    val next = p.tappe.dropWhile { it.id != t?.id }.drop(1).firstOrNull { !it.fatto }
                    if (next != null) Hint("Poi: ${next.titolo}")
                }
            }
            Bar(if (p.tappe.isEmpty()) 0f else p.fatte / p.tappe.size.toFloat())
            if (now != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ scope.launch { guide.segna(g.id, now.pagina ?: now.titolo, true) } }) { Text("Fatta") }
                TextButton(onOpen) { Text("Cosa non perdere") }
            }
        }
    }
}

@Composable
internal fun PathPage(g: Game, data: GuideData, onPage: (String, String) -> Unit, onSpot: (GuideRepo.SuMappa) -> Unit) {
    val p = data.percorso
    var choosing by rememberSaveable { mutableStateOf(false) }
    if (p == null || choosing) PathChooser(g, data, canCancel = p != null) { choosing = false } else PathSteps(g, data, p, onPage, onSpot) { choosing = true }
}

/** Quale percorso seguire: le soluzioni e gli elenchi di missioni delle wiki, oppure uno proprio. */
@Composable
private fun PathChooser(g: Game, data: GuideData, canCancel: Boolean, onDone: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<List<GuideRepo.PercorsoTrovato>?>(null) }
    var lists by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) } // elenchi della wiki da cui partire: (titolo, argomento)
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(data.wikiApi, retry) {
        found = null; failed = false
        found = runCatching { guide.percorsi(g) }.onFailure { failed = true }.getOrDefault(emptyList())
        val api = data.wikiApi
        if (api != null) lists = runCatching { guide.wikiHome(api, g).cards.filter { c -> c.topic?.key in setOf("boss", "luoghi", "missioni") || Percorsi.tipo(c.title) != null }.map { it.title to (it.topic?.label ?: it.title) } }.getOrDefault(emptyList()).distinctBy { it.second }.take(5)
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Quale percorso seguo?", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Hint("Ti dico a che tappa sei, qual è la prossima e cosa non perdere. I titoli delle tappe più avanti restano coperti.")
            }
        }
        val l = found
        if (l == null) item { Loading("Cerco una soluzione nelle wiki del gioco…") }
        else {
            itemsIndexedSafe(l) { i, t ->
                SectionCard(Modifier.appear(i).tap { scope.launch { guide.scegliPercorso(g.id, t); onDone() } }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(t.p.titolo.substringAfterLast(':'), fontWeight = FontWeight.Bold)
                            Hint("${t.p.tipo.label} · ${t.p.tappe.size} tappe · ${t.wiki}")
                            Hint(if (t.p.ordinato) "Comincia da: " + t.p.tappe.take(2).joinToString(", ") { it.titolo } else "Le missioni ci sono, l'ordine no: lo sistemi tu")
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (l.isEmpty()) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (failed) "Le wiki non rispondono: controlla la connessione." else "Le wiki di questo gioco non hanno una soluzione o un elenco di missioni in ordine. L'ordine lo decidi tu: parti da un loro elenco, oppure da zero.")
                    if (failed) OutlinedButton({ retry++ }) { Text("Riprova") }
                }
            }
            if (lists.isNotEmpty()) {
                item { Heading("Parti da un elenco della wiki", Modifier.padding(top = 6.dp)) }
                items(lists, key = { "e" + it.first }) { (card, label) ->
                    GoRow(label, if (busy == card) "Carico…" else "Non è in ordine: sposti tu le tappe") {
                        if (busy.isEmpty()) scope.launch {
                            busy = card
                            val api = data.wikiApi
                            val names = if (api == null) emptyList() else runCatching { guide.indexMembers(g.id, api, card).let { s -> s.mine + s.general }.filter { !it.isCategory }.map { it.title } }.getOrDefault(emptyList())
                            if (names.size >= 2) { guide.update(g.id) { d -> d.copy(percorso = Percorso(label, names.take(Percorsi.MAX).map { Tappa("t" + Integer.toHexString(fold(it).hashCode()), it, it) }, api, null, spoiler = true)) }; onDone() }
                            busy = ""
                        }
                    }
                }
            }
            item { GoRow("Scrivo io le tappe", "Un percorso vuoto, tutto tuo") { scope.launch { guide.update(g.id) { d -> d.copy(percorso = Percorso("Il mio percorso", spoiler = true)) }; onDone() } } }
        }
        if (canCancel) item { TextButton(onDone) { Text("Annulla") } }
    }
}

private fun <T> androidx.compose.foundation.lazy.LazyListScope.itemsIndexedSafe(l: List<T>, content: @Composable (Int, T) -> Unit) = items(l.size) { content(it, l[it]) }

@Composable
private fun PathSteps(g: Game, data: GuideData, p: Percorso, onPage: (String, String) -> Unit, onSpot: (GuideRepo.SuMappa) -> Unit, onChange: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf(p.tappe.isEmpty()) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var adding by remember { mutableStateOf("") }
    fun edit(f: (Percorso) -> Percorso) { scope.launch { guide.update(g.id) { d -> d.copy(percorso = d.percorso?.let(f)) } } }
    fun mark(t: Tappa, v: Boolean) { scope.launch { guide.segna(g.id, t.pagina ?: t.titolo, v) } }
    val now = p.attuale
    val done = p.tappe.filter { it.fatto }
    // le tappe fatte si tolgono di mezzo, tranne l'ultima
    val shown = if (showDone || editing) p.tappe else p.tappe.filter { !it.fatto || it.id == done.lastOrNull()?.id }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "testa") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text(p.nome, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f)); Text("${p.fatte}/${p.tappe.size}", fontWeight = FontWeight.Bold) }
                Bar(if (p.tappe.isEmpty()) 0f else p.fatte / p.tappe.size.toFloat(), height = 8.dp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(p.spoiler, { edit { it.copy(spoiler = !it.spoiler) } }, label = { Text("Mostra i titoli") })
                    if (done.size > 1) FilterChip(showDone, { showDone = !showDone }, label = { Text("Tappe fatte") })
                    FilterChip(editing, { editing = !editing }, label = { Text("Riordina") })
                    AssistChip(onChange, label = { Text("Cambia percorso") })
                }
            }
        }
        var section = ""
        shown.forEach { t ->
            if (t.sezione.isNotEmpty() && t.sezione != section && p.visibile(t)) { section = t.sezione; item(key = "s" + t.id) { Hint(t.sezione, Modifier.padding(top = 6.dp).animateItem()) } }
            item(key = t.id) {
                val current = t.id == now?.id
                val visible = p.visibile(t)
                val bg by animateColorAsState(if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, label = "tappa")
                Column(
                    Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, if (current) Color.Transparent else MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                        .clickable(enabled = !current) { open = if (open == t.id) null else t.id }.animateContentSize().padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(t.fatto, { mark(t, it) })
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            if (current) Text("Sei qui", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(
                                if (visible) t.titolo else "Tappa ${p.tappe.indexOf(t) + 1}", fontWeight = if (current) FontWeight.Bold else FontWeight.SemiBold, fontSize = if (current) 19.sp else 15.sp,
                                color = if (visible && !t.fatto) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant, textDecoration = if (t.fatto) TextDecoration.LineThrough else null,
                            )
                            if (!visible && open == t.id) TextButton({ edit { it.copy(spoiler = true) } }, contentPadding = PaddingValues(0.dp)) { Text("Mostra tutti i titoli") }
                        }
                        if (editing) {
                            val i = p.tappe.indexOfFirst { it.id == t.id }
                            fun move(by: Int) = edit { q -> val k = q.tappe.indexOfFirst { it.id == t.id }; if (k + by !in q.tappe.indices) q else q.copy(tappe = q.tappe.toMutableList().apply { add(k + by, removeAt(k)) }) }
                            IconButton({ move(-1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Sposta su") }
                            IconButton({ move(1) }, enabled = i < p.tappe.lastIndex) { Icon(Icons.Filled.KeyboardArrowDown, "Sposta giù") }
                            IconButton({ edit { q -> q.copy(tappe = q.tappe.filter { it.id != t.id }) } }) { Icon(Icons.Filled.Clear, "Togli la tappa") }
                        }
                    }
                    if (!editing && visible && (current || open == t.id)) StepDetails(g, data, p, t, onPage, onSpot) { mark(t, true) }
                }
            }
        }
        if (now == null && p.tappe.isNotEmpty()) item(key = "fine") { Text("Hai finito tutte le tappe!", fontWeight = FontWeight.Bold, modifier = Modifier.padding(8.dp)) }
        item(key = "add") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                OutlinedTextField(adding, { adding = it }, placeholder = { Text("Aggiungi una tappa tua") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button({ val t = adding.trim(); adding = ""; edit { it.copy(tappe = it.tappe + Tappa("u" + java.util.UUID.randomUUID().toString().take(8), t)) } }, enabled = adding.isNotBlank()) { Text("+") }
            }
        }
        if (p.api != null) item(key = "fonte") { Hint("Dalla wiki del gioco (licenza della wiki, di solito CC BY-SA).") }
    }
}

/** Cosa c'è in una tappa: poche righe, i punti da non perdere raccolti per tipo (chiusi: i nomi dei boss sono spoiler) e la mappa. */
@Composable
private fun StepDetails(g: Game, data: GuideData, p: Percorso, t: Tappa, onPage: (String, String) -> Unit, onSpot: (GuideRepo.SuMappa) -> Unit, onDone: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    val api = p.api; val page = t.pagina
    var d by remember(t.id) { mutableStateOf<Percorsi.Dettagli?>(null) }
    var failed by remember(t.id) { mutableStateOf(false) }
    var openGroup by rememberSaveable(t.id) { mutableStateOf<String?>(null) }
    var spotMsg by remember(t.id) { mutableStateOf<String?>(null) }
    fun spot(name: String) { scope.launch { spotMsg = "Cerco sulle mappe…"; val s = runCatching { guide.cercaSuMappa(g, name) }.getOrNull(); if (s != null) { spotMsg = null; onSpot(s) } else spotMsg = "Nessuna mappa ha un segnaposto per \"${name.substringAfterLast('#')}\"." } }
    LaunchedEffect(t.id) { if (api != null && page != null) { failed = false; d = runCatching { guide.tappa(g, api, page) }.onFailure { failed = true }.getOrNull() } }
    val have = remember(data.checklist) { data.checklist.filter { it.fatto }.map { fold(it.pagina ?: it.testo) }.toSet() }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val x = d
        if (api != null && page != null) {
            if (x == null) { if (failed) Hint("Non riesco a leggere la pagina: controlla la connessione.") else Loading("Leggo la tappa…") }
            else {
                if (x.intro.isNotBlank()) Text(x.intro, fontSize = 14.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
                x.fatti.forEach { (k, v) -> Fact(k, v) }
                if (x.gruppi.isNotEmpty()) Text("Prima di andare avanti", fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                x.gruppi.forEach { (topic, names) ->
                    val got = names.count { fold(it) in have }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { openGroup = if (openGroup == topic.key) null else topic.key }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${topic.emoji}  ${topic.label}", modifier = Modifier.weight(1f)); Hint("$got/${names.size}")
                        Icon(if (openGroup == topic.key) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (openGroup == topic.key) names.forEach { n ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(fold(n) in have, { v -> scope.launch { guide.segna(g.id, n, v, topic.label) } })
                            Text(n, Modifier.weight(1f).clickable { onPage(api, n) }, color = MaterialTheme.colorScheme.primary)
                            IconButton({ spot(n) }) { Icon(Icons.Filled.Place, "Mostra $n sulla mappa", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
        spotMsg?.let { Hint(it) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!t.fatto) Button(onDone) { Text("Fatta, avanti") }
            if (api != null && page != null) { FilledTonalButton({ onPage(api, page) }) { Text("Leggi") }; if ('#' !in page) TextButton({ spot(page) }) { Text("Sulla mappa") } }
        }
    }
}
