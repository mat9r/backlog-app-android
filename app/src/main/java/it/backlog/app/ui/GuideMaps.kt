package it.backlog.app.ui

import it.backlog.core.fold
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import it.backlog.app.BacklogApp
import it.backlog.app.data.GuideRepo
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.MapFinder
import it.backlog.core.MapSites
import it.backlog.core.MappaRecente
import it.backlog.core.MediaWiki
import it.backlog.core.NintendoEu
import it.backlog.core.SavedWeb
import kotlinx.coroutines.launch

// Guida di un gioco: scheda "Mappe"

/** "Mappe": un elenco solo, con anteprime. Da dove arriva una mappa è solo un filtro. */
@Composable
internal fun MapsTab(
    g: Game, data: GuideData, busy: Boolean, version: Int, newMap: Boolean, onNewMap: (Boolean) -> Unit, onSearchMaps: () -> Unit,
    onMap: (String, String) -> Unit, onPersonalMap: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val app = ctx.applicationContext as BacklogApp
    val guide = app.guide
    val scope = rememberCoroutineScope()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    // mappe interattive di tutte le wiki trovate per il gioco: api -> (nome della wiki, mappe)
    val apis = (listOfNotNull(data.wikiApi) + data.wikiTrovate).distinct()
    var byWiki by remember(apis) { mutableStateOf<Map<String, Pair<String, List<MapFinder.Info>>>>(emptyMap()) }
    var loading by remember(apis) { mutableStateOf(true) }
    var failed by remember(apis) { mutableStateOf(false) }
    var otherMaps by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(apis, version) {
        loading = true
        val res = LinkedHashMap<String, Pair<String, List<MapFinder.Info>>>()
        var anyOk = apis.isEmpty()
        for (a in apis) {
            val name = guide.siteName(a) ?: continue
            val r = runCatching { guide.mapList(a, g) }
            if (r.isSuccess) anyOk = true
            res[a] = name to r.getOrDefault(emptyList())
            byWiki = LinkedHashMap(res)
        }
        failed = !anyOk; loading = false
    }
    // creazione di una mappa personale
    var wikiPicker by remember { mutableStateOf(false) }
    var pendingUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingWiki by remember { mutableStateOf<MediaWiki.WikiImage?>(null) }
    var creating by remember { mutableStateOf(false) }
    var createErr by remember { mutableStateOf<String?>(null) }
    val gallery = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) pendingUri = u
    }
    fun create(name: String) {
        creating = true; createErr = null
        val u = pendingUri; val w = pendingWiki
        pendingUri = null; pendingWiki = null
        scope.launch {
            try { val pm = guide.createMap(g.id, name, u, w?.url); onPersonalMap(pm.id) }
            catch (e: Exception) { createErr = "Non riesco a creare la mappa: " + if (w != null) "controlla la connessione." else "immagine non leggibile." }
            creating = false
        }
    }
    // la prima volta si cercano da soli i siti di mappe
    // (e di nuovo quando un aggiornamento dell'app aggiunge altri siti); prima servono le fonti, che danno il titolo inglese
    var sitesBusy by remember { mutableStateOf(false) }
    LaunchedEffect(g.id, data.fontiVersione) {
        if (data.fontiVersione >= GuideRepo.SOURCES_VERSION && data.mappeVersione < MapSites.VERSION) { sitesBusy = true; runCatching { guide.findMapSites(g) }; sitesBusy = false }
    }

    // ---- l'elenco
    val mine = data.mappe.asReversed().map { pm ->
        val f = data.trovati[pm.foundKey].orEmpty().size
        MapItem(MappaRecente(MappaRecente.MIA, pm.id, pm.nome, immagine = pm.immagine).key, pm.nome, "Mia · " + if (f > 0) "$f di ${pm.segnaposti.size} trovati" else "${pm.segnaposti.size} segnaposti", pm.immagine) { onPersonalMap(pm.id) }
    }
    fun wikiItem(a: String, m: MapFinder.Info, other: Boolean): MapItem {
        val n = data.trovati[m.title].orEmpty().size
        val sub = if (n > 0) "$n di ${m.markers} trovati" else "${m.markers} segnaposti"
        return MapItem(MappaRecente(MappaRecente.WIKI, m.title, "", a).key, MappaRecente.shortName(m.title), if (other) "$sub · forse di un altro gioco" else "Wiki · $sub", m.thumb) { onMap(a, m.title) }
    }
    // due wiki possono avere la stessa mappa (wiki.gg nasce spesso da una copia di Fandom): se ne mostra una
    val seen = HashSet<String>()
    fun twin(m: MapFinder.Info) = !seen.add(fold(MappaRecente.shortName(m.title)) + "|" + m.markers)
    val wiki = byWiki.flatMap { (a, p) -> p.second.filter { it.ofGame || data.trovati[it.title] != null }.filter { !twin(it) }.map { wikiItem(a, it, false) } }
    val others = byWiki.flatMap { (a, p) -> p.second.filter { !it.ofGame && data.trovati[it.title] == null }.filter { !twin(it) }.map { wikiItem(a, it, true) } }
    val links = webMapLinks(data)
    val allSaved by app.offline.webPages.collectAsState()
    val linkUrls = links.map { it.url }
    val saved = SavedWeb.ofGame(allSaved, g.id, linkUrls + data.wikiWeb.map { it.url }).filter { SavedWeb.isMap(it, linkUrls) }
    val recent = if (filter == ALL) data.recentMaps().firstOrNull() else null
    val showMine = filter == ALL || filter == MINE || filter == OFFLINE
    val showWiki = filter == ALL || filter == WIKI
    val grid = ((if (showMine) mine else emptyList()) + (if (showWiki) wiki + (if (otherMaps) others else emptyList()) else emptyList())).filter { it.key != recent?.key }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Choices(listOf("Tutte", "Le mie", "Wiki", "Siti", "Offline", "Comunità"), filter) { filter = it } }
        createErr?.let { m -> item { Text(m, color = LocalPalette.current.danger, fontSize = 13.sp) } }
        if (creating) item { Loading("Creo la mappa…") }
        if (filter == COMMUNITY) { item(key = "comunita") { CommunityMaps(g, data, onPersonalMap) }; return@LazyColumn }
        // ---- l'ultima usata, in grande
        if (recent != null) {
            item { Heading("Usata di recente") }
            item(key = "recent") {
                SectionCard(Modifier.tap {
                    when (recent.tipo) { MappaRecente.MIA -> onPersonalMap(recent.id); MappaRecente.WIKI -> recent.api?.let { onMap(it, recent.id) }; else -> uri.openUri(recent.id) }
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (recent.tipo != MappaRecente.SITO) MapThumb(recent.immagine, Modifier.fillMaxWidth().height(150.dp))
                        Text(recent.nome, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Hint(when (recent.tipo) { MappaRecente.MIA -> "Mia"; MappaRecente.WIKI -> "Wiki"; else -> "Sito" } + if (recent.totale > 0) " · ${data.foundOn(recent)} di ${recent.totale} trovati" else "")
                    }
                }
            }
            if (grid.isNotEmpty() || links.isNotEmpty()) item { Heading("Altre mappe", Modifier.padding(top = 4.dp)) }
        }
        items(grid.chunked(2), key = { it[0].key }) { row ->
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m ->
                    SectionCard(Modifier.weight(1f).fillMaxHeight().tap(onClick = m.open)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            MapThumb(m.image, Modifier.fillMaxWidth().height(92.dp))
                            Text(m.name, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            Text(m.sub, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (showWiki) {
            if (loading && apis.isNotEmpty()) item { Loading("Leggo le mappe delle wiki…") }
            else if (failed) item { Hint("Non riesco a leggere le wiki: controlla la connessione.") }
            else if (filter == WIKI && wiki.isEmpty()) item { Hint("Le wiki trovate non hanno mappe interattive di questo gioco. Con + in alto puoi creare una mappa tua, anche da un'immagine della wiki.") }
            if (others.isNotEmpty()) item { TextButton({ otherMaps = !otherMaps }) { Text(if (otherMaps) "Nascondi le mappe degli altri giochi della serie" else "Altre ${others.size} mappe della serie, forse di altri giochi") } }
            if (filter == WIKI && wiki.isNotEmpty()) item { Hint("Apri una mappa e tocca \"Copia\" per averla tra le tue: funziona offline e puoi cambiare i segnaposti.") }
        }
        if (filter == MINE) item {
            Hint(if (mine.isEmpty()) "Ancora nessuna. Parti da uno screenshot della mappa del gioco, da un'immagine della wiki, o apri una mappa della wiki e tocca \"Copia\"." else "Tieni premuto un punto della mappa per aggiungere un segnaposto.")
            Button({ onNewMap(true) }, Modifier.padding(top = 8.dp)) { Text("+ Nuova mappa") }
        }
        // ---- siti
        if (filter == ALL || filter == SITES) {
            items(links.filter { it.url != recent?.id }, key = { "l" + it.url }) { l ->
                GoRow(l.nome, "Sito · serve la connessione") {
                    scope.launch { guide.update(g.id) { it.withRecentMap(MappaRecente(MappaRecente.SITO, l.url, l.nome)) } }
                    uri.openUri(l.url)
                }
            }
            if (sitesBusy) item { Loading("Cerco il gioco sui siti di mappe…") }
            else if (filter == SITES && links.isEmpty()) item { Hint("Nessun sito di mappe ha questo gioco, per quanto ho trovato finora.") }
        }
        // ---- salvate dal browser interno: si aprono anche senza connessione
        if (saved.isNotEmpty() && (filter == ALL || filter == OFFLINE)) item(key = "saved") {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Salvate dai siti", fontWeight = FontWeight.Bold)
                    Hint("L'immagine della zona salvata, con i segnalini che si vedevano. \"+ Segnaposti\" ne fa una mappa tua.")
                    SavedWebList(saved, onPins = { w, f ->
                        scope.launch {
                            runCatching { guide.createMap(g.id, w.title.take(60), android.net.Uri.fromFile(java.io.File(f)), null, "pagina:" + w.url.substringAfter("://").substringBefore('/')) }
                                .onSuccess { onPersonalMap(it.id) }
                                .onFailure { android.widget.Toast.makeText(ctx, "Non riesco a usare questa immagine.", android.widget.Toast.LENGTH_LONG).show() }
                        }
                    }) { app.offline.removeWeb(it.url) }
                }
            }
        }
        if (filter == OFFLINE) item { Hint((if (mine.isEmpty() && saved.isEmpty()) "Ancora niente. " else "") + "Senza connessione si aprono le tue mappe (anche copiate dalla wiki) e quelle dei siti salvate da ⋮ → Salva per leggere offline.") }
        // ---- non basta?
        if (filter != OFFLINE && filter != MINE) item(key = "more") {
            Column(Modifier.padding(top = 6.dp)) {
                Hint("Non trovi la mappa che cerchi?")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onSearchMaps, enabled = !busy) { Text(if (busy) "Cerco…" else "Cerca di nuovo") }
                    OutlinedButton({ uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("${data.titoloEn ?: g.titolo} interactive map")) }) { Text("Cerca sul web") }
                    // Gamer Guides ha molte mappe ma non permette all'app di controllare quali: si cerca con Google
                    OutlinedButton({ uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("site:gamerguides.com ${data.titoloEn ?: g.titolo} maps")) }) { Text("Gamer Guides") }
                }
            }
        }
    }

    if (newMap) androidx.compose.material3.AlertDialog(
        onDismissRequest = { onNewMap(false) },
        title = { Text("Nuova mappa") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Hint("Il modo migliore è uno screenshot della mappa del gioco (sulla console: tasto cattura, poi trasferiscilo sul telefono).")
                OutlinedButton({ onNewMap(false); gallery.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) {
                    Text("Screenshot o foto dalla galleria")
                }
                OutlinedButton({ onNewMap(false); wikiPicker = true }, Modifier.fillMaxWidth(), enabled = apis.isNotEmpty()) { Text("Immagine di mappa dalla wiki") }
                if (apis.isEmpty()) Hint("Per le immagini della wiki scegli prima una wiki in Fonti.")
            }
        },
        confirmButton = {}, dismissButton = { TextButton({ onNewMap(false) }) { Text("Annulla") } },
    )
    if (wikiPicker) WikiImagePicker(g, apis, onDismiss = { wikiPicker = false }) { img -> wikiPicker = false; pendingWiki = img }
    if (pendingUri != null || pendingWiki != null) {
        var name by remember { mutableStateOf(pendingWiki?.title?.substringBeforeLast('.')?.replace('_', ' ') ?: "Mappa ${data.mappe.size + 1}") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingUri = null; pendingWiki = null },
            title = { Text("Nome della mappa") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("es. Hallownest, Zona 1…") }) },
            confirmButton = { TextButton({ create(name.trim()) }) { Text("Crea") } },
            dismissButton = { TextButton({ pendingUri = null; pendingWiki = null }) { Text("Annulla") } },
        )
    }
}

private const val ALL = 0
private const val MINE = 1
private const val WIKI = 2
private const val SITES = 3
private const val OFFLINE = 4
private const val COMMUNITY = 5

private class MapItem(val key: String, val name: String, val sub: String, val image: String?, val open: () -> Unit)

/** Anteprima di una mappa; un segnaposto disegnato se l'immagine non c'è. */
@Composable
internal fun MapThumb(image: String?, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        Text("🗺️", fontSize = 30.sp)
        if (image != null) AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** Griglia delle immagini di mappa trovate nelle wiki del gioco. */
@Composable
private fun WikiImagePicker(g: Game, apis: List<String>, onDismiss: () -> Unit, onPick: (MediaWiki.WikiImage) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    var imgs by remember { mutableStateOf<List<MediaWiki.WikiImage>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(apis) {
        var ok = false
        for (a in apis) { val r = runCatching { guide.wikiMapImages(a, g) }; if (r.isSuccess) ok = true; imgs = (imgs + r.getOrDefault(emptyList())).distinctBy { it.url } }
        failed = !ok; loading = false
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Immagini di mappe nelle wiki") },
        text = {
            val l = imgs
            when {
                failed -> Hint("La wiki non risponde: controlla la connessione.")
                l.isEmpty() && loading -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Cerco…") }
                l.isEmpty() -> Hint("Nessuna immagine di mappa trovata nelle wiki.")
                else -> androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    androidx.compose.foundation.lazy.grid.GridCells.Adaptive(120.dp), Modifier.heightIn(max = 460.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(l.size) { i ->
                        val w = l[i]
                        Column(Modifier.clickable { onPick(w) }) {
                            AsyncImage(w.thumb, w.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp, max = 90.dp).clip(RoundedCornerShape(6.dp)))
                            Text(w.title, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${w.width}×${w.height}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Chiudi") } },
    )
}
