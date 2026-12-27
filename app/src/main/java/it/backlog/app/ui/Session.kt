package it.backlog.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import it.backlog.app.BacklogApp
import it.backlog.app.data.MapImages
import it.backlog.core.PlayTime
import it.backlog.core.SessioneAttiva
import it.backlog.core.VoceDiario
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/** Tiene lo schermo acceso finché il componente è visibile. */
@Composable
fun KeepScreenOn(on: Boolean = true) {
    val v = LocalView.current
    DisposableEffect(on) {
        v.keepScreenOn = on
        onDispose { v.keepScreenOn = false }
    }
}

/** Millisecondi trascorsi della sessione, aggiornati ogni secondo. */
@Composable
fun rememberElapsed(a: SessioneAttiva?): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(a) { while (a != null && !a.inPausa) { now = System.currentTimeMillis(); delay(1000) } ; now = System.currentTimeMillis() }
    return a?.elapsedMs(now) ?: 0
}

/**
 * Barra della sessione in corso: titolo, cronometro, Pausa/Riprendi e Fine. Compare solo se c'è una sessione.
 */
@Composable
fun SessionBar(onOpen: (() -> Unit)? = null) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val a by app.sessions.active.collectAsState()
    val s = a ?: return
    val elapsed = rememberElapsed(s)
    var stopping by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primary).clickable(enabled = onOpen != null) { onOpen?.invoke() }
            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (s.inPausa) Color(0xFFE3A008) else Color(0xFF62D69D)))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(s.titolo, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text((if (s.inPausa) "In pausa · " else "") + PlayTime.clock(elapsed), color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f), fontSize = 12.sp)
        }
        TextButton({ app.sessions.toggle() }) { Text(if (s.inPausa) "Riprendi" else "Pausa", color = MaterialTheme.colorScheme.onPrimary) }
        TextButton({ stopping = true }) { Text("Fine", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
    }
    if (stopping) StopSessionDialog(s, elapsed) { stopping = false }
}

@Composable
fun StopSessionDialog(s: SessioneAttiva, elapsed: Long, onDone: () -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    var confirmCancel by remember { mutableStateOf(false) }
    val min = (elapsed / 60_000).toInt()
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Fine sessione") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${s.titolo}: ${PlayTime.fmt(maxOf(min, 0))}" + if (min < 1) " (meno di un minuto: non verrà salvata)" else ". Le aggiungo alle ore giocate.")
                OutlinedTextField(note, { note = it }, label = { Text("Cosa hai fatto? (facoltativo)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (confirmCancel) Text("Sicuro? La sessione verrà scartata senza salvare le ore.", color = LocalPalette.current.danger, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton({ scope.launch { app.sessions.stop(note) }; onDone() }) { Text("Salva sessione") } },
        dismissButton = {
            TextButton({ if (confirmCancel) { app.sessions.cancel(); onDone() } else confirmCancel = true }) {
                Text(if (confirmCancel) "Scarta" else "Scarta sessione", color = LocalPalette.current.danger)
            }
        },
    )
}

/** Nota veloce nel diario del gioco, con foto facoltativa (galleria o fotocamera). */
@Composable
fun QuickNoteDialog(gameId: String, page: String? = null, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val id = remember { "n" + UUID.randomUUID().toString().take(10) }
    fun take(u: android.net.Uri) { busy = true; scope.launch { photo = runCatching { MapImages.fromUri(ctx, u, "nota-$id") }.getOrNull(); busy = false } }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) take(u) }
    var camUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = camUri; if (ok && u != null) take(u) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Nota nel diario") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it }, placeholder = { Text("Es. il boss del castello resiste al fuoco") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                photo?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(8.dp))) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy) { Text("Foto") }
                    OutlinedButton({
                        val f = java.io.File(ctx.cacheDir, "foto").apply { mkdirs() }.resolve("nota.jpg")
                        val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                        camUri = u; camera.launch(u)
                    }, enabled = !busy) { Text("Scatta") }
                }
                page?.let { Text("Collegata alla pagina: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = {
            TextButton({
                val v = VoceDiario(id, System.currentTimeMillis(), text.trim(), photo, page)
                scope.launch { app.guide.update(gameId) { it.copy(diario = listOf(v) + it.diario) } }
                onDone()
            }, enabled = (text.isNotBlank() || photo != null) && !busy) { Text("Salva") }
        },
        dismissButton = { TextButton(onDone) { Text("Annulla") } },
    )
}
