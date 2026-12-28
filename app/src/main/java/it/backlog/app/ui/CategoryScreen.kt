package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import it.backlog.core.GameFilter
import it.backlog.core.MediaWiki
import kotlinx.coroutines.launch

/**
 * Tutte le pagine di una categoria della wiki (es. "Bosses"), con le miniature.
 * Ogni pagina si apre nel lettore; con + la si mette in checklist, oppure si importa l'intera categoria.
 */
/** Davanti al nome di una scheda dell'indice della wiki, per distinguerla da una categoria. */
const val INDEX_CARD = "indice:"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(gameId: String, api: String, name: String, onBack: () -> Unit, onPage: (String) -> Unit, onCategory: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val data by guide.data(gameId).collectAsState()
    val fromIndex = name.startsWith(INDEX_CARD)
    val category = name.removePrefix(INDEX_CARD)
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf(GameFilter.Split<MediaWiki.Member>()) }
    var showOthers by remember { mutableStateOf(false) }
    var cont by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var ended by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    suspend fun more() {
        if (ended) return
        loading = true
        try {
            val (l, next) = if (fromIndex) guide.indexMembers(gameId, api, category) to null else guide.members(gameId, api, category, cont)
            fun List<MediaWiki.Member>.once() = distinctBy { it.title + it.isCategory }
            pages = (pages + l).let { GameFilter.Split(it.mine.once(), it.general.once(), it.others.once()) }
            cont = next; ended = next == null; err = null
        } catch (e: Exception) { err = "La wiki non risponde: controlla la connessione." }
        loading = false
    }
    LaunchedEffect(retry) { more() }
    val inList = data.checklist.mapNotNull { it.pagina?.lowercase() }.toSet()
    fun List<MediaWiki.Member>.pick() = filter { filter.isBlank() || it.title.contains(filter.trim(), true) }
    val mine = pages.mine.pick(); val general = pages.general.pick(); val others = pages.others.pick()
    // in checklist vanno le pagine del gioco; quelle comuni alla serie solo se non c'è altro
    val forList = pages.mine.filter { !it.isCategory }.ifEmpty { pages.general.filter { !it.isCategory } }
    val pagesCount = pages.shown.count { !it.isCategory }

    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text(category, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
            )
            SessionBar()
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(filter, { filter = it }, placeholder = { Text("Filtra (es. un nome)") }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$pagesCount pagine" + if (!ended) "+" else "", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        OutlinedButton({ importing = true }, enabled = forList.isNotEmpty()) { Text("Tutto in checklist") }
                    }
                    msg?.let { Text(it, fontSize = 13.sp, color = LocalPalette.current.done.fg) }
                }
            }
            fun rows(l: List<MediaWiki.Member>) = items(l, key = { (if (it.isCategory) "c:" else "p:") + it.title }) { m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
                        .clickable { if (m.isCategory) onCategory(m.title) else onPage(m.title) }.padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        if (m.thumb != null) AsyncImage(m.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        else Text(if (m.isCategory) "📁" else m.title.take(1).uppercase(), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(m.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (m.isCategory) Text("Categoria", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!m.isCategory) {
                        val has = m.title.lowercase() in inList
                        IconButton({ if (!has) scope.launch { guide.addToChecklist(gameId, listOf(m.title), category); msg = "\"${m.title}\" aggiunto alla checklist" } }) {
                            Icon(if (has) Icons.Filled.Check else Icons.Filled.Add, if (has) "Già in checklist" else "Aggiungi alla checklist",
                                tint = if (has) LocalPalette.current.done.fg else MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            rows(mine)
            if (mine.isNotEmpty() && general.isNotEmpty()) item { GeneralHeader() }
            rows(general)
            if (others.isNotEmpty()) item {
                if (mine.isEmpty() && general.isEmpty() && ended) Text("Qui ci sono solo pagine di altri giochi.", fontSize = 13.sp)
                OthersToggle(others.size, showOthers) { showOthers = !showOthers }
            }
            if (showOthers) rows(others)
            item {
                when {
                    err != null -> Column { Text(err!!, fontSize = 13.sp); TextButton({ retry++ }) { Text("Riprova") } }
                    loading -> Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                    !ended -> LaunchedEffect(pages.all.size, cont) { more() }
                    pages.all.isEmpty() -> Text("Qui non c'è nessuna pagina.", fontSize = 13.sp)
                }
            }
        }
    }
    if (importing) {
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) importing = false },
            title = { Text("Tutto in checklist") },
            text = {
                Text(
                    if (busy) "Leggo tutte le pagine della categoria…"
                    else "Aggiungo alla checklist le pagine di \"$category\" che riguardano questo gioco (raggruppate sotto questo nome). Ognuna resterà collegata alla sua pagina della wiki.",
                )
            },
            confirmButton = {
                TextButton({
                    busy = true
                    scope.launch {
                        // si caricano anche le pagine non ancora mostrate
                        var guard = 0
                        while (!ended && guard++ < 30) more()
                        val n = guide.addToChecklist(gameId, pages.mine.filter { !it.isCategory }.ifEmpty { pages.general.filter { !it.isCategory } }.map { it.title }, category)
                        msg = "Aggiunte $n voci alla checklist (scheda Progressi)"
                        busy = false; importing = false
                    }
                }, enabled = !busy) { Text("Aggiungi") }
            },
            dismissButton = { TextButton({ importing = false }, enabled = !busy) { Text("Annulla") } },
        )
    }
}
