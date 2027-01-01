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
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

// Mappe condivise: la raccolta della comunità e i file scambiati tra amici

/** Le mappe della raccolta per questo gioco, da scaricare tra le proprie. */
@Composable
internal fun CommunityMaps(g: Game, data: GuideData, onPersonalMap: (String) -> Unit) {
    val ctx = LocalContext.current
    val guide = (ctx.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<MappeComuni.Voce>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(retry) { failed = false; all = runCatching { guide.mappeComuni(retry > 0) }.onFailure { failed = true }.getOrNull() }
    fun add(key: String, load: suspend () -> MappaComune) {
        if (busy.isNotEmpty()) return
        busy = key; err = null
        scope.launch {
            runCatching { guide.aggiungiComune(g.id, load()) }.onSuccess(onPersonalMap).onFailure { err = "Questa mappa non si può aprire: il file è rovinato o manca la connessione." }
            busy = ""
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) add("file") { withContext(Dispatchers.IO) { MappaComune.leggi(ctx.contentResolver.openInputStream(u)!!.bufferedReader().use { it.readText() }) ?: error("non è una mappa") } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val l = all
        if (failed) { Hint("La raccolta non risponde: controlla la connessione."); OutlinedButton({ retry++ }) { Text("Riprova") } }
        else if (l == null) Loading("Guardo nella raccolta…")
        else {
            val mine = MappeComuni.per(l, listOfNotNull(g.titolo, data.titoloEn))
            if (mine.isEmpty()) Hint("Nella raccolta non ci sono ancora mappe di questo gioco. Aprine una tua e tocca \"Condividi\" per essere il primo.")
            mine.forEach { v -> GoRow(v.nome, if (busy == v.url) "Scarico…" else "Della comunità · tocca per aggiungerla alle tue") { add(v.url) { withContext(Dispatchers.IO) { guide.comuni.scarica(v) } } } }
        }
        err?.let { Text(it, color = LocalPalette.current.danger, fontSize = 13.sp) }
        OutlinedButton({ file.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text(if (busy == "file") "Apro…" else "Apri una mappa ricevuta") }
    }
}

/** "Condividi" una mappa propria: mandare il file a qualcuno, oppure proporla per la raccolta pubblica. */
@Composable
internal fun ShareMapDialog(gameId: String, pm: PersonalMap, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as BacklogApp
    val guide = app.guide
    val scope = rememberCoroutineScope()
    val games by app.repo.games.collectAsState(initial = emptyList())
    val data by guide.data(gameId).collectAsState()
    val title = data.titoloEn ?: games.firstOrNull { it.id == gameId }?.titolo.orEmpty()
    val no = MappaComune.vietata(pm)
    val fromWiki = pm.fonte.startsWith("http")
    var author by rememberSaveable { mutableStateOf(app.repo.autoreMappe) }
    var note by rememberSaveable { mutableStateOf("") }
    var own by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val ok = no == null && (own || fromWiki) && title.isNotEmpty() && !busy
    suspend fun file(): java.io.File { app.repo.autoreMappe = author; return guide.fileMappa(gameId, title, pm, author, note) }
    var saved by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) scope.launch {
            busy = true
            runCatching { val f = file(); withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(u, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } } }; saved = f.name }.onFailure { err = "Non riesco a salvare il file." }
            busy = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Condividi la mappa") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (no != null) Text(no)
                else if (saved != null) {
                    Text("File salvato. Ora si apre GitHub: entra con il tuo account, trascina o scegli il file e conferma in fondo alla pagina.")
                    Button({ runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(guide.comuni.paginaCarica)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, Modifier.fillMaxWidth()) { Text("Apri GitHub") }
                } else {
                    Hint((if (pm.segnaposti.size == 1) "1 segnaposto" else "${pm.segnaposti.size} segnaposti") + " di $title")
                    OutlinedTextField(author, { author = it.take(40) }, label = { Text("Firma (facoltativa)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(note, { note = it.take(300) }, label = { Text("Due parole sulla mappa (facoltative)") }, modifier = Modifier.fillMaxWidth())
                    if (!fromWiki) Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { own = !own }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(own, { own = it }); Text("Lo sfondo è un mio screenshot o un mio disegno, non preso da un altro sito.", fontSize = 13.5.sp)
                    }
                    Button({
                        scope.launch {
                            busy = true; err = null
                            runCatching {
                                val f = file(); val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                                val i = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                i.clipData = ClipData.newRawUri("", u)
                                ctx.startActivity(Intent.createChooser(i, "Manda la mappa"))
                            }.onFailure { err = "Non riesco a preparare il file." }
                            busy = false
                        }
                    }, Modifier.fillMaxWidth(), enabled = ok) { Text("Mandala a qualcuno") }
                    OutlinedButton({ save.launch("${fold(title).replace(' ', '-')}~${fold(pm.nome).replace(' ', '-').ifEmpty { "mappa" }}.json") }, Modifier.fillMaxWidth(), enabled = ok) { Text("Mettila nella raccolta pubblica") }
                    Hint("Nella raccolta la vedono tutti, con la firma e le note che hai scritto. Serve un account GitHub gratuito.")
                }
                err?.let { Text(it, color = LocalPalette.current.danger) }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Chiudi") } },
    )
}
