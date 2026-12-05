package it.backlog.app.ui

import androidx.compose.foundation.background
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
import kotlinx.coroutines.launch

/** Testo della wiki con grassetti, corsivi e link toccabili (interni: si aprono nell'app; esterni: nel browser). */
@Composable
fun richText(r: Rich, onWiki: (String) -> Unit): AnnotatedString {
    val link = MaterialTheme.colorScheme.primary
    val uri = LocalUriHandler.current
    return remember(r, link) {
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
        b.toAnnotatedString()
    }
}

@Composable
fun BlockView(b: Block, onWiki: (String) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    when (b) {
        is Block.Heading -> Text(
            b.text, fontWeight = FontWeight.Bold, fontSize = when (b.level) { 1, 2 -> 21.sp; 3 -> 18.sp; else -> 16.sp },
            modifier = Modifier.padding(top = if (b.level <= 2) 18.dp else 10.dp, bottom = 2.dp),
        )
        is Block.Para -> Text(richText(b.rich, onWiki), fontSize = 15.sp, lineHeight = 22.sp)
        is Block.Bullet -> Row(Modifier.padding(start = (b.depth * 16).dp)) {
            Text(if (b.ordered) "${b.n}." else "•", modifier = Modifier.width(20.dp), color = muted)
            Text(richText(b.rich, onWiki), fontSize = 15.sp, lineHeight = 21.sp)
        }
        is Block.Quote -> Row(Modifier.padding(vertical = 4.dp)) {
            Box(Modifier.width(3.dp).heightIn(min = 20.dp).background(MaterialTheme.colorScheme.outline))
            Text(richText(b.rich, onWiki), fontStyle = FontStyle.Italic, modifier = Modifier.padding(start = 10.dp))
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
                        Text(richText(v, onWiki), fontSize = 13.5.sp)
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
                            richText(c, onWiki), fontSize = 13.sp, fontWeight = if (head) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.width(150.dp).padding(8.dp), maxLines = 6, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Pagina della wiki letta in modo nativo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WikiPageScreen(gameId: String, api: String, title: String, onBack: () -> Unit, onPage: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val data by guide.data(gameId).collectAsState()
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf<MediaWiki.Page?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var siteName by remember { mutableStateOf("") }
    var offlineNote by remember { mutableStateOf<String?>(null) }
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
            siteName = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { guide.wiki(api).site().name } }.getOrDefault("")
            guide.update(gameId) { d -> d.copy(recenti = (listOf(p.title) + d.recenti.filter { it != p.title }).take(15)) }
        } catch (e: Exception) {
            err = "Pagina non disponibile senza connessione. Per leggerla offline salvala con ★ quando sei connesso, oppure scarica tutta la wiki (scheda Wiki)."
        }
    }
    val saved = page?.title?.let { it in data.salvate } == true
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(page?.title ?: title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
            actions = {
                page?.let { p ->
                    IconButton({
                        val on = p.title !in data.salvate
                        scope.launch {
                            guide.update(gameId) { d -> d.copy(salvate = if (!on) d.salvate - p.title else listOf(p.title) + d.salvate) }
                            // la ★ salva anche la pagina sul telefono (con le immagini) per leggerla senza connessione
                            runCatching { guide.setOffline(api, p, on) }
                            offlineNote = if (on) "Salvata: si apre anche senza connessione" else null
                        }
                    }) { Icon(Icons.Filled.Star, if (saved) "Togli dalle salvate" else "Salva pagina", tint = if (saved) LocalPalette.current.star else MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
        )
    }) { pad ->
        val p = page
        when {
            err != null && p == null -> Column(Modifier.padding(pad).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(err!!)
                OutlinedButton({ retry++ }) { Text("Riprova") }
            }
            p == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            else -> LazyColumn(
                Modifier.padding(pad).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                offlineNote?.let { n -> item { Text("⬇ $n", fontSize = 12.sp, color = LocalPalette.current.done.fg) } }
                items(p.blocks) { b -> BlockView(b) { t -> onPage(t) } }
                item {
                    Spacer(Modifier.padding(8.dp))
                    Text("Da ${siteName.ifEmpty { "wiki" }} · testo con licenza della wiki (di solito CC BY-SA)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ uri.openUri(p.url) }) { Text("Apri la pagina originale") }
                }
            }
        }
    }
}
