package it.backlog.app.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import it.backlog.app.BacklogApp
import it.backlog.core.InteractiveMap
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private fun parseColor(s: String): Color = runCatching { Color(android.graphics.Color.parseColor(s.trim())) }.getOrDefault(Color(0xFFE3A008))

/** Mappa interattiva di una wiki Fandom, disegnata in modo nativo: zoom con due dita, tocco sui segnaposti, filtri e "trovato". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(gameId: String, api: String, title: String, onBack: () -> Unit, onPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val guide = (ctx.applicationContext as BacklogApp).guide
    val data by guide.data(gameId).collectAsState()
    val scope = rememberCoroutineScope()
    var map by remember { mutableStateOf<InteractiveMap?>(null) }
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(api, title, retry) {
        err = null
        try {
            val m = guide.map(api, title)
            map = m
            val req = ImageRequest.Builder(ctx).data(m.imageUrl).size(3000).allowHardware(false).allowRgb565(true).build()
            val d = ctx.imageLoader.execute(req).drawable as? BitmapDrawable ?: error("immagine")
            img = d.bitmap.asImageBitmap()
        } catch (e: Exception) {
            err = "Mappa non disponibile: controlla la connessione."
        }
    }
    val found = data.trovati[title].orEmpty().toSet()
    var hidden by remember { mutableStateOf(setOf<String>()) }
    var hideFound by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf<InteractiveMap.Marker?>(null) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(map?.title ?: title.substringAfter(':'), maxLines = 1) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
        )
    }) { pad ->
        val m = map; val bmp = img
        if (m == null || bmp == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (err != null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(err!!); OutlinedButton({ retry++ }) { Text("Riprova") }
                } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(); Text("Scarico la mappa…", modifier = Modifier.padding(top = 10.dp))
                }
            }
            return@Scaffold
        }
        val cats = m.categories.associateBy { it.id }
        val visible = m.markers.filter { it.category !in hidden && !(hideFound && it.id in found) }
        Column(Modifier.padding(pad).fillMaxSize()) {
            // filtri per categoria, con i trovati
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(hideFound, { hideFound = !hideFound }, label = { Text("Nascondi trovati") })
                m.categories.forEach { c ->
                    val all = m.markers.count { it.category == c.id }
                    if (all == 0) return@forEach
                    val got = m.markers.count { it.category == c.id && it.id in found }
                    FilterChip(
                        c.id !in hidden, { hidden = if (c.id in hidden) hidden - c.id else hidden + c.id },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(c.color))) },
                        label = { Text("${c.name} $got/$all") },
                    )
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                MapCanvas(m, bmp, visible, found, cats) { sel = it }
                Text(
                    "${found.size}/${m.markers.size} trovati · due dita per lo zoom, doppio tocco per avvicinare",
                    fontSize = 11.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x990F1118)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
                sel?.let { mk ->
                    MarkerCard(
                        mk, cats[mk.category], mk.id in found, api, guide,
                        onClose = { sel = null },
                        onFound = {
                            scope.launch {
                                guide.update(gameId) { d ->
                                    val l = d.trovati[title].orEmpty()
                                    d.copy(trovati = d.trovati + (title to if (mk.id in l) l - mk.id else l + mk.id))
                                }
                            }
                        },
                        onPage = onPage,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
            Text("Mappa dalla wiki (licenza della wiki, di solito CC BY-SA)", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        }
    }
}

@Composable
private fun MapCanvas(
    m: InteractiveMap, bmp: ImageBitmap, markers: List<InteractiveMap.Marker>, found: Set<String>,
    cats: Map<String, InteractiveMap.Category>, onMarker: (InteractiveMap.Marker) -> Unit,
) {
    val dens = LocalDensity.current
    val r = with(dens) { 7.dp.toPx() }
    val hit = with(dens) { 26.dp.toPx() }
    val ring = with(dens) { 2.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().background(Color(0xFF0F1118))) {
        val vw = constraints.maxWidth.toFloat(); val vh = constraints.maxHeight.toFloat()
        val fit = minOf(vw / bmp.width, vh / bmp.height)
        var scale by remember(bmp, vw, vh) { mutableFloatStateOf(fit) }
        var offset by remember(bmp, vw, vh) { mutableStateOf(Offset((vw - bmp.width * fit) / 2, (vh - bmp.height * fit) / 2)) }
        fun pos(mk: InteractiveMap.Marker) = offset + Offset((m.fx(mk) * bmp.width * scale).toFloat(), (m.fy(mk) * bmp.height * scale).toFloat())
        fun zoomAt(c: Offset, z: Float) {
            val ns = (scale * z).coerceIn(fit, fit * 16)
            offset = (offset - c) * (ns / scale) + c
            scale = ns
        }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(bmp) { detectTransformGestures { c, pan, z, _ -> zoomAt(c, z); offset += pan } }
                .pointerInput(bmp, markers) {
                    detectTapGestures(
                        onDoubleTap = { p -> zoomAt(p, 2f) },
                        onTap = { p ->
                            markers.minByOrNull { (pos(it) - p).getDistance() }?.takeIf { (pos(it) - p).getDistance() < hit }?.let(onMarker)
                        },
                    )
                },
        ) {
            drawImage(
                bmp, dstOffset = IntOffset(offset.x.roundToInt(), offset.y.roundToInt()),
                dstSize = IntSize((bmp.width * scale).roundToInt(), (bmp.height * scale).roundToInt()), filterQuality = FilterQuality.Medium,
            )
            for (mk in markers) {
                val p = pos(mk)
                if (p.x < -r || p.y < -r || p.x > size.width + r || p.y > size.height + r) continue
                val c = parseColor(cats[mk.category]?.color ?: "#e3a008")
                val got = mk.id in found
                drawCircle(if (got) c.copy(alpha = .35f) else c, r, p)
                drawCircle(if (got) Color.White.copy(alpha = .5f) else Color.White, r, p, style = Stroke(ring))
            }
        }
    }
}

@Composable
private fun MarkerCard(
    mk: InteractiveMap.Marker, cat: InteractiveMap.Category?, isFound: Boolean, api: String, guide: it.backlog.app.data.GuideRepo,
    onClose: () -> Unit, onFound: () -> Unit, onPage: (String) -> Unit, modifier: Modifier,
) {
    val uri = LocalUriHandler.current
    var image by remember(mk.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(mk.id) { if (mk.image.isNotEmpty()) image = guide.fileUrl(api, mk.image) }
    Column(
        modifier.fillMaxWidth().padding(10.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
            .heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            cat?.let { Box(Modifier.size(12.dp).clip(CircleShape).background(parseColor(it.color))); Spacer(Modifier.width(6.dp)) }
            Column(Modifier.weight(1f)) {
                Text(mk.title, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                cat?.let { Text(it.name, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            TextButton(onClose) { Text("Chiudi") }
        }
        image?.let { AsyncImage(it, mk.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp)) }
        if (mk.description.isNotEmpty()) Text(mk.description, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onFound) { Text(if (isFound) "✓ Trovato" else "Segna come trovato") }
            if (mk.link.isNotEmpty()) OutlinedButton({
                if (mk.link.startsWith("http")) runCatching { uri.openUri(mk.link) } else onPage(mk.link)
            }) { Text("Apri pagina") }
        }
    }
}
