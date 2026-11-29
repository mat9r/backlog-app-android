package it.backlog.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import it.backlog.core.Stato

/** Copertina: l'immagine se c'è, altrimenti una copertina "disegnata" col titolo (come nella versione web). */
@Composable
fun Cover(title: String, url: String?, plat: String, modifier: Modifier = Modifier, small: Boolean = false) {
    val shape = RoundedCornerShape(if (small) 6.dp else 9.dp)
    Box(modifier.aspectRatio(1f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (url != null) {
            SubcomposeAsyncImage(
                model = url, contentDescription = "Copertina di $title", contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                error = { GenCover(title, plat, small) }, loading = { GenCover(title, plat, small) },
            )
        } else GenCover(title, plat, small)
    }
}

@Composable
private fun GenCover(title: String, plat: String, small: Boolean) {
    val h = (title.hashCode() and 0x7fffffff) % 360
    val c1 = Color.hsl(h.toFloat(), 0.55f, 0.42f)
    val c2 = Color.hsl(((h + 40) % 360).toFloat(), 0.6f, 0.28f)
    Column(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))).padding(if (small) 5.dp else 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(plat.uppercase(), color = Color.White.copy(alpha = .85f), fontSize = if (small) 7.sp else 10.sp, fontFamily = FontFamily.Monospace, letterSpacing = 1.sp)
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (small) 10.sp else 16.sp, lineHeight = if (small) 11.sp else 17.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StatusPill(s: Stato, modifier: Modifier = Modifier) {
    val c = LocalPalette.current.of(s)
    Text(
        s.label, color = c.fg, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = modifier.clip(RoundedCornerShape(99.dp)).background(c.bg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** Campo a scelta (menu a tendina) semplice e affidabile. */
@Composable
fun <T> Picker(label: String, value: T, options: List<T>, show: (T) -> String, onPick: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = show(value), onValueChange = {}, readOnly = true, label = { Text(label) }, singleLine = true,
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) }, modifier = Modifier.fillMaxWidth(), enabled = false,
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                disabledTextColor = MaterialTheme.colorScheme.onSurface,
                disabledBorderColor = MaterialTheme.colorScheme.outline,
                disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        Box(Modifier.matchParentSize().clickable { open = true })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(show(o)) }, onClick = { onPick(o); open = false }) }
        }
    }
}

@Composable
fun Stars(value: Int, onChange: ((Int) -> Unit)? = null, size: Int = 26) {
    val pal = LocalPalette.current
    Row {
        for (i in 1..5) {
            Text(
                "★", fontSize = size.sp, color = if (i <= value) pal.star else pal.line,
                modifier = if (onChange != null) Modifier.clickable { onChange(if (value == i) 0 else i) }.padding(horizontal = 2.dp) else Modifier,
            )
        }
    }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(14.dp),
        contentAlignment = Alignment.TopStart,
    ) { content() }
}

fun fmtOre(h: Double?): String = when {
    h == null -> "–"
    h % 1.0 == 0.0 -> "${h.toInt()} h"
    else -> String.format(java.util.Locale.ITALY, "%.1f h", h)
}

/** Apre un sito in una scheda di Chrome dentro l'app (resta il sito originale, con i suoi login), altrimenti nel browser. */
fun openInApp(ctx: android.content.Context, url: String) {
    val uri = android.net.Uri.parse(url)
    try {
        androidx.browser.customtabs.CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(ctx, uri)
    } catch (e: Exception) {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
