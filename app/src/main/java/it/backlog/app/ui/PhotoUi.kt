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
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import it.backlog.app.data.Lettore

/** Scattare o scegliere una foto: lo stesso per tutte le schermate che leggono il testo. */
private class Scatto(val camera: () -> Unit, val gallery: () -> Unit)

@Composable
private fun rememberScatto(onPhoto: (Uri) -> Unit): Scatto {
    val ctx = LocalContext.current
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val cam = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> shot?.let { if (ok) onPhoto(Uri.parse(it)) } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) onPhoto(u) }
    return Scatto(
        camera = {
            val dir = java.io.File(ctx.cacheDir, "foto").apply { mkdirs() }
            dir.listFiles()?.filter { it.name.startsWith("leggi") }?.forEach { it.delete() }
            val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", java.io.File(dir, "leggi-${System.currentTimeMillis()}.jpg"))
            shot = u.toString()
            runCatching { cam.launch(u) }.onFailure { android.widget.Toast.makeText(ctx, "Non trovo una fotocamera: scegli una foto dalla galleria.", android.widget.Toast.LENGTH_LONG).show() }
        },
        gallery = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
    )
}

@Composable
private fun ScattoButtons(s: Scatto, again: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Button(s.camera, Modifier.weight(1f)) { Icon(Icone.Foto, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if (again) "Scatta ancora" else "Scatta") }
    FilledTonalButton(s.gallery, Modifier.weight(1f)) { Text("Dalla galleria") }
}

/** "Inquadra": una foto dello schermo del gioco, e si aprono le pagine di quello che c'è scritto. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InquadraScreen(gameId: String, onBack: () -> Unit, onPage: (String, String) -> Unit, onSearch: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as BacklogApp
    val games by app.repo.games.collectAsState(initial = null)
    val g = games?.firstOrNull { it.id == gameId }
    val data by app.guide.data(gameId).collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<RigaFoto>?>(null) }
    var hits by remember { mutableStateOf<List<Foto.Trovato>>(emptyList()) }
    var err by remember { mutableStateOf<String?>(null) }
    fun read(u: Uri) {
        val game = g ?: return
        scope.launch {
            err = null; hits = emptyList(); lines = null; busy = "Leggo le scritte…"
            val l = runCatching { Lettore.leggi(ctx, u).flatten() }.getOrNull()
            if (l == null) { err = "Non riesco a leggere questa foto."; busy = ""; return@launch }
            lines = l; busy = "Cerco nella guida…"
            hits = runCatching { app.guide.riconosci(game, l) }.getOrDefault(emptyList())
            busy = ""
        }
    }
    val scatto = rememberScatto(::read)
    Scaffold(topBar = { TopAppBar(title = { Text("Inquadra lo schermo") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Fotografa la TV o la console mentre si legge il nome di un boss, di un oggetto o di un posto: ti apro la sua pagina.")
                    ScattoButtons(scatto, lines != null)
                    if (lines == null && busy.isEmpty()) Hint("Il testo viene letto sul telefono: la foto non viene mandata da nessuna parte. Se giochi in italiano cerco anche nella versione italiana della wiki, quando c'è.")
                }
            }
            if (busy.isNotEmpty()) item(key = "busy") { Loading(busy) }
            err?.let { m -> item(key = "err") { Text(m, color = LocalPalette.current.danger) } }
            val api = data.wikiApi
            if (hits.isNotEmpty() && api != null) {
                item(key = "h") { Heading("Ho trovato") }
                items(hits, key = { "p" + it.nome }) { h -> PageRow(h.nome, if (fold(h.letto) == fold(h.nome)) null else "Letto: " + h.letto) { onPage(h.api ?: api, h.nome) } }
            }
            val l = lines
            if (l != null && busy.isEmpty()) {
                val words = Foto.frasi(l, 14)
                if (hits.isEmpty()) item(key = "no") {
                    Text(if (l.isEmpty()) "Non c'è nessuna scritta leggibile. Avvicinati, tieni fermo il telefono ed evita i riflessi." else if (api == null) "Questo gioco non ha ancora una wiki: sceglila in Fonti." else "Nessuna pagina con questi nomi. Tocca una scritta per cercarla tu.")
                }
                if (words.isNotEmpty() && api != null) item(key = "w") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Hint(if (hits.isEmpty()) "Scritte lette" else "Non è quello? Tocca una scritta per cercarla")
                        @OptIn(ExperimentalLayoutApi::class)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { words.forEach { w -> AssistChip({ onSearch(w) }, label = { Text(w, maxLines = 1, overflow = TextOverflow.Ellipsis) }) } }
                    }
                }
            }
        }
    }
}

/** "Aggiungi da una foto": lo scaffale o la schermata della libreria diventano un elenco di giochi da confermare. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FotoGiochiScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val games by vm.games.collectAsState()
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<List<Foto.Riconosciuto>>(emptyList()) }
    var off by remember { mutableStateOf(setOf<String>()) }
    var read by remember { mutableStateOf(false) }
    var plat by rememberSaveable { mutableStateOf("Switch") }
    var physical by rememberSaveable { mutableStateOf(true) }
    val have = remember(games) { games.orEmpty().filter { !it.wl }.map { titleKey(it.titolo) }.toSet() }
    fun key(r: Foto.Riconosciuto) = titleKey(r.hit.titolo)
    fun load(u: Uri) {
        scope.launch {
            busy = true; err = null
            try {
                val all = Lettore.leggi(ctx, u, girata = true)
                val cat = vm.repo.catalog()
                val r = withContext(Dispatchers.Default) { val find = vm.perFoto(cat, plat); all.flatMap { l -> Foto.giochi(l, find) } }
                // più foto si sommano
                val new = r.sortedByDescending { it.sicuro }.distinctBy(::key).filter { n -> found.none { key(it) == key(n) } }
                found = found + new; off = off + new.filter { !it.sicuro || key(it) in have }.map(::key)
                read = true
            } catch (e: Exception) { err = "Non riesco a leggere questa foto." }
            busy = false
        }
    }
    val scatto = rememberScatto(::load)
    val picked = found.filter { key(it) !in off }
    Scaffold(
        topBar = { TopAppBar(title = { Text("Aggiungi da una foto") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } }) },
        bottomBar = {
            AnimatedVisibility(picked.isNotEmpty(), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Button({ vm.addMany(picked.map { it.hit }, plat, if (physical) "Fisico" else "Digitale"); onBack() }, Modifier.navigationBarsPadding().fillMaxWidth().padding(16.dp)) { Text(if (picked.size == 1) "Aggiungi 1 gioco" else "Aggiungi ${picked.size} giochi") }
                }
            }
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Fotografa lo scaffale con i dorsi ben leggibili, oppure usa uno screenshot della tua libreria. Riconosco i titoli e tu confermi.")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Switch", "Switch 2", "PC", "Steam Deck").forEach { p -> FilterChip(plat == p, { plat = p }, label = { Text(p) }) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { FilterChip(physical, { physical = true }, label = { Text("In scatola") }); FilterChip(!physical, { physical = false }, label = { Text("Digitali") }) }
                    ScattoButtons(scatto, read)
                    if (!read && !busy) Hint("Il testo viene letto sul telefono: la foto non viene mandata da nessuna parte.")
                }
            }
            if (busy) item(key = "busy") { Loading("Leggo i titoli…") }
            err?.let { m -> item(key = "err") { Text(m, color = LocalPalette.current.danger) } }
            if (read && found.isEmpty() && !busy) item(key = "no") { Text("Non ho riconosciuto nessun gioco. Prova più da vicino, pochi giochi alla volta e senza riflessi.") }
            if (found.isNotEmpty()) item(key = "h") { Column { Heading("${found.size} giochi riconosciuti"); Hint("Quelli letti male o che hai già sono spenti: controllali prima di aggiungere.") } }
            items(found, key = { key(it) }) { r ->
                val k = key(r); val on = k !in off
                SectionCard(Modifier.animateItem().tap { off = if (on) off + k else off - k }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(r.hit.titolo, r.hit.img.ifEmpty { null }, plat, Modifier.width(48.dp).alpha(if (on) 1f else .5f), small = true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.hit.titolo, fontWeight = FontWeight.Bold)
                            Hint(if (k in have) "Ce l'hai già" else if (!r.sicuro) "Letto: " + r.letto else listOfNotNull(r.hit.anno?.toString(), r.hit.editore.ifEmpty { null }).joinToString(" · "))
                        }
                        Checkbox(on, { off = if (on) off + k else off - k })
                    }
                }
            }
        }
    }
}
