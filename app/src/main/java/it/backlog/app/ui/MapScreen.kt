package it.backlog.app.ui

import it.backlog.core.giaFatti
import it.backlog.core.segna
import it.backlog.core.conosce
import it.backlog.core.unico
import androidx.compose.material.icons.filled.Share
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import it.backlog.app.data.GuideRepo
import it.backlog.core.InteractiveMap
import it.backlog.core.NetError
import it.backlog.core.MappaRecente
import it.backlog.core.PersonalMap
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.roundToInt

fun parseColor(s: String): Color = runCatching { Color(android.graphics.Color.parseColor(s.trim())) }.getOrDefault(Color(0xFFE3A008))

/** Da dove viene la mappa: dalla wiki (mappa interattiva Fandom) o dall'utente (mappa personale su un'immagine). */
sealed interface MapSource {
    data class Wiki(val title: String) : MapSource
    data class Personal(val mapId: String) : MapSource
}

/**
 * Mappa disegnata in modo nativo: zoom con due dita, tocco sui segnaposti, filtri per categoria e "trovato".
 * Sulle mappe personali si tiene premuto un punto per aggiungere un segnaposto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(gameId: String, api: String, source: MapSource, onBack: () -> Unit, onPage: (String) -> Unit, onPersonalMap: (String) -> Unit = {}, select: String? = null) {
    val ctx = LocalContext.current
    val guide = (ctx.applicationContext as BacklogApp).guide
    val data by guide.data(gameId).collectAsState()
    val scope = rememberCoroutineScope()
    val personal = (source as? MapSource.Personal)?.let { s -> data.mappe.firstOrNull { it.id == s.mapId } }
    var wikiMap by remember { mutableStateOf<InteractiveMap?>(null) }
    var img by remember { mutableStateOf<ImageBitmap?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var bgIndex by remember { mutableIntStateOf(0) }
    // sfondo scelto (superficie, sotterranei…): cambiano immagine, riquadro e segnaposti
    val wikiView = wikiMap?.let { full -> if (full.backgrounds.size > 1) full.withBackground(bgIndex, full.markers) else full }
    val imageUrl = if (source is MapSource.Personal) personal?.immagine else wikiView?.imageUrl

    LaunchedEffect(source, retry) {
        err = null
        if (source is MapSource.Wiki) {
            try { wikiMap = guide.map(api, source.title) } catch (e: Exception) {
                err = if (e is NetError && e.code == -1) "Questa mappa non si può mostrare: ${e.message}." else "Mappa non disponibile: controlla la connessione."
            }
        }
    }
    LaunchedEffect(imageUrl, retry) {
        val pm = personal
        img = null
        var url = imageUrl ?: return@LaunchedEffect
        if (pm != null) url = guide.ensureMapImage(gameId, pm) ?: run { err = "L'immagine di questa mappa non c'è più (le immagini della galleria non sono nel backup)."; return@LaunchedEffect }
        try {
            val req = ImageRequest.Builder(ctx).data(url).size(4096).allowHardware(false).allowRgb565(true).build()
            val d = ctx.imageLoader.execute(req).drawable as? BitmapDrawable ?: error("immagine")
            img = d.bitmap.asImageBitmap()
        } catch (e: Exception) { err = "Non riesco a caricare l'immagine della mappa." }
    }

    val m: InteractiveMap? = personal?.toInteractive() ?: wikiView
    // "Riprendi da dove eri": si ricorda l'ultima mappa aperta davvero
    LaunchedEffect(source, img != null) {
        val shown = m
        if (img == null || shown == null) return@LaunchedEffect
        val r = when (source) {
            is MapSource.Personal -> MappaRecente(MappaRecente.MIA, source.mapId, shown.title, immagine = shown.imageUrl, totale = shown.markers.size)
            is MapSource.Wiki -> MappaRecente(MappaRecente.WIKI, source.title, MappaRecente.shortName(source.title), api, shown.imageUrl, wikiMap?.markers?.size ?: shown.markers.size)
        }
        guide.update(gameId) { it.withRecentMap(r) }
    }
    val foundKey = when (source) { is MapSource.Personal -> personal?.foundKey ?: ""; is MapSource.Wiki -> source.title }
    val found = data.trovati[foundKey].orEmpty().toSet()
    var hidden by remember { mutableStateOf(setOf<String>()) }
    var hideFound by remember { mutableStateOf(false) }
    var selId by remember { mutableStateOf(select) }
    var sharing by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var editing by remember { mutableStateOf<InteractiveMap.Marker?>(null) }
    var newCat by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    val sel = m?.markers?.firstOrNull { it.id == selId }

    fun toggleFound(id: String) = scope.launch {
        val all = m?.markers.orEmpty()
        val key = all.firstOrNull { it.id == id }?.let { k -> listOf(k.link.substringBefore('#'), k.title).firstOrNull { n -> n.isNotEmpty() && all.unico(n) == id } }
        guide.update(gameId) { d ->
            val l = d.trovati[foundKey].orEmpty()
            val on = id !in l
            val next = d.copy(trovati = d.trovati + (foundKey to if (on) l + id else l - id))
            // la stessa cosa nel percorso o nella checklist si spunta insieme
            if (key != null && next.conosce(key)) next.segna(key, on) else next
        }
    }
    // quello che è già fatto nel percorso o nella checklist compare trovato anche qui
    LaunchedEffect(foundKey, m?.markers?.size, data.percorso, data.checklist) {
        val all = m?.markers ?: return@LaunchedEffect
        val add = data.giaFatti(all).filter { it !in found }
        if (add.isNotEmpty()) guide.update(gameId) { d -> d.copy(trovati = d.trovati + (foundKey to (d.trovati[foundKey].orEmpty() + add).distinct())) }
    }
    fun editMap(f: (PersonalMap) -> PersonalMap) { val pm = personal ?: return; scope.launch { guide.updateMap(gameId, pm.id, f) } }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(m?.title ?: (source as? MapSource.Wiki)?.title?.substringAfter(':') ?: "Mappa", maxLines = 1) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
            actions = {
                if (source is MapSource.Wiki && m != null && img != null) TextButton({ copying = true }) { Text("Copia") }
                if (personal != null) {
                    IconButton({ sharing = true }) { Icon(Icons.Filled.Share, "Condividi") }
                    IconButton({ rename = true }) { Icon(Icons.Filled.Edit, "Rinomina") }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Elimina mappa") }
                }
            },
        )
    }) { pad ->
        val bmp = img
        if (m == null || bmp == null) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                if (err != null) Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(err!!); OutlinedButton({ retry++ }) { Text("Riprova") }
                } else if (source is MapSource.Personal && personal == null) Text("Mappa eliminata")
                else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(); Text("Carico la mappa…", modifier = Modifier.padding(top = 10.dp))
                }
            }
            return@Scaffold
        }
        val cats = m.categories.associateBy { it.id }
        // solo i segnaposti che cadono sull'immagine: quelli con coordinate sbagliate non finiscono più sui bordi
        val onMap = if (personal != null) m.markers else m.shown
        val visible = onMap.filter { it.category !in hidden && !(hideFound && it.id in found) }
        Column(Modifier.padding(pad).fillMaxSize()) {
            val bgs = wikiMap?.backgrounds.orEmpty()
            if (bgs.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                bgs.forEachIndexed { i, b -> FilterChip(i == bgIndex, { if (i != bgIndex) { bgIndex = i; selId = null } }, label = { Text(b.name.ifEmpty { "Mappa ${i + 1}" }) }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(hideFound, { hideFound = !hideFound }, label = { Text("Nascondi trovati") })
                m.categories.forEach { c ->
                    val all = onMap.count { it.category == c.id }
                    if (all == 0 && personal == null) return@forEach
                    val got = onMap.count { it.category == c.id && it.id in found }
                    FilterChip(
                        c.id !in hidden, { hidden = if (c.id in hidden) hidden - c.id else hidden + c.id },
                        leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(c.color))) },
                        label = { Text(if (all == 0) c.name else "${c.name} $got/$all") },
                    )
                }
                if (personal != null) FilterChip(false, { newCat = true }, label = { Text("+ Categoria") })
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                MapCanvas(m, bmp, visible, found, cats, selected = sel, focus = select, onMarker = { selId = it.id }, onLongPress = if (personal != null) { fx: Double, fy: Double -> adding = fx to fy } else null)
                Text(
                    "${onMap.count { it.id in found }}/${onMap.size} trovati · " + if (personal != null) "tieni premuto per aggiungere un segnaposto" else "due dita per lo zoom, doppio tocco per avvicinare",
                    fontSize = 11.sp, color = Color.White,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x990F1118)).padding(horizontal = 8.dp, vertical = 3.dp),
                )
                // la scheda del segnaposto sale dal basso e resta disegnata mentre scende
                var last by remember { mutableStateOf<InteractiveMap.Marker?>(null) }
                LaunchedEffect(sel) { if (sel != null) last = sel }
                AnimatedVisibility(sel != null, Modifier.align(Alignment.BottomCenter), enter = slideInVertically { it / 2 } + fadeIn(), exit = slideOutVertically { it / 2 } + fadeOut()) { (sel ?: last)?.let { mk ->
                    MarkerCard(
                        mk, cats[mk.category], mk.id in found, api, guide, editable = personal != null,
                        onClose = { selId = null }, onFound = { toggleFound(mk.id) }, onPage = onPage,
                        onEdit = { editing = mk },
                        onDelete = { selId = null; editMap { pm -> pm.copy(segnaposti = pm.segnaposti.filter { it.id != mk.id }) } },
                        modifier = Modifier,
                    )
                } }
            }
            Text(
                if (personal?.origine != null) "Copiata da ${personal.origine} (licenza della wiki, di solito CC BY-SA), con le tue modifiche"
                else if (personal != null) "Mappa personale" + if (personal.fonte.startsWith("http")) " · immagine dalla wiki (licenza della wiki)" else ""
                else "Mappa dalla wiki (licenza della wiki, di solito CC BY-SA)",
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }

    // ---------- copia di una mappa della wiki tra le proprie ----------
    if (copying && source is MapSource.Wiki && m != null) CopyDialog(
        m, m.shown.count { it.category !in hidden }, hidden.isNotEmpty(), data.mappe.filter { PersonalMap.sameImage(it.fonte, m.imageUrl) },
        onDismiss = { copying = false },
        copy = { name, into -> guide.copyWikiMap(gameId, api, m, name, hidden, into) },
        onDone = { copying = false; onPersonalMap(it) },
    )

    // ---------- finestre delle mappe personali ----------
    val pm = personal
    if (pm != null) {
        if (sharing) ShareMapDialog(gameId, pm) { sharing = false }
        adding?.let { (fx, fy) ->
            MarkerDialog(null, pm.categorie, onDismiss = { adding = null }) { title, cat, note ->
                val mk = InteractiveMap.Marker("p" + UUID.randomUUID().toString().take(8), cat, fx, fy, title, note)
                editMap { it.copy(segnaposti = it.segnaposti + mk) }
                adding = null
            }
        }
        editing?.let { mk ->
            MarkerDialog(mk, pm.categorie, onDismiss = { editing = null }) { title, cat, note ->
                editMap { p -> p.copy(segnaposti = p.segnaposti.map { if (it.id == mk.id) it.copy(title = title, category = cat, description = note) else it }) }
                editing = null
            }
        }
        if (newCat) CategoryDialog(onDismiss = { newCat = false }) { name, color ->
            editMap { it.copy(categorie = it.categorie + InteractiveMap.Category("c" + UUID.randomUUID().toString().take(6), name, color)) }
            newCat = false
        }
        if (rename) {
            var t by remember { mutableStateOf(pm.nome) }
            AlertDialog(
                onDismissRequest = { rename = false }, title = { Text("Nome della mappa") },
                text = { OutlinedTextField(t, { t = it }, singleLine = true) },
                confirmButton = { TextButton({ editMap { it.copy(nome = t.trim().ifEmpty { it.nome }) }; rename = false }) { Text("Salva") } },
                dismissButton = { TextButton({ rename = false }) { Text("Annulla") } },
            )
        }
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false }, title = { Text("Eliminare \"${pm.nome}\"?") },
            text = { Text("Spariscono la mappa e i suoi ${pm.segnaposti.size} segnaposti.") },
            confirmButton = { TextButton({ confirmDelete = false; scope.launch { guide.deleteMap(gameId, pm.id); onBack() } }) { Text("Elimina") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Annulla") } },
        )
    }
}

/** "Copia": la mappa della wiki diventa una mappa propria (nuova, o unita a una che ha la stessa immagine). */
@Composable
private fun CopyDialog(
    m: InteractiveMap, count: Int, filtered: Boolean, sameImage: List<PersonalMap>, onDismiss: () -> Unit,
    copy: suspend (String, String?) -> String, onDone: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val bg = m.backgrounds.getOrNull(m.bgIndex)?.name?.takeIf { m.backgrounds.size > 1 && it.isNotBlank() }
    var name by remember { mutableStateOf(m.title.substringAfterLast(':').substringAfterLast('/') + if (bg != null) " – $bg" else "") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    fun go(into: String?) {
        busy = true; err = null
        scope.launch {
            val id = runCatching { copy(name.trim(), into) }.getOrNull()
            busy = false
            if (id != null) onDone(id) else err = "Non riesco a copiare la mappa: controlla la connessione."
        }
    }
    val tooMany = count > PersonalMap.MAX_COPY
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Copia tra le tue mappe") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (tooMany) "Sono $count segnaposti, troppi per una copia (al massimo ${PersonalMap.MAX_COPY}). Nascondi qualche categoria e riprova."
                    else "$count segnaposti" + (if (filtered) " (solo le categorie visibili)" else "") + ": potrai modificarli, toglierli e aggiungere i tuoi. La copia si apre anche senza connessione.",
                )
                if (!tooMany) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    sameImage.forEach { pm -> OutlinedButton({ go(pm.id) }, enabled = !busy) { Text("Aggiungi a \"${pm.nome}\"") } }
                }
                err?.let { Text(it, color = LocalPalette.current.danger) }
            }
        },
        confirmButton = { if (!tooMany) TextButton({ go(null) }, enabled = !busy) { Text(if (busy) "Copio…" else "Crea copia") } },
        dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Annulla") } },
    )
}

@Composable
private fun MarkerDialog(
    initial: InteractiveMap.Marker?, cats: List<InteractiveMap.Category>, onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    var title by remember { mutableStateOf(initial?.title.orEmpty()) }
    var note by remember { mutableStateOf(initial?.description.orEmpty()) }
    var cat by remember { mutableStateOf(initial?.category ?: cats.firstOrNull()?.id.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Nuovo segnaposto" else "Modifica segnaposto") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    cats.forEach { c ->
                        FilterChip(cat == c.id, { cat = c.id }, label = { Text(c.name) },
                            leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(parseColor(c.color))) })
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note (facoltative)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { TextButton({ onSave(title.trim().ifEmpty { cats.firstOrNull { it.id == cat }?.name ?: "Segnaposto" }, cat, note.trim()) }) { Text("Salva") } },
        dismissButton = { TextButton(onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun CategoryDialog(onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(PersonalMap.COLORS[6]) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nuova categoria") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nome (es. Santuari)") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PersonalMap.COLORS.forEach { c ->
                        Box(
                            Modifier.size(26.dp).clip(CircleShape).background(parseColor(c))
                                .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape).clickable { color = c },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton({ onSave(name.trim(), color) }, enabled = name.isNotBlank()) { Text("Aggiungi") } },
        dismissButton = { TextButton(onDismiss) { Text("Annulla") } },
    )
}

@Composable
private fun MapCanvas(
    m: InteractiveMap, bmp: ImageBitmap, markers: List<InteractiveMap.Marker>, found: Set<String>,
    cats: Map<String, InteractiveMap.Category>, selected: InteractiveMap.Marker?, focus: String?, onMarker: (InteractiveMap.Marker) -> Unit,
    onLongPress: ((Double, Double) -> Unit)?,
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
        // chi arriva da "Sulla mappa" trova il segnaposto già al centro, avvicinandosi piano
        LaunchedEffect(focus, bmp, vw, vh) {
            val mk = m.markers.firstOrNull { it.id == focus } ?: return@LaunchedEffect
            val s0 = scale; val o0 = offset; val s1 = fit * 4
            val o1 = Offset((vw / 2 - m.fx(mk) * bmp.width * s1).toFloat(), (vh * 0.38 - m.fy(mk) * bmp.height * s1).toFloat())
            animate(0f, 1f, animationSpec = tween(700, 150, FastOutSlowInEasing)) { k, _ -> scale = s0 + (s1 - s0) * k; offset = o0 + (o1 - o0) * k }
        }
        val pulse by animateFloatAsState(if (selected != null) 1f else 0f, spring(0.45f, 300f), label = "scelto")
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(bmp) { detectTransformGestures { c, pan, z, _ -> zoomAt(c, z); offset += pan } }
                .pointerInput(bmp, markers, onLongPress != null) {
                    detectTapGestures(
                        onDoubleTap = { p -> zoomAt(p, 2f) },
                        onTap = { p ->
                            markers.minByOrNull { (pos(it) - p).getDistance() }?.takeIf { (pos(it) - p).getDistance() < hit }?.let(onMarker)
                        },
                        onLongPress = { p ->
                            val cb = onLongPress ?: return@detectTapGestures
                            val fx = ((p.x - offset.x) / (bmp.width * scale)).toDouble()
                            val fy = ((p.y - offset.y) / (bmp.height * scale)).toDouble()
                            if (fx in 0.0..1.0 && fy in 0.0..1.0) cb(fx, fy)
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
                if (mk.id == selected?.id) { drawCircle(c.copy(alpha = .28f), r * (1f + 1.5f * pulse), p); drawCircle(Color.White, r * (1f + 0.7f * pulse), p, style = Stroke(ring * 1.5f)) }
            }
        }
    }
}

@Composable
private fun MarkerCard(
    mk: InteractiveMap.Marker, cat: InteractiveMap.Category?, isFound: Boolean, api: String, guide: GuideRepo, editable: Boolean,
    onClose: () -> Unit, onFound: () -> Unit, onPage: (String) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, modifier: Modifier,
) {
    val uri = LocalUriHandler.current
    var image by remember(mk.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(mk.id) { if (mk.image.isNotEmpty() && api.isNotEmpty()) image = guide.fileUrl(api, mk.image) }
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
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onFound) { Text(if (isFound) "✓ Trovato" else "Segna come trovato") }
            if (mk.link.isNotEmpty() && api.isNotEmpty()) OutlinedButton({
                if (mk.link.startsWith("http")) runCatching { uri.openUri(mk.link) } else onPage(mk.link)
            }) { Text("Apri pagina") }
            if (editable) {
                OutlinedButton(onEdit) { Text("Modifica") }
                TextButton(onDelete) { Text("Elimina", color = LocalPalette.current.danger) }
            }
        }
    }
}
