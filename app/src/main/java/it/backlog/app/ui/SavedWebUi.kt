package it.backlog.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.core.SavedWeb
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume

/**
 * Elenco di pagine salvate dal browser interno: titolo, immagini delle zone salvate, elimina.
 * [onPins]: usa un'immagine salvata come mappa propria, su cui mettere i segnaposti.
 */
@Composable
fun SavedWebList(pages: List<SavedWeb>, onPins: ((SavedWeb, String) -> Unit)? = null, onDelete: (SavedWeb) -> Unit) {
    val uri = LocalUriHandler.current
    pages.forEach { w ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Column(Modifier.clickable { uri.openUri("file://" + w.main) }.padding(vertical = 4.dp)) {
                    Text(w.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(w.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (w.images.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    w.images.forEachIndexed { i, f ->
                        AssistChip({ uri.openUri("file://$f") }, label = { Text(if (w.images.size == 1) "Immagine" else "Immagine ${w.images.size - i}") })
                    }
                    if (onPins != null) Box {
                        var pick by remember { mutableStateOf(false) }
                        AssistChip({ if (w.images.size == 1) onPins(w, w.images[0]) else pick = true }, label = { Text("+ Segnaposti") })
                        DropdownMenu(pick, { pick = false }) {
                            w.images.forEachIndexed { i, f -> DropdownMenuItem(text = { Text("Su Immagine ${w.images.size - i}") }, onClick = { pick = false; onPins(w, f) }) }
                        }
                    }
                    if (w.file.isNotEmpty()) AssistChip({ uri.openUri("file://" + w.file) }, label = { Text("Pagina") })
                }
            }
            IconButton({ onDelete(w) }) { Icon(Icons.Filled.Clear, "Elimina") }
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

/** Fotografa quello che si vede nella pagina, mappe disegnate dalla scheda grafica comprese. -> true se riuscito */
suspend fun savePicture(view: View, file: File): Boolean {
    val win = view.context.activity()?.window ?: return false
    if (view.width <= 0 || view.height <= 0) return false
    val at = IntArray(2).also { view.getLocationInWindow(it) }
    val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
    val ok = suspendCancellableCoroutine<Boolean> { c ->
        runCatching {
            PixelCopy.request(win, Rect(at[0], at[1], at[0] + view.width, at[1] + view.height), bmp, { r -> if (c.isActive) c.resume(r == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
        }.onFailure { if (c.isActive) c.resume(false) }
    }
    return ok && runCatching { file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) } }.getOrDefault(false)
}
