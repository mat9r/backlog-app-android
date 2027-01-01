package it.backlog.app.ui

import it.backlog.core.segna
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.core.GameFilter
import it.backlog.core.MediaWiki
import it.backlog.core.fold
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cerca nella guida del gioco, tutto insieme: checklist, diario, segnaposti delle mappe personali,
 * pagine salvate sul telefono e, se c'è rete, la wiki.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideSearchScreen(gameId: String, query: String = "", onBack: () -> Unit, onPage: (String, String) -> Unit, onPersonalMap: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val data by guide.data(gameId).collectAsState()
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf(query) }
    var online by remember { mutableStateOf<GameFilter.Split<MediaWiki.SearchHit>?>(null) }
    var saved by remember { mutableStateOf<List<String>>(emptyList()) }
    var otherHits by remember(q) { mutableStateOf(false) }
    var onlineBusy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (query.isEmpty()) runCatching { focus.requestFocus() } }
    val api = data.wikiApi
    val fq = fold(q)
    LaunchedEffect(q, api) {
        online = null; saved = emptyList()
        if (api == null || q.trim().length < 2) return@LaunchedEffect
        delay(450); onlineBusy = true
        saved = guide.searchOffline(api, gameId, q.trim(), 20)
        online = runCatching { guide.search(api, gameId, q.trim()) }.getOrNull()
        onlineBusy = false
    }
    fun has(s: String?) = fq.length >= 2 && s != null && fold(s).contains(fq)
    val checks = data.checklist.filter { has(it.testo) }
    val notes = data.diario.filter { has(it.testo) || has(it.pagina) }
    val sessNotes = data.sessioni.filter { has(it.nota) }
    val markers = data.mappe.flatMap { pm -> pm.segnaposti.filter { has(it.title) || has(it.description) }.map { pm to it } }
    val pages = (data.salvate + data.recenti).distinct().filter { has(it) }
    val offlinePages = saved.filter { it !in pages }

    Scaffold(topBar = {
        Column {
            TopAppBar(title = { Text("Cerca nella guida") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } })
            OutlinedTextField(
                q, { q = it }, placeholder = { Text("Boss, oggetto, nota, segnaposto…") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
            )
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (fq.length < 2) { item { Hint("Scrivi almeno due lettere. Cerco nella checklist, nel diario, nelle tue mappe, nelle pagine salvate e nella wiki.") }; return@LazyColumn }
            fun header(t: String, n: Int) = item(key = "h$t") { Text("$t · $n", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            if (checks.isNotEmpty()) {
                header("Checklist", checks.size)
                items(checks, key = { "c" + it.id }) { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(c.fatto, { v -> scope.launch { guide.update(gameId) { d -> d.copy(checklist = d.checklist.map { if (it.id == c.id) it.copy(fatto = v) else it }).segna(c.pagina ?: c.testo, v) } } })
                        val pg = c.pagina
                        Column(Modifier.weight(1f).then(if (pg != null && api != null) Modifier.clickable { onPage(api, pg) } else Modifier)) {
                            Text(c.testo)
                            c.gruppo?.let { Text(it, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            if (notes.isNotEmpty() || sessNotes.isNotEmpty()) {
                header("Diario", notes.size + sessNotes.size)
                items(notes, key = { "n" + it.id }) { n ->
                    val pg = n.pagina
                    SectionCard(if (pg != null && api != null) Modifier.clickable { onPage(api, pg) } else Modifier) {
                        Column { Text(n.testo.ifEmpty { "(foto)" }, maxLines = 4, overflow = TextOverflow.Ellipsis); pg?.let { Text("Pagina: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) } }
                    }
                }
                items(sessNotes, key = { "s" + it.inizio }) { s -> SectionCard { Text("▶ " + s.nota, maxLines = 3, overflow = TextOverflow.Ellipsis) } }
            }
            if (markers.isNotEmpty()) {
                header("Segnaposti delle tue mappe", markers.size)
                items(markers, key = { "m" + it.first.id + it.second.id }) { (pm, mk) ->
                    PageRowSimple(mk.title, pm.nome + if (mk.description.isNotEmpty()) " · " + mk.description else "") { onPersonalMap(pm.id) }
                }
            }
            if (api != null && (pages.isNotEmpty() || offlinePages.isNotEmpty())) {
                header("Pagine salvate e recenti", pages.size + offlinePages.size)
                items(pages + offlinePages, key = { "p$it" }) { t -> PageRowSimple(t, if (t in data.salvate) "★ salvata" else if (t in offlinePages) "sul telefono" else "aperta di recente") { onPage(api, t) } }
            }
            if (api != null) {
                val o = online
                header("Wiki", o?.shown?.size ?: 0)
                when {
                    onlineBusy -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Hint("Cerco nella wiki…") } }
                    o == null -> item { Hint("Wiki non raggiungibile: risultati solo da quello che c'è sul telefono.") }
                    o.all.isEmpty() -> item { Hint("Nessun risultato nella wiki.") }
                    else -> {
                        items(o.mine, key = { "w" + it.title }) { h -> PageRowSimple(h.title, h.snippet) { onPage(api, h.title) } }
                        if (o.general.isNotEmpty()) item { GeneralHeader() }
                        items(o.general, key = { "w" + it.title }) { h -> PageRowSimple(h.title, h.snippet) { onPage(api, h.title) } }
                        if (o.others.isNotEmpty()) item { OthersToggle(o.others.size, otherHits) { otherHits = !otherHits } }
                        if (otherHits) items(o.others, key = { "w" + it.title }) { h -> PageRowSimple(h.title, h.snippet) { onPage(api, h.title) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageRowSimple(title: String, sub: String?, onClick: () -> Unit) {
    SectionCard(Modifier.tap(onClick = onClick)) {
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            sub?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
