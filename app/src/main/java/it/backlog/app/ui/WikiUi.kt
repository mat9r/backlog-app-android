package it.backlog.app.ui

import it.backlog.core.chiave
import it.backlog.core.Tappa
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import it.backlog.app.BacklogApp
import it.backlog.core.Block
import it.backlog.core.MediaWiki
import it.backlog.core.Rich
import it.backlog.core.fold
import kotlinx.coroutines.launch

/** Testo della wiki con grassetti, corsivi e link toccabili (interni: si aprono nell'app; esterni: nel browser). */
@Composable
fun richText(r: Rich, onWiki: (String) -> Unit, highlight: String = ""): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val mark = LocalPalette.current.star.copy(alpha = .45f)
    val uri = LocalUriHandler.current
    return remember(r, link, highlight) {
        val b = AnnotatedString.Builder(r.text)
        val linkStyle = TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.None, fontWeight = FontWeight.Medium))
        for (s in r.spans) {
            if (s.start >= s.end || s.end > r.text.length) continue
            when (s.kind) {
                Rich.Kind.BOLD -> b.addStyle(SpanStyle(fontWeight = FontWeight.Bold), s.start, s.end)
                Rich.Kind.ITALIC -> b.addStyle(SpanStyle(fontStyle = FontStyle.Italic), s.start, s.end)
                Rich.Kind.WIKI_LINK -> b.addLink(LinkAnnotation.Clickable("w:" + s.target, linkStyle, LinkInteractionListener { onWiki(s.target) }), s.start, s.end)
                Rich.Kind.WEB_LINK -> b.addLink(LinkAnnotation.Clickable("u:" + s.target, linkStyle, LinkInteractionListener { runCatching { uri.openUri(s.target) } }), s.start, s.end)
            }
        }
        // parole cercate con "Cerca nella pagina"
        if (highlight.length >= 2) {
            var i = r.text.indexOf(highlight, ignoreCase = true)
            while (i >= 0) { b.addStyle(SpanStyle(background = mark), i, i + highlight.length); i = r.text.indexOf(highlight, i + highlight.length, ignoreCase = true) }
        }
        b.toAnnotatedString()
    }
}

/** Testo semplice di un blocco (per la ricerca nella pagina). */
fun blockText(b: Block): String = when (b) {
    is Block.Heading -> b.text
    is Block.Para -> b.rich.text
    is Block.Bullet -> b.rich.text
    is Block.Quote -> b.rich.text
    is Block.Image -> b.caption
    is Block.Infobox -> b.title + " " + b.rows.joinToString(" ") { it.first + " " + it.second.text }
    is Block.Table -> b.rows.joinToString(" ") { r -> r.joinToString(" ") { it.text } }
}

@Composable
fun BlockView(b: Block, highlight: String = "", onWiki: (String) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (b) {
        is Block.Heading -> Text(
            b.text, fontWeight = FontWeight.Bold, fontSize = when (b.level) { 1, 2 -> 21.sp; 3 -> 18.sp; else -> 16.sp },
            modifier = Modifier.padding(top = if (b.level <= 2) 18.dp else 10.dp, bottom = 2.dp),
        )
        is Block.Para -> Text(richText(b.rich, onWiki, highlight), fontSize = 15.sp, lineHeight = 22.sp)
        is Block.Bullet -> Row(Modifier.padding(start = (b.depth * 16).dp)) {
            Text(if (b.ordered) "${b.n}." else "•", modifier = Modifier.width(20.dp), color = muted)
            Text(richText(b.rich, onWiki, highlight), fontSize = 15.sp, lineHeight = 21.sp)
        }
        is Block.Quote -> Row(Modifier.padding(vertical = 4.dp)) {
            Box(Modifier.width(3.dp).heightIn(min = 20.dp).background(MaterialTheme.colorScheme.outline))
            Text(richText(b.rich, onWiki, highlight), fontStyle = FontStyle.Italic, modifier = Modifier.padding(start = 10.dp))
        }
        is Block.Image -> Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AsyncImage(b.url, b.caption, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(8.dp)))
            if (b.caption.isNotEmpty()) Text(b.caption, fontSize = 12.sp, color = muted, modifier = Modifier.padding(top = 4.dp))
        }
        is Block.Infobox -> SectionCard {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (b.title.isNotEmpty()) Text(b.title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                b.image?.let { AsyncImage(it, b.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) }
                b.rows.forEach { (k, v) ->
                    if (v.isBlank) Text(k, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp))
                    else Row {
                        Text(k, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = muted, modifier = Modifier.width(110.dp))
                        Text(richText(v, onWiki, highlight), fontSize = 13.5.sp)
                    }
                }
            }
        }
        is Block.Table -> Column(
            Modifier.horizontalScroll(rememberScrollState()).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
        ) {
            b.rows.forEachIndexed { i, row ->
                val head = b.header && i == 0
                Row(Modifier.background(if (head) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface)) {
                    row.forEach { c ->
                        Text(
                            richText(c, onWiki, highlight), fontSize = 13.sp, fontWeight = if (head) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.width(150.dp).padding(8.dp), maxLines = 6, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Pagina della wiki letta in modo nativo, pensata per l'uso durante il gioco:
 * indice delle sezioni, cerca nella pagina, dimensione del testo, anteprima dei link,
 * nota nel diario e aggiunta alla checklist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WikiPageScreen(gameId: String, api: String, address: String, onBack: () -> Unit, onPage: (String) -> Unit) {
    // "Pagina#Sezione" apre la pagina già in quel punto
    val title = address.substringBefore('#').trim()
    val anchor = address.substringAfter('#', "").trim()
    val ctx = LocalContext.current
    val app = ctx.applicationContext as BacklogApp
    val guide = app.guide
    val data by guide.data(gameId).collectAsState()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ctx.getSharedPreferences("lettura", android.content.Context.MODE_PRIVATE) }
    var page by remember { mutableStateOf<MediaWiki.Page?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var siteName by remember { mutableStateOf("") }
    var offlineNote by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableStateOf(prefs.getFloat("scala", 1f)) }
    var previewOn by remember { mutableStateOf(prefs.getBoolean("anteprima", true)) }
    var preview by remember { mutableStateOf<String?>(null) }
    var toc by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hit by remember { mutableIntStateOf(0) }
    var noting by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(api, title, retry) {
        err = null
        try {
            val p = guide.page(api, title)
            page = p
            offlineNote = when {
                guide.lastFromOffline -> "Sei senza connessione: stai leggendo la copia salvata sul telefono"
                guide.offline.has(api, p.title) -> "Disponibile offline"
                else -> null
            }
            siteName = guide.siteName(api).orEmpty()
            guide.update(gameId) { d -> d.copy(recenti = (listOf(p.title) + d.recenti.filter { it != p.title }).take(15)) }
        } catch (e: Exception) {
            err = "Pagina non disponibile senza connessione. Per leggerla offline salvala con ★ quando sei connesso, oppure scarica la wiki (scheda Fonti)."
        }
    }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(3000); toast = null } }
    val p0 = page
    val headings = p0?.blocks?.mapIndexedNotNull { i, b -> (b as? Block.Heading)?.let { i to it } }.orEmpty()
    val matches = if (p0 != null && query.trim().length >= 2) p0.blocks.indices.filter { blockText(p0.blocks[it]).contains(query.trim(), true) } else emptyList()
    // il primo elemento della lista è l'intestazione: i blocchi partono dalla posizione 1
    fun jump(blockIndex: Int) = scope.launch { list.animateScrollToItem(blockIndex + 1) }
    var placed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(p0) {
        if (p0 == null || placed || anchor.isEmpty()) return@LaunchedEffect
        placed = true
        headings.firstOrNull { (_, h) -> fold(h.text) == fold(anchor) }?.let { (i, _) -> list.scrollToItem(i + 1) }
    }
    LaunchedEffect(query) { hit = 0; if (matches.isNotEmpty()) list.animateScrollToItem(matches[0] + 1) }
    val onWiki: (String) -> Unit = { t -> if (previewOn) preview = t else onPage(t) }
    val saved = page?.title?.let { it in data.salvate } == true

    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text(page?.title ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
                actions = {
                    page?.let { p ->
                        if (headings.isNotEmpty()) Box {
                            IconButton({ toc = true }) { Icon(Icons.AutoMirrored.Filled.List, "Indice delle sezioni") }
                            DropdownMenu(toc, { toc = false }) {
                                headings.forEach { (i, h) ->
                                    DropdownMenuItem(text = { Text(h.text, modifier = Modifier.padding(start = ((h.level - 2).coerceAtLeast(0) * 12).dp), maxLines = 1) },
                                        onClick = { toc = false; jump(i) })
                                }
                            }
                        }
                        IconButton({ finding = !finding; if (!finding) query = "" }) { Icon(Icons.Filled.Search, "Cerca nella pagina") }
                        IconButton({
                            val on = p.title !in data.salvate
                            scope.launch {
                                guide.update(gameId) { d -> d.copy(salvate = if (!on) d.salvate - p.title else listOf(p.title) + d.salvate) }
                                // la ★ salva anche la pagina sul telefono (con le immagini) per leggerla senza connessione
                                runCatching { guide.setOffline(api, p, on) }
                                offlineNote = if (on) "Salvata: si apre anche senza connessione" else null
                            }
                        }) { Icon(Icons.Filled.Star, if (saved) "Togli dalle salvate" else "Salva pagina", tint = if (saved) LocalPalette.current.star else MaterialTheme.colorScheme.onSurfaceVariant) }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Altro") }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem(text = { Text("✎ Nota su questa pagina") }, onClick = { menu = false; noting = true })
                                if (data.percorso != null) DropdownMenuItem(text = { Text("➜ Aggiungi al percorso") }, onClick = {
                                    menu = false
                                    scope.launch {
                                        guide.update(gameId) { d -> d.copy(percorso = d.percorso?.let { q -> if (q.tappe.any { it.chiave == fold(p.title) }) q else q.copy(tappe = q.tappe + Tappa("t" + Integer.toHexString(fold(p.title).hashCode()), p.title, p.title)) }) }
                                        toast = "Aggiunta in fondo al percorso"
                                    }
                                })
                                DropdownMenuItem(text = { Text("☑ Aggiungi alla checklist") }, onClick = {
                                    menu = false
                                    scope.launch { val n = guide.addToChecklist(gameId, listOf(p.title), null); toast = if (n > 0) "Aggiunta alla checklist" else "È già nella checklist" }
                                })
                                DropdownMenuItem(text = { Text("A+  Testo più grande") }, onClick = { scale = (scale + 0.1f).coerceAtMost(1.6f); prefs.edit().putFloat("scala", scale).apply() })
                                DropdownMenuItem(text = { Text("A−  Testo più piccolo") }, onClick = { scale = (scale - 0.1f).coerceAtLeast(0.8f); prefs.edit().putFloat("scala", scale).apply() })
                                DropdownMenuItem(text = { Text(if (previewOn) "Link: apri direttamente" else "Link: mostra anteprima") }, onClick = {
                                    menu = false; previewOn = !previewOn; prefs.edit().putBoolean("anteprima", previewOn).apply()
                                })
                                DropdownMenuItem(text = { Text("Apri la pagina originale") }, onClick = { menu = false; uri.openUri(p.url) })
                            }
                        }
                    }
                },
            )
            if (finding) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Cerca nella pagina") }, singleLine = true, modifier = Modifier.weight(1f))
                Text(if (matches.isEmpty()) (if (query.trim().length >= 2) "0" else "") else "${hit + 1}/${matches.size}", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp))
                IconButton({ if (matches.isNotEmpty()) { hit = (hit - 1 + matches.size) % matches.size; jump(matches[hit]) } }, enabled = matches.isNotEmpty()) { Text("▲") }
                IconButton({ if (matches.isNotEmpty()) { hit = (hit + 1) % matches.size; jump(matches[hit]) } }, enabled = matches.isNotEmpty()) { Text("▼") }
            }
            SessionBar()
        }
    }) { pad ->
        val p = page
        val d = LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * scale)) {
            when {
                err != null && p == null -> Column(Modifier.padding(pad).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(err!!)
                    OutlinedButton({ retry++ }) { Text("Riprova") }
                }
                p == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                else -> Box(Modifier.padding(pad).fillMaxSize()) {
                    LazyColumn(
                        Modifier.fillMaxSize(), state = list,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item { offlineNote?.let { n -> Text("⬇ $n", fontSize = 12.sp, color = LocalPalette.current.done.fg) } }
                        itemsIndexed(p.blocks) { _, b -> BlockView(b, if (finding) query.trim() else "", onWiki) }
                        item {
                            Spacer(Modifier.padding(8.dp))
                            Text("Da ${siteName.ifEmpty { "wiki" }} · testo con licenza della wiki (di solito CC BY-SA)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton({ uri.openUri(p.url) }) { Text("Apri la pagina originale") }
                        }
                    }
                    toast?.let { t ->
                        Text(t, color = androidx.compose.ui.graphics.Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp)
                            .clip(RoundedCornerShape(8.dp)).background(androidx.compose.ui.graphics.Color(0xE6161A25)).padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
    if (noting) QuickNoteDialog(gameId, page?.title ?: title) { noting = false; toast = "Nota salvata nel diario" }
    preview?.let { t ->
        LinkPreview(gameId, api, t, onOpen = { preview = null; onPage(t) }, onClose = { preview = null }) { msg -> toast = msg }
    }
}

/** Anteprima di un link della wiki: primo paragrafo e immagine, senza perdere il punto in cui si stava leggendo. */
@Composable
private fun LinkPreview(gameId: String, api: String, title: String, onOpen: () -> Unit, onClose: () -> Unit, onToast: (String) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    var s by remember(title) { mutableStateOf<Triple<String, String, String?>?>(null) }
    var failed by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) { val r = runCatching { guide.summary(api, title) }; s = r.getOrNull(); failed = r.isFailure }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onClose,
        title = { Text(s?.first ?: title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                when {
                    failed -> Text("Anteprima non disponibile (senza connessione o pagina mancante).", fontSize = 13.sp)
                    s == null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else -> {
                        s!!.third?.let { AsyncImage(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).clip(RoundedCornerShape(8.dp))) }
                        Text(s!!.second.ifEmpty { "Nessun testo introduttivo." }, fontSize = 14.sp)
                    }
                }
                TextButton({
                    scope.launch { val n = guide.addToChecklist(gameId, listOf(s?.first ?: title), null); onToast(if (n > 0) "Aggiunta alla checklist" else "È già nella checklist") }
                    onClose()
                }) { Text("☑ Aggiungi alla checklist") }
            }
        },
        confirmButton = { TextButton(onOpen) { Text("Apri pagina") } },
        dismissButton = { TextButton(onClose) { Text("Chiudi") } },
    )
}
