package it.backlog.app.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import it.backlog.core.Game
import it.backlog.core.GameFilter
import it.backlog.core.GuideData
import it.backlog.core.GuideTopics
import it.backlog.core.MediaWiki
import it.backlog.core.NintendoEu
import it.backlog.core.SavedWeb
import it.backlog.core.WikiArticle
import it.backlog.core.WikiIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Guida di un gioco: scheda "Guida" (tutto quello che si legge)

/** "Guida": un punto solo per leggere. Argomenti e indice della wiki, pagine salvate e recenti, trama, altri siti. */
@Composable
internal fun ReadTab(
    g: Game, data: GuideData, searching: Boolean, onPage: (String, String) -> Unit, onCategory: (String, String) -> Unit, onRetry: () -> Unit, goSources: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val uri = LocalUriHandler.current
    val api = data.wikiApi
    var view by rememberSaveable { mutableIntStateOf(0) }
    // ---- ricerca
    var q by rememberSaveable { mutableStateOf("") }
    var hits by remember { mutableStateOf<GameFilter.Split<MediaWiki.SearchHit>?>(null) }
    var otherHits by remember(q) { mutableStateOf(false) }
    var hitsBusy by remember { mutableStateOf(false) }
    LaunchedEffect(api, q) {
        if (api == null || q.trim().length < 2) { hits = null; hitsBusy = false; return@LaunchedEffect }
        hitsBusy = true
        delay(400)
        hits = guide.search(api, g.id, q.trim())
        hitsBusy = false
    }
    // ---- argomenti: categorie e indice della wiki in un elenco solo
    var site by remember(api) { mutableStateOf<MediaWiki.Site?>(null) }
    var home by remember(api) { mutableStateOf<WikiIndex.Home?>(null) }
    var topics by remember(api) { mutableStateOf<List<GuideTopics.Found>?>(null) }
    var ready by remember(api) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var more by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(api, data.wikiTitle, data.titoloEn, retry) {
        if (api == null) return@LaunchedEffect
        ready = false
        val h = async { runCatching { guide.wikiHome(api, g) }.getOrNull() }
        val t = async { runCatching { guide.topics(api, g) }.getOrNull() }
        site = runCatching { withContext(Dispatchers.IO) { guide.wiki(api).site() } }.getOrNull()
        home = h.await() ?: home; topics = t.await() ?: topics; ready = true
    }
    val subjects = remember(home, topics) { WikiIndex.subjects(home?.cards.orEmpty(), topics.orEmpty()) }
    // ---- tutte le categorie
    var showAll by rememberSaveable { mutableStateOf(false) }
    var all by remember(api) { mutableStateOf<GameFilter.Split<String>?>(null) }
    var otherCats by remember(api) { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(showAll, api) { if (showAll && api != null && all == null) all = runCatching { guide.allCategories(api, g) }.getOrDefault(GameFilter.Split()) }
    // ---- trama (Wikipedia)
    var art by remember { mutableStateOf<WikiArticle?>(null) }
    var failed by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(setOf(0)) }
    LaunchedEffect(view == INFO, data.wikipediaIt, data.wikipediaEn) {
        if (view != INFO) return@LaunchedEffect
        failed = false
        val a = data.wikipediaIt?.let { runCatching { guide.article("it", it) }.getOrNull() }
            ?: data.wikipediaEn?.let { runCatching { guide.article("en", it) }.getOrNull() }
        art = a
        failed = a == null && (data.wikipediaIt != null || data.wikipediaEn != null)
    }
    // ---- altri siti
    var sites by rememberSaveable { mutableStateOf(false) }
    val enc = { s: String -> NintendoEu.enc(s) }
    var wikiUrl by remember(data.wikiApi, data.wikiTitle) { mutableStateOf<String?>(null) }
    LaunchedEffect(data.wikiApi, data.wikiTitle) {
        val a = data.wikiApi ?: return@LaunchedEffect
        wikiUrl = runCatching { withContext(Dispatchers.IO) { guide.wiki(a).let { w -> w.pageUrl(data.wikiTitle ?: w.site().mainPage) } } }.getOrNull()
    }
    val links = buildList {
        data.wikipediaIt?.let { add("Wikipedia (italiano)" to "https://it.wikipedia.org/wiki/" + it.replace(' ', '_')) }
        data.wikipediaEn?.let { add("Wikipedia (inglese)" to "https://en.wikipedia.org/wiki/" + it.replace(' ', '_')) }
        wikiUrl?.let { add("Wiki del gioco" to it) }
        data.sitoUfficiale?.let { add("Sito ufficiale" to it) }
        g.hltb?.id?.let { add("HowLongToBeat" to "https://howlongtobeat.com/game/$it") }
        g.steamId?.let { add("Pagina Steam" to "https://store.steampowered.com/app/$it") }
        add("Video guide su YouTube" to "https://www.youtube.com/results?search_query=" + enc("${g.titolo} guida"))
        add("Guide e soluzioni (ricerca web)" to "https://www.google.com/search?q=" + enc("${g.titolo} guida soluzione"))
        add("Mappe interattive (ricerca web)" to "https://www.google.com/search?q=" + enc("${g.titolo} mappa interattiva"))
        add("Discussioni su Reddit" to "https://www.reddit.com/search/?q=" + enc(g.titolo))
    }
    // pagine web salvate dal browser interno (le mappe stanno in Mappe)
    val web by app.offline.webPages.collectAsState()
    val mapLinks = webMapLinks(data).map { it.url }
    val webHere = SavedWeb.ofGame(web, g.id, mapLinks + data.wikiWeb.map { it.url }).filter { !SavedWeb.isMap(it, mapLinks) }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (api != null) item {
            OutlinedTextField(
                q, { q = it }, placeholder = { Text("Cerca nella wiki…") }, singleLine = true, shape = RoundedCornerShape(26.dp),
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Filled.Clear, "Cancella") } },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (api != null && q.trim().length >= 2) {
            val h = hits
            if (hitsBusy) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Hint("Cerco le pagine di questo gioco…") } }
            if (h != null) {
                if (h.all.isEmpty()) item { Hint("Nessun risultato.") }
                else if (h.shown.isEmpty()) item { Hint("Niente su questo gioco: la wiki ha trovato solo pagine di altri giochi.") }
                items(h.mine) { r -> PageRow(r.title, r.snippet) { onPage(api, r.title) } }
                if (h.general.isNotEmpty()) item { GeneralHeader() }
                items(h.general) { r -> PageRow(r.title, r.snippet) { onPage(api, r.title) } }
                if (h.others.isNotEmpty()) item { OthersToggle(h.others.size, otherHits) { otherHits = !otherHits } }
                if (otherHits) items(h.others) { r -> PageRow(r.title, r.snippet) { onPage(api, r.title) } }
            }
            return@LazyColumn
        }
        item { Choices(listOf("Argomenti", "★ Salvate", "Recenti", "Trama e info"), view) { view = it } }
        when (view) {
            SAVED -> {
                if (api != null) items(data.salvate, key = { "s$it" }) { t -> PageRow(t, null) { onPage(api, t) } }
                if (webHere.isNotEmpty()) item { SectionCard { Column { Text("Pagine web salvate", fontWeight = FontWeight.Bold); SavedWebList(webHere) { app.offline.removeWeb(it.url) } } } }
                if (data.salvate.isEmpty() && webHere.isEmpty()) item { Hint("Ancora niente. Tocca ★ in una pagina della wiki, o \"Salva per leggere offline\" in un sito: la ritrovi qui anche senza connessione.") }
            }
            RECENT -> {
                if (api != null) items(data.recenti.take(30), key = { "r$it" }) { t -> PageRow(t, if (t in data.salvate) "★ salvata" else null) { onPage(api, t) } }
                if (data.recenti.isEmpty()) item { Hint("Qui trovi le ultime pagine che hai aperto.") }
            }
            INFO -> {
                home?.takeIf { it.page != null }?.let { hm -> if (api != null) item { GamePageCard(hm) { t -> onPage(api, t) } } }
                val a = art
                if (a == null) {
                    item {
                        SectionCard {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                when {
                                    searching -> Hint("Cerco il gioco su Wikidata e Wikipedia…")
                                    failed -> Hint("Wikipedia non risponde: controlla la connessione.")
                                    data.fontiCercate -> Hint("Non ho trovato una voce di Wikipedia per questo gioco. ")
                                    else -> Hint("Wikipedia o le wiki non hanno risposto. Riprovo la prossima volta che apri la guida, oppure tocca \"Cerca di nuovo\".")
                                }
                                if (!searching) OutlinedButton(onRetry) { Text("Cerca di nuovo") }
                            }
                        }
                    }
                } else {
                    a.image?.let { item { AsyncImage(it, a.title, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp))) } }
                    item { Text(a.title, fontWeight = FontWeight.Bold, fontSize = 22.sp) }
                    a.sections.forEachIndexed { i, (name, body) ->
                        item(key = "s$i") {
                            Column(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth().clickable { open = if (i in open) open - i else open + i }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(name, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                                    Text(if (i in open) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (i in open) Text(body, fontSize = 15.sp, lineHeight = 22.sp)
                                HorizontalDivider(Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                    item {
                        Hint("Testo da Wikipedia (${a.lang}), licenza CC BY-SA.")
                        TextButton({ uri.openUri(a.url) }) { Text("Apri la voce su Wikipedia") }
                    }
                }
            }
            else -> {
                if (api == null) item {
                    SectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(if (searching) "Cerco la wiki del gioco…" else "Nessuna wiki da leggere nell'app", fontWeight = FontWeight.Bold)
                            if (!searching) {
                                Hint("Non l'ho trovata da solo: puoi indicarla tu in Fonti. Intanto trovi guide e video in Altri siti, qui sotto.")
                                Button(goSources) { Text("Vai a Fonti") }
                            }
                        }
                    }
                } else {
                    home?.page?.let { p -> item(key = "page") { GoRow(p, "La pagina del gioco sulla wiki") { onPage(api, p) } } }
                    when {
                        subjects.main.isNotEmpty() -> {
                            items(subjects.main.chunked(2)) { row -> SubjectRow(row, data, api, false, onPage, onCategory) }
                            if (more) {
                                if (subjects.more.isNotEmpty()) item {
                                    Heading("Altri argomenti", Modifier.padding(top = 6.dp))
                                    Hint("Il resto dell'indice della wiki. Se copre più giochi, trovi prima le pagine di questo.")
                                }
                                items(subjects.more.chunked(2)) { row -> SubjectRow(row, data, api, true, onPage, onCategory) }
                                val alts = topics.orEmpty().flatMap { f -> f.alternatives.take(3).map { it.first } }.distinct()
                                if (alts.isNotEmpty()) item {
                                    Hint("Categorie simili")
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        alts.forEach { c -> AssistChip(onClick = { onCategory(api, c) }, label = { Text(c, maxLines = 1) }) }
                                    }
                                }
                            }
                            if (subjects.more.isNotEmpty()) item { TextButton({ more = !more }) { Text(if (more) "Mostra meno argomenti" else "Altri ${subjects.more.size} argomenti") } }
                        }
                        !ready -> item { Loading("Leggo gli argomenti della wiki…") }
                        home == null && topics == null -> item {
                            Hint("Non riesco a leggere la wiki: controlla la connessione. Le pagine salvate si aprono lo stesso.")
                            TextButton({ retry++ }) { Text("Riprova") }
                        }
                        else -> item { Hint("Non ho riconosciuto argomenti in questa wiki: usa la ricerca o tutte le categorie.") }
                    }
                    item(key = "all") { GoRow(if (showAll) "Nascondi le categorie" else "Tutte le categorie", if (showAll) null else "L'elenco completo della wiki") { showAll = !showAll } }
                    if (showAll) {
                        item { OutlinedTextField(filter, { filter = it }, placeholder = { Text("Filtra le categorie") }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth()) }
                        val l = all
                        if (l == null) item { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                        else {
                            fun List<String>.pick() = filter { c -> filter.isBlank() || c.contains(filter.trim(), true) }.take(200)
                            items(l.shown.pick()) { c -> PageRow(c, null) { onCategory(api, c) } }
                            val rest = l.others.pick()
                            if (rest.isNotEmpty()) item { OthersToggle(rest.size, otherCats) { otherCats = !otherCats } }
                            if (otherCats) items(rest) { c -> PageRow(c, null) { onCategory(api, c) } }
                        }
                    }
                    site?.mainPage?.let { m -> if (showAll) item { TextButton({ onPage(api, m) }) { Text("Apri la pagina principale della wiki") } } }
                }
                val showSites = sites || api == null
                item(key = "sites") { GoRow(if (sites) "Nascondi gli altri siti" else "Altri siti", "Guide, video e discussioni: si aprono dentro l'app") { sites = !sites } }
                if (showSites) {
                    items(data.wikiWeb, key = { "w" + it.url }) { l -> PageRow(l.nome, l.url.removePrefix("https://").removePrefix("www.").take(60)) { uri.openUri(l.url) } }
                    items(links, key = { "l" + it.first }) { (name, url) -> PageRow(name, url.removePrefix("https://").take(60)) { uri.openUri(url) } }
                }
                if (api != null) item { TextButton(goSources) { Text("Fonte: ${site?.name ?: api.substringAfter("://").substringBefore('/')} · Cambia o scarica") } }
            }
        }
    }
}

private const val SAVED = 1
private const val RECENT = 2
private const val INFO = 3

/** Due argomenti affiancati. [detail]: mostra anche il titolo usato dalla wiki, per distinguere quelli che si somigliano. */
@Composable
private fun SubjectRow(row: List<WikiIndex.Card>, data: GuideData, api: String, detail: Boolean, onPage: (String, String) -> Unit, onCategory: (String, String) -> Unit) {
    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { c ->
            val one = c.single
            val topic = c.topic
            val done = data.checklist.filter { it.gruppo == if (one != null && one.category) one.target else c.title }
            SectionCard(Modifier.weight(1f).fillMaxHeight().clickable {
                if (one == null) onCategory(api, INDEX_CARD + c.title) else if (one.category) onCategory(api, one.target) else onPage(api, one.target)
            }) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(topic?.emoji ?: if (one != null && !one.category) "📄" else "📚", fontSize = 24.sp)
                    Text(topic?.label ?: c.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (detail && topic != null) Text(c.title, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Hint(if (c.size > 0) "${c.size} pagine" else if (one == null) "${c.entries.size} voci" else if (one.category) "Categoria" else "Pagina")
                    if (done.isNotEmpty()) Text("✓ ${done.count { it.fatto }}/${done.size} in checklist", fontSize = 12.sp, color = LocalPalette.current.done.fg)
                }
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

/** La pagina del gioco in breve: immagine, introduzione, dati principali e sezioni da aprire direttamente. */
@Composable
private fun GamePageCard(h: WikiIndex.Home, onOpen: (String) -> Unit) {
    val page = h.page ?: return
    var full by rememberSaveable(page) { mutableStateOf(false) }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            h.image?.let { AsyncImage(it, page, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 200.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(page) }) }
            Text(page, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (h.intro.isNotBlank()) Text(h.intro, fontSize = 14.sp, lineHeight = 20.sp, maxLines = if (full) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { full = !full })
            if (full) h.facts.forEach { (k, v) ->
                Row {
                    Text(k, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
                    Text(v, fontSize = 13.sp)
                }
            }
            if (h.sections.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                h.sections.forEach { t -> androidx.compose.material3.AssistChip(onClick = { onOpen("$page#$t") }, label = { Text(t, maxLines = 1) }) }
            }
            Row {
                TextButton({ onOpen(page) }) { Text("Leggi la pagina") }
                TextButton({ full = !full }) { Text(if (full) "Mostra meno" else "Mostra di più") }
            }
        }
    }
}
