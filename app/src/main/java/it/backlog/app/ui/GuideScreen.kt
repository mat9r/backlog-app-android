package it.backlog.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import it.backlog.app.BacklogApp
import it.backlog.app.work.WikiDownloadWorker
import it.backlog.app.data.GuideRepo
import it.backlog.core.CheckItem
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.MapFinder
import it.backlog.core.MediaWiki
import it.backlog.core.MapSites
import it.backlog.core.NintendoEu
import it.backlog.core.SteamAchievements
import it.backlog.core.SteamLibrary
import it.backlog.core.SavedLink
import it.backlog.core.SavedWeb
import it.backlog.core.GameFilter
import it.backlog.core.GuideTopics
import it.backlog.core.PlayTime
import it.backlog.core.Sessione
import it.backlog.core.VoceDiario
import it.backlog.core.WikiArticle
import it.backlog.core.WikiIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val TABS = listOf("Panoramica", "Esplora", "Wiki", "Mappe", "Progressi", "Diario", "Link")

/** Guida di un gioco: Wikipedia, wiki del gioco, mappe interattive, checklist e obiettivi, link utili. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(gameId: String, onBack: () -> Unit, onPage: (String, String) -> Unit, onMap: (String, String) -> Unit, onPersonalMap: (String) -> Unit, onCategory: (String, String) -> Unit = { _, _ -> }, onSearch: () -> Unit = {}, startTab: Int = 0) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val games by app.repo.games.collectAsState(initial = null)
    val g = games?.firstOrNull { it.id == gameId }
    val data by guide.data(gameId).collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(g?.id) {
        if (g != null && (!data.fontiCercate || data.fontiVersione < GuideRepo.SOURCES_VERSION)) { searching = true; runCatching { guide.ensureSources(g) }; searching = false }
    }
    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text(g?.titolo?.let { "Guida · $it" } ?: "Guida", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
                actions = { IconButton(onSearch) { Icon(Icons.Filled.Search, "Cerca nella guida") } },
            )
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                TABS.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            SessionBar()
        }
    }) { pad ->
        if (g == null) { Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> Overview(g, data, searching) { scope.launch { searching = true; runCatching { guide.ensureSources(g, force = true) }; searching = false } }
                1 -> ExploreTab(g, data, searching, onCategory) { tab = 2 }
                2 -> WikiTab(g, data, searching, onPage, onCategory)
                3 -> MapsTab(g, data, onMap, onPersonalMap)
                4 -> ProgressTab(g, data, onPage)
                5 -> DiaryTab(g, data)
                else -> LinksTab(g, data)
            }
        }
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

// ---------------------------------------------------------------- Panoramica
@Composable
private fun Overview(g: Game, data: GuideData, searching: Boolean, onRetry: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val uri = LocalUriHandler.current
    var art by remember { mutableStateOf<WikiArticle?>(null) }
    var failed by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(setOf(0)) }
    LaunchedEffect(data.wikipediaIt, data.wikipediaEn) {
        failed = false
        val a = data.wikipediaIt?.let { runCatching { guide.article("it", it) }.getOrNull() }
            ?: data.wikipediaEn?.let { runCatching { guide.article("en", it) }.getOrNull() }
        art = a
        failed = a == null && (data.wikipediaIt != null || data.wikipediaEn != null)
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val a = art
        if (a == null) {
            item {
                SectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            searching -> Hint("Cerco il gioco su Wikidata e Wikipedia…")
                            failed -> Hint("Wikipedia non risponde: controlla la connessione.")
                            data.fontiCercate -> Hint("Non ho trovato una voce di Wikipedia per questo gioco. Puoi comunque usare le schede Wiki, Mappe e Progressi.")
                            else -> Hint("Wikipedia o le wiki non hanno risposto. Riprovo la prossima volta che apri la guida, oppure tocca «Cerca di nuovo».")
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
}

// ---------------------------------------------------------------- Wiki
@Composable
private fun WikiTab(g: Game, data: GuideData, searching: Boolean, onPage: (String, String) -> Unit, onCategory: (String, String) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val api = data.wikiApi
    var site by remember(api) { mutableStateOf<MediaWiki.Site?>(null) }
    var changing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var webMsg by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<GameFilter.Split<MediaWiki.SearchHit>?>(null) }
    var otherHits by remember(q) { mutableStateOf(false) }
    var hitsBusy by remember { mutableStateOf(false) }
    var home by remember(api) { mutableStateOf<WikiIndex.Home?>(null) }
    var homeFailed by remember(api) { mutableStateOf(false) }
    var homeRetry by remember { mutableIntStateOf(0) }
    LaunchedEffect(api, data.wikiTitle, data.titoloEn, homeRetry) {
        if (api == null) return@LaunchedEffect
        homeFailed = false
        val r = runCatching { guide.wikiHome(api, g) }
        home = r.getOrNull() ?: home; homeFailed = r.isFailure
    }
    LaunchedEffect(api) { site = api?.let { a -> runCatching { withContext(Dispatchers.IO) { guide.wiki(a).site() } }.getOrNull() } }
    LaunchedEffect(api, q) {
        if (api == null || q.trim().length < 2) { hits = null; hitsBusy = false; return@LaunchedEffect }
        hitsBusy = true
        delay(400)
        hits = guide.search(api, g.id, q.trim())
        hitsBusy = false
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        webMsg?.let { m -> item { Text(m, fontSize = 13.sp, color = LocalPalette.current.done.fg) } }
        if (api == null || changing) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scegli la wiki del gioco", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (api == null) Hint(if (searching) "Cerco la wiki del gioco…" else "Non ho trovato da solo una wiki da leggere nell'app. Incolla l'indirizzo di una wiki o di un sito-guida (anche una pagina qualsiasi): se non si può leggere qui, si aprirà nel browser interno.")
                    OutlinedTextField(url, { url = it }, placeholder = { Text("es. hollowknight.fandom.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({
                            busy = true; msg = null
                            scope.launch {
                                val r = runCatching { guide.setWiki(g.id, url) }.getOrNull()
                                busy = false
                                when (r) {
                                    null -> msg = "Indirizzo non valido: controllalo."
                                    is GuideRepo.WikiAdded.Native -> { changing = false; url = ""; msg = null }
                                    is GuideRepo.WikiAdded.Web -> { changing = false; url = ""; webMsg = "\"${r.link.nome}\" non si può leggere nell'app: l'ho aggiunta alle Altre wiki, si apre nel browser interno." }
                                }
                            }
                        }, enabled = url.isNotBlank() && !busy) { Text(if (busy) "Controllo…" else "Usa questa wiki") }
                        OutlinedButton({ uri.openUri("https://community.fandom.com/wiki/Special:SearchCommunity?query=" + NintendoEu.enc(g.titolo)) }) { Text("Cerca su Fandom") }
                    }
                    msg?.let { Text(it, color = LocalPalette.current.danger, fontSize = 13.sp) }
                    if (changing) TextButton({ changing = false }) { Text("Annulla") }
                }
            }
        }
        if (api != null && !changing) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(site?.name ?: "Wiki", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Hint(site?.base?.removePrefix("https://") ?: api.removePrefix("https://").removeSuffix("/api.php"))
                    }
                    TextButton({ changing = true }) { Text("Cambia") }
                }
                val others = (listOf(api) + data.wikiTrovate).distinct()
                if (others.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    others.forEach { a ->
                        val host = runCatching { java.net.URI(a).host }.getOrDefault(a)
                        val label = when {
                            host.endsWith(".wiki.gg") -> host.removeSuffix(".wiki.gg") + " · wiki.gg"
                            host.endsWith(".fandom.com") -> host.removeSuffix(".fandom.com") + " · Fandom"
                            else -> host
                        }
                        androidx.compose.material3.FilterChip(a == api, { scope.launch { guide.update(g.id) { it.copy(wikiApi = a, wikiScelta = true, wikiTitle = if (a == it.wikiApi) it.wikiTitle else it.wikiVerificate.firstOrNull { w -> w.api == a }?.pagina) } } }, label = { Text(label) })
                    }
                }
            }
            item {
                OutlinedTextField(
                    q, { q = it }, placeholder = { Text("Cerca nella wiki (boss, oggetti, zone…)") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton({ q = "" }) { Icon(Icons.Filled.Clear, "Cancella") } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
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
            } else if (!hitsBusy) {
                val hm = home
                when {
                    hm != null -> {
                        if (hm.page != null) item { GamePageCard(hm) { t -> onPage(api, t) } }
                        val (series, mine) = hm.cards.partition { it.ofSeries }
                        if (mine.isNotEmpty()) item {
                            Text("Indice della wiki", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 6.dp))
                            Hint("Gli argomenti scelti da chi scrive la wiki. Tocca una scheda per sfogliarla, leggerla o farne una checklist.")
                        }
                        items(mine.chunked(2)) { row -> IndexRow(row, data, api, onPage, onCategory) }
                        if (series.isNotEmpty()) item {
                            Text(if (mine.isEmpty()) "Indice della wiki" else "Di tutta la wiki", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                            Hint("Questa wiki copre più giochi: quando apri un argomento trovi prima le pagine di questo gioco, le altre restano nascoste.")
                        }
                        items(series.chunked(2)) { row -> IndexRow(row, data, api, onPage, onCategory) }
                        if (hm.cards.isEmpty()) item { Hint("Questa wiki non ha un indice che so leggere: usa la ricerca qui sopra o la scheda Esplora.") }
                    }
                    homeFailed -> item {
                        Hint("Non riesco a leggere l'indice della wiki: controlla la connessione. Le pagine salvate si aprono lo stesso.")
                        TextButton({ homeRetry++ }) { Text("Riprova") }
                    }
                    else -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Leggo l'indice della wiki…") } }
                }
                item {
                    val main = site?.mainPage
                    if (main != null) TextButton({ onPage(api, main) }) { Text("Apri la pagina principale della wiki") }
                }
                if (data.salvate.isNotEmpty()) {
                    item { Text("Pagine salvate ★", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                    items(data.salvate) { t -> PageRow(t, null) { onPage(api, t) } }
                }
                if (data.recenti.isNotEmpty()) {
                    item { Text("Aperte di recente", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                    items(data.recenti.filter { it !in data.salvate }.take(10)) { t -> PageRow(t, null) { onPage(api, t) } }
                }
                item { Hint("Le pagine si leggono nell'app; quelle già aperte restano disponibili anche senza rete. Tocca ★ in una pagina per salvarla qui.") }
                item { OfflineCard(g, api, site?.name) }
            }
        }
        if (data.wikiWeb.isNotEmpty()) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Altre wiki e guide", fontWeight = FontWeight.Bold)
                    Hint("Siti che non si possono leggere nell'app: si aprono nel browser interno.")
                    data.wikiWeb.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { uri.openUri(l.url) }.padding(vertical = 4.dp)) {
                                Text(l.nome, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(l.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ scope.launch { guide.update(g.id) { d -> d.copy(wikiWeb = d.wikiWeb.filter { it.url != l.url }) } } }) { Icon(Icons.Filled.Clear, "Togli") }
                        }
                    }
                    if (api != null) TextButton({ changing = true }) { Text("+ Aggiungi un'altra wiki") }
                }
            }
        }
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

/** Sulle wiki di serie: da qui in poi pagine che la wiki non assegna a un gioco preciso. */
@Composable
internal fun GeneralHeader() = Column(Modifier.padding(top = 8.dp)) {
    Text("Senza un gioco indicato", fontWeight = FontWeight.SemiBold)
    Hint("La wiki non dice di quale gioco parlano: spesso valgono per tutta la serie.")
}

@Composable
internal fun OthersToggle(n: Int, open: Boolean, onClick: () -> Unit) = TextButton(onClick) {
    Text(if (open) "Nascondi quelle di altri giochi" else if (n == 1) "Mostra anche 1 pagina di altri giochi" else "Mostra anche $n pagine di altri giochi")
}

/** Due schede dell'indice affiancate, come in Esplora. */
@Composable
private fun IndexRow(row: List<WikiIndex.Card>, data: GuideData, api: String, onPage: (String, String) -> Unit, onCategory: (String, String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        row.forEach { c ->
            val one = c.single
            val topic = c.topic
            val group = if (one != null && one.category) one.target else c.title
            val done = data.checklist.filter { it.gruppo == group }
            SectionCard(Modifier.weight(1f).clickable {
                if (one == null) onCategory(api, INDEX_CARD + c.title) else if (one.category) onCategory(api, one.target) else onPage(api, one.target)
            }) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(topic?.emoji ?: if (one != null && !one.category) "📄" else "📚", fontSize = 24.sp)
                    Text(topic?.label ?: c.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (topic != null) Text(c.title, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (one == null) "${c.entries.size} voci" else if (one.category) "Categoria" else "Pagina", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (done.isNotEmpty()) Text("✓ ${done.count { it.fatto }}/${done.size} in checklist", fontSize = 12.sp, color = LocalPalette.current.done.fg)
                }
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun PageRow(title: String, snippet: String?, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            snippet?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

// ---------------------------------------------------------------- Mappe
@Composable
private fun MapsTab(g: Game, data: GuideData, onMap: (String, String) -> Unit, onPersonalMap: (String) -> Unit) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val guide = (ctx.applicationContext as BacklogApp).guide
    val scope = rememberCoroutineScope()
    val api = data.wikiApi
    // mappe interattive di tutte le wiki trovate per il gioco: api -> (nome della wiki, mappe) ; null = in caricamento
    val apis = (listOfNotNull(api) + data.wikiTrovate).distinct()
    var byWiki by remember(apis) { mutableStateOf<Map<String, Pair<String, List<MapFinder.Info>>>?>(null) }
    var failed by remember(apis) { mutableStateOf(false) }
    var otherMaps by remember(apis) { mutableStateOf(false) }
    LaunchedEffect(apis) {
        if (apis.isEmpty()) { byWiki = emptyMap(); return@LaunchedEffect }
        val res = LinkedHashMap<String, Pair<String, List<MapFinder.Info>>>()
        var anyOk = false
        for (a in apis) {
            val name = guide.siteName(a) ?: continue
            val r = runCatching { guide.mapList(a, g) }
            if (r.isSuccess) anyOk = true
            res[a] = name to r.getOrDefault(emptyList())
        }
        byWiki = res; failed = !anyOk
    }
    // ricerca delle mappe in tutte le wiki (anche nuove: Fandom, wiki.gg)
    var searchingMaps by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<GuideRepo.WikiMaps>?>(null) }
    // creazione di una mappa personale
    var chooser by remember { mutableStateOf(false) }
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
    // Map Genie
    var mgAsk by remember { mutableStateOf(false) }
    var sitesBusy by remember { mutableStateOf(false) }
    // la prima volta si cercano da soli i siti di mappe
    // (e di nuovo quando un aggiornamento dell'app aggiunge altri siti); prima servono le fonti, che danno il titolo inglese
    LaunchedEffect(g.id, data.fontiVersione) {
        if (data.fontiVersione >= GuideRepo.SOURCES_VERSION && data.mappeVersione < MapSites.VERSION) { sitesBusy = true; runCatching { guide.findMapSites(g) }; sitesBusy = false }
    }
    var mgUrl by remember { mutableStateOf("") }
    var mgName by remember { mutableStateOf("") }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // ---- mappe personali
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Le tue mappe", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                Button({ chooser = true }, enabled = !creating) { Text(if (creating) "Creo…" else "+ Nuova mappa") }
            }
            Hint("Su uno screenshot della mappa del gioco o su un'immagine della wiki: tieni premuto un punto per aggiungere boss, collezionabili, note…")
            createErr?.let { Text(it, color = LocalPalette.current.danger, fontSize = 13.sp) }
        }
        items(data.mappe, key = { "pm" + it.id }) { pm ->
            val f = data.trovati[pm.foundKey].orEmpty().size
            PageRow(pm.nome, "${pm.segnaposti.size} segnaposti" + if (f > 0) " · $f trovati" else "") { onPersonalMap(pm.id) }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 6.dp)) }
        // ---- mappe interattive delle wiki (Fandom, wiki.gg…)
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Mappe interattive delle wiki", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                OutlinedButton({
                    searchingMaps = true
                    scope.launch { found = runCatching { guide.searchMaps(g) }.getOrDefault(emptyList()); searchingMaps = false }
                }, enabled = !searchingMaps) { Text(if (searchingMaps) "Cerco…" else "Cerca mappe") }
            }
            Hint("\"Cerca mappe\" controlla le wiki del gioco su Fandom e wiki.gg (mappe con segnaposti e immagini di mappa) e ${MapSites.SITE_COUNT} siti di mappe. Apri una mappa e tocca \"Copia\" per averla tra le tue, con tutti i segnaposti da modificare.")
        }
        val bw = byWiki
        when {
            apis.isEmpty() && !searchingMaps -> item { Hint("Nessuna wiki trovata finora: prova \"Cerca mappe\" o scegli una wiki nella scheda Wiki.") }
            bw == null -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Leggo le mappe delle wiki…") } }
            failed -> item { Hint("Non riesco a leggere le wiki: controlla la connessione.") }
            bw.values.all { it.second.isEmpty() } -> item { Hint("Le wiki trovate non hanno mappe interattive: crea una mappa tua con \"+ Nuova mappa\", anche da un'immagine della wiki.") }
            else -> bw.forEach { (a, pair) ->
                val (name, list) = pair
                if (list.isEmpty()) return@forEach
                item(key = "wh$a") { Text(name, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 4.dp)) }
                val mine = list.filter { it.ofGame || data.trovati[it.title] != null }
                val others = list - mine.toSet()
                items(if (otherMaps) mine + others else mine, key = { "wm$a|${it.title}" }) { m ->
                    val t = m.title
                    val n = data.trovati[t].orEmpty().size
                    val sub = if (n > 0) "$n di ${m.markers} segnaposti trovati" else "${m.markers} segnaposti"
                    PageRow(t.substringAfterLast(':').substringAfterLast('/'), if (m in others) "$sub · forse di un altro gioco" else sub) { onMap(a, t) }
                }
                if (others.isNotEmpty()) item(key = "wo$a") {
                    TextButton({ otherMaps = !otherMaps }) { Text(if (otherMaps) "Nascondi le mappe degli altri giochi della serie" else "Altre ${others.size} mappe della serie, forse di altri giochi") }
                }
            }
        }
        // ---- immagini di mappa trovate con "Cerca mappe"
        found?.let { res ->
            val imgs = res.flatMap { w -> w.images.map { w.name to it } }
            item(key = "imgs") {
                Text("Immagini di mappa trovate", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                if (imgs.isEmpty()) Hint("Nessuna immagine di mappa trovata nelle wiki.")
                else Hint("Tocca un'immagine per farne una mappa personale su cui mettere i tuoi segnaposti.")
            }
            items(imgs.chunked(3)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (wname, w) ->
                        Column(Modifier.weight(1f).clickable { pendingWiki = w }) {
                            AsyncImage(w.thumb, w.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp, max = 84.dp).clip(RoundedCornerShape(6.dp)))
                            Text(w.title.substringBeforeLast('.'), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(wname, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 6.dp)) }
        // ---- siti di mappe (MapSites.SITES), mappe dedicate alla serie e link salvati
        item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mappe dai siti specializzati", fontWeight = FontWeight.Bold)
                    Hint("Map Genie, Wand, IGN Maps, Mapmaster, GameMaps, Fextralife e altri, più le mappe dedicate alla serie quando esistono: si aprono dentro l'app con il sito originale, quindi restano il tuo account e i progressi salvati lì.")
                    val links = webMapLinks(data)
                    if (links.isEmpty()) Hint(if (sitesBusy) "Cerco il gioco su ${MapSites.SITE_COUNT} siti di mappe…" else "Nessuna pagina trovata finora.")
                    links.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { uri.openUri(l.url) }.padding(vertical = 4.dp)) {
                                Text(l.nome, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(l.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({
                                scope.launch {
                                    guide.update(g.id) { d ->
                                        d.copy(mappeWeb = d.mappeWeb.filter { it.url != l.url }, mapGenieMappe = d.mapGenieMappe.filter { it.url != l.url }, mapGenie = d.mapGenie?.takeIf { it != l.url })
                                    }
                                }
                            }) { Icon(Icons.Filled.Clear, "Togli") }
                        }
                    }
                    // salvate dal browser interno: si aprono anche senza connessione
                    val offline = (ctx.applicationContext as BacklogApp).offline
                    val allSaved by offline.webPages.collectAsState()
                    val savedHere = SavedWeb.ofGame(allSaved, g.id, links.map { it.url } + data.wikiWeb.map { it.url })
                    if (savedHere.isNotEmpty()) {
                        Text("Salvate offline", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                        Hint("Delle mappe interattive resta l'immagine della zona salvata, con i segnalini che si vedevano. Tocca \"+ Segnaposti\" per farne una mappa tua, con segnaposti da toccare e segnare come trovati.")
                        SavedWebList(savedHere, onPins = { w, f ->
                            scope.launch {
                                runCatching { guide.createMap(g.id, w.title.take(60), android.net.Uri.fromFile(java.io.File(f)), null) }
                                    .onSuccess { onPersonalMap(it.id) }
                                    .onFailure { android.widget.Toast.makeText(ctx, "Non riesco a usare questa immagine.", android.widget.Toast.LENGTH_LONG).show() }
                            }
                        }) { offline.removeWeb(it.url) }
                    } else if (links.isNotEmpty()) Hint("Per averle senza connessione: apri una mappa, inquadra la zona e tocca ⋮ → Salva per leggere offline.")
                    val status by guide.mapSiteStatus.collectAsState()
                    status[g.id]?.let { rs ->
                        val missing = rs.filter { it.link == null && it.status != MapSites.UNREACHABLE }.joinToString { it.site }
                        val silent = rs.filter { it.status == MapSites.UNREACHABLE }.joinToString { it.site }
                        if (missing.isNotEmpty()) Text("Non hanno questo gioco: $missing", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (silent.isNotEmpty()) Text("Non hanno risposto (riprova più tardi): $silent", fontSize = 12.sp, color = LocalPalette.current.danger)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ sitesBusy = true; scope.launch { guide.findMapSites(g); sitesBusy = false } }, enabled = !sitesBusy) {
                            Text(if (sitesBusy) "Cerco…" else "Cerca sui siti di mappe")
                        }
                        OutlinedButton({ uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("${data.titoloEn ?: g.titolo} interactive map")) }) { Text("Cerca sul web") }
                        // Gamer Guides ha molte mappe ma non permette all'app di controllare quali: si cerca con Google
                        OutlinedButton({ uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("site:gamerguides.com ${data.titoloEn ?: g.titolo} maps")) }) { Text("Cerca su Gamer Guides") }
                    }
                    TextButton({ mgAsk = !mgAsk }) { Text(if (mgAsk) "Chiudi" else "+ Salva il link di una mappa") }
                    if (mgAsk) {
                        Hint("Apri la mappa che ti serve (anche dalla ricerca sul web), copia l'indirizzo dal menu ⋮ → Condividi link e incollalo qui.")
                        OutlinedTextField(mgName, { mgName = it }, label = { Text("Nome (es. Wand – Azuria)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(mgUrl, { mgUrl = it.trim() }, label = { Text("Indirizzo") }, placeholder = { Text("https://…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button({
                            val host = runCatching { java.net.URI(mgUrl).host.removePrefix("www.") }.getOrDefault("")
                            val l = SavedLink(mgName.trim().ifEmpty { host + " – " + mgUrl.trimEnd('/').substringAfterLast('/') }, mgUrl)
                            scope.launch { guide.update(g.id) { d -> d.copy(mapGenieMappe = d.mapGenieMappe + l) } }
                            mgAsk = false; mgName = ""; mgUrl = ""
                        }, enabled = mgUrl.startsWith("https://")) { Text("Salva") }
                    }
                }
            }
        }
    }

    if (chooser) androidx.compose.material3.AlertDialog(
        onDismissRequest = { chooser = false },
        title = { Text("Nuova mappa") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Hint("Il modo migliore è uno screenshot della mappa del gioco (sulla console: tasto cattura, poi trasferiscilo sul telefono).")
                OutlinedButton({ chooser = false; gallery.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }, Modifier.fillMaxWidth()) {
                    Text("Screenshot o foto dalla galleria")
                }
                OutlinedButton({ chooser = false; wikiPicker = true }, Modifier.fillMaxWidth(), enabled = api != null) { Text("Immagine di mappa dalla wiki") }
                if (api == null) Hint("Per le immagini della wiki scegli prima la wiki nella scheda Wiki.")
            }
        },
        confirmButton = {}, dismissButton = { TextButton({ chooser = false }) { Text("Annulla") } },
    )
    if (wikiPicker && api != null) WikiImagePicker(g, api, onDismiss = { wikiPicker = false }) { img -> wikiPicker = false; pendingWiki = img }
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

/** Griglia delle immagini di mappa trovate nella wiki. */
@Composable
private fun WikiImagePicker(g: Game, api: String, onDismiss: () -> Unit, onPick: (MediaWiki.WikiImage) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    var imgs by remember { mutableStateOf<List<MediaWiki.WikiImage>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(api) { val r = runCatching { guide.wikiMapImages(api, g) }; imgs = r.getOrNull(); failed = r.isFailure }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Immagini di mappe nella wiki") },
        text = {
            val l = imgs
            when {
                failed -> Hint("La wiki non risponde: controlla la connessione.")
                l == null -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Cerco…") }
                l.isEmpty() -> Hint("Nessuna immagine di mappa trovata in questa wiki.")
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

// ---------------------------------------------------------------- Progressi
@Composable
private fun ProgressTab(g: Game, data: GuideData, onPage: (String, String) -> Unit) {
    var collapsed by remember { mutableStateOf(setOf<String>()) }
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var ach by remember { mutableStateOf<List<SteamAchievements.Ach>?>(null) }
    var achErr by remember { mutableStateOf<String?>(null) }
    var achBusy by remember { mutableStateOf(false) }
    var showLocked by remember { mutableStateOf(true) }
    val sid = g.steamId
    fun loadAch(force: Boolean) {
        if (sid == null) return
        achBusy = true; achErr = null
        scope.launch {
            try { ach = guide.achievements(sid, force) } catch (e: SteamLibrary.SteamProblem) { achErr = e.message } catch (e: Exception) { achErr = "Steam non raggiungibile: controlla la connessione" }
            achBusy = false
        }
    }
    LaunchedEffect(sid) { if (sid != null && app.repo.steamKey.isNotEmpty()) loadAch(false) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val done = data.checklist.count { it.fatto }
            Text("Checklist" + if (data.checklist.isNotEmpty()) " · $done/${data.checklist.size}" else "", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Hint("Le tue cose da fare in questo gioco: boss, collezionabili, missioni secondarie…")
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(text, { text = it }, placeholder = { Text("Aggiungi una voce") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button({
                    val t = text.trim(); text = ""
                    scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist + CheckItem(UUID.randomUUID().toString().take(8), t)) } }
                }, enabled = text.isNotBlank()) { Text("+") }
            }
        }
        // voci tue prima, poi i gruppi importati dalla wiki (Boss, Collezionabili…), ognuno con il suo avanzamento
        val groups = data.checklist.groupBy { it.gruppo }
        groups.entries.sortedBy { it.key != null }.forEach { (group, list) ->
            if (group != null) item(key = "cg$group") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Text("$group · ${list.count { it.fatto }}/${list.size}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                    TextButton({ collapsed = if (group in collapsed) collapsed - group else collapsed + group }) { Text(if (group in collapsed) "Mostra" else "Nascondi") }
                    TextButton({ scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.filter { it.gruppo != group }) } } }) { Text("Togli", color = LocalPalette.current.danger) }
                }
                LinearProgressIndicator(progress = { list.count { it.fatto } / list.size.coerceAtLeast(1).toFloat() }, modifier = Modifier.fillMaxWidth())
            }
            if (group == null || group !in collapsed) items(list, key = { "c" + it.id }) { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(c.fatto, { v -> scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.map { if (it.id == c.id) it.copy(fatto = v) else it }) } } })
                    val api = data.wikiApi
                    val pg = c.pagina
                    Text(
                        c.testo, modifier = Modifier.weight(1f).then(if (pg != null && api != null) Modifier.clickable { onPage(api, pg) } else Modifier),
                        color = when {
                            c.fatto -> MaterialTheme.colorScheme.onSurfaceVariant
                            pg != null && api != null -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (c.fatto) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                    )
                    IconButton({ scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.filter { it.id != c.id }) } } }) { Icon(Icons.Filled.Clear, "Elimina") }
                }
            }
        }
        if (data.wikiApi != null) item { Hint("Puoi importare intere liste dalla wiki (tutti i boss, i collezionabili…) dalla scheda Esplora.") }
        val mapsFound = data.trovati.filterValues { it.isNotEmpty() }
        if (mapsFound.isNotEmpty()) item {
            Text("Trovati sulle mappe: " + mapsFound.entries.joinToString(" · ") { (k, v) -> "${k.substringAfter(':')} ${v.size}" }, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val a = ach
                Text("Obiettivi Steam" + if (a != null && a.isNotEmpty()) " · ${a.count { it.unlocked }}/${a.size}" else "", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (sid != null) TextButton({ loadAch(true) }, enabled = !achBusy) { Text(if (achBusy) "Carico…" else "Aggiorna") }
            }
        }
        when {
            sid == null -> item { Hint("Disponibili per i giochi PC collegati a Steam (importati dalla libreria Steam o scelti dal catalogo Steam).") }
            app.repo.steamKey.isEmpty() -> item { Hint("Inserisci chiave e profilo Steam in Impostazioni → Libreria Steam.") }
            achErr != null -> item { Text("⚠ $achErr", color = LocalPalette.current.danger, fontSize = 13.sp) }
            ach?.isEmpty() == true -> item { Hint("Questo gioco non ha obiettivi Steam.") }
            ach != null -> {
                val a = ach!!
                item {
                    val pct = a.count { it.unlocked } * 100 / maxOf(1, a.size)
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Hint("$pct% completato")
                        Spacer(Modifier.weight(1f))
                        TextButton({ showLocked = !showLocked }) { Text(if (showLocked) "Nascondi bloccati" else "Mostra bloccati") }
                    }
                }
                items(a.filter { showLocked || it.unlocked }, key = { "a" + it.id }) { x -> AchRow(x) }
            }
        }
    }
}

@Composable
private fun AchRow(a: SteamAchievements.Ach) {
    val fmt = remember { DateTimeFormatter.ofPattern("d/M/yyyy") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(if (a.unlocked) a.icon else a.iconGray, a.name, modifier = Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = if (a.unlocked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            val desc = if (a.description.isNotEmpty()) a.description else if (a.hidden) "Obiettivo nascosto" else ""
            if (desc.isNotEmpty()) Text(desc, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                listOfNotNull(
                    if (a.unlocked && a.unlockTime > 0) "sbloccato il " + Instant.ofEpochSecond(a.unlockTime).atZone(ZoneId.systemDefault()).format(fmt) else null,
                    a.globalPct?.let { "%.1f%% dei giocatori".format(java.util.Locale.ITALY, it) },
                ).joinToString(" · "),
                fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- Link
@Composable
private fun LinksTab(g: Game, data: GuideData) {
    val uri = LocalUriHandler.current
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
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
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(links) { (name, url) -> PageRow(name, url.removePrefix("https://").take(60)) { uri.openUri(url) } }
        item { Hint("I siti si aprono dentro l'app.") }
    }
}

/** Copia offline della wiki: download completo o delle sole pagine sul gioco, con avanzamento. */
@Composable
private fun OfflineCard(g: Game, api: String, siteName: String?) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as BacklogApp
    val store = app.offline
    val downloads by store.downloads.collectAsState()
    val dl = downloads[api]
    val scope = rememberCoroutineScope()
    var total by remember(api) { mutableStateOf<Int?>(null) }
    var saved by remember(api) { mutableIntStateOf(store.count(api)) }
    var size by remember(api) { mutableStateOf(0.0) }
    var withImg by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(api, dl?.done) {
        saved = store.count(api)
        size = withContext(Dispatchers.IO) { store.sizeMb(api) }
        if (total == null) total = withContext(Dispatchers.IO) { runCatching { app.guide.wiki(api).articleCount() }.getOrNull() }
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Leggi offline", fontWeight = FontWeight.Bold)
                    Hint(if (saved > 0) "$saved pagine salvate sul telefono · ${"%.0f".format(size)} MB" else "Nessuna pagina salvata: puoi salvarne una con ★ o scaricare la wiki.")
                }
                TextButton({ open = !open }) { Text(if (open) "Chiudi" else "Scarica…") }
            }
            if (dl != null && dl.running) {
                LinearProgressIndicator(progress = { if (dl.total > 0) dl.done / dl.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                Hint(if (dl.total > 0) "Scarico: ${dl.done} di ${dl.total} pagine (anche ad app chiusa, solo con Wi-Fi)" else "Preparo l'elenco delle pagine…")
                OutlinedButton({ WikiDownloadWorker.stop(ctx, api); store.setDownload(api, dl.copy(running = false)) }) { Text("Ferma") }
            } else if (dl != null) {
                Hint(when {
                    dl.finished -> "Download completato: ${dl.done} pagine."
                    dl.error != null -> "${dl.error} (${dl.done} di ${dl.total})."
                    else -> "In pausa: ${dl.done} di ${dl.total} pagine. Riprende da dove era rimasto."
                })
            }
            if (open) {
                val n = total
                Hint(
                    (if (n != null && n > 0) "La wiki ${siteName ?: ""} ha circa $n pagine. " else "") +
                        "Il download va avanti anche ad app chiusa, solo con Wi-Fi, una pagina alla volta per non sovraccaricare il sito" +
                        (if (n != null && n > 0) " (circa ${maxOf(1, n * (if (withImg) 13 else 8) / 10 / 60)} minuti)." else "."),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Switch(withImg, { withImg = it })
                    Spacer(Modifier.width(8.dp))
                    Text("Anche le immagini" + if (n != null && n > 0) " (circa ${n / 4} MB in più)" else " (occupa molto più spazio)", fontSize = 13.sp)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ WikiDownloadWorker.start(ctx, api, "gioco", app.guide.data(g.id).value.titoloEn ?: g.titolo, withImg); open = false }) {
                        Text("Solo le pagine su questo gioco")
                    }
                    OutlinedButton({ WikiDownloadWorker.start(ctx, api, "tutta", "", withImg); open = false }) { Text("Tutta la wiki") }
                }
                Hint("\"Solo le pagine su questo gioco\" è utile per le wiki di una serie (es. Monster Hunter Wiki): scarica le pagine che parlano del gioco.")
                if (saved > 0) TextButton({ confirmDelete = true }) { Text("Elimina la copia offline", color = LocalPalette.current.danger) }
            }
        }
    }
    if (confirmDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Eliminare la copia offline?") },
        text = { Text("Si cancellano dal telefono le $saved pagine salvate di questa wiki (anche quelle con ★).") },
        confirmButton = {
            TextButton({
                confirmDelete = false
                WikiDownloadWorker.stop(ctx, api)
                scope.launch { withContext(Dispatchers.IO) { store.deleteWiki(api) }; saved = 0; size = 0.0 }
            }) { Text("Elimina") }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Annulla") } },
    )
}

// ---------------------------------------------------------------- Diario
/** Diario del gioco: sessioni cronometrate e note (anche con foto), dalla più recente. */
@Composable
private fun DiaryTab(g: Game, data: GuideData) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val scope = rememberCoroutineScope()
    val sess by app.sessions.active.collectAsState()
    var noting by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<String?>(null) }
    val zone = java.time.ZoneId.systemDefault()
    val dayFmt = remember { java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", java.util.Locale.ITALIAN) }
    val timeFmt = remember { java.time.format.DateTimeFormatter.ofPattern("HH:mm") }
    // voci della cronologia: (quando, sessione o nota)
    val entries = (data.sessioni.map { it.inizio to (it as Any) } + data.diario.map { it.quando to (it as Any) }).sortedByDescending { it.first }
    val byDay = entries.groupBy { java.time.Instant.ofEpochMilli(it.first).atZone(zone).toLocalDate() }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            val tot = data.sessioni.sumOf { it.minuti }
            val week = PlayTime.perWeek(data.sessioni, java.time.LocalDate.now(), 1).firstOrNull()?.second ?: 0
            Text(
                if (data.sessioni.isEmpty()) "Nessuna sessione ancora" else "In tutto ${PlayTime.fmt(tot)} in ${data.sessioni.size} sessioni · questa settimana ${PlayTime.fmt(week)}",
                fontWeight = FontWeight.SemiBold,
            )
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sess?.gameId != g.id) Button({ app.sessions.start(g) }) { Text("▶ Inizia sessione") }
                OutlinedButton({ noting = true }) { Text("✎ Nuova nota") }
            }
            Hint("Le sessioni aggiungono da sole le ore giocate. Usa le note per segnarti dove sei arrivato, cosa ti manca, strategie per i boss…")
        }
        byDay.forEach { (day, list) ->
            item(key = "d$day") { Text(day.format(dayFmt).replaceFirstChar { c -> c.uppercase() }, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { e -> (if (e.second is Sessione) "s" else "n") + e.first }) { (whenMs, e) ->
                val hour = java.time.Instant.ofEpochMilli(whenMs).atZone(zone).toLocalTime().format(timeFmt)
                when (e) {
                    is Sessione -> SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("▶ Sessione · ${PlayTime.fmt(e.minuti)}", fontWeight = FontWeight.SemiBold)
                                Text("dalle $hour" + if (e.fine > 0) " alle " + java.time.Instant.ofEpochMilli(e.fine).atZone(zone).toLocalTime().format(timeFmt) else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (e.nota.isNotEmpty()) Text(e.nota, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                            IconButton({ scope.launch { app.guide.update(g.id) { d -> d.copy(sessioni = d.sessioni - e) } } }) { Icon(Icons.Filled.Clear, "Elimina sessione") }
                        }
                    }
                    is VoceDiario -> SectionCard {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("✎ $hour", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                                IconButton({ scope.launch { app.guide.update(g.id) { d -> d.copy(diario = d.diario.filter { it.id != e.id }) } } }) { Icon(Icons.Filled.Clear, "Elimina nota") }
                            }
                            if (e.testo.isNotEmpty()) Text(e.testo, fontSize = 15.sp)
                            e.foto?.let { f -> AsyncImage(f, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(8.dp)).clickable { photo = f }) }
                            e.pagina?.let { pg -> Text("Pagina: $pg", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary) }
                        }
                    }
                }
            }
        }
    }
    if (noting) QuickNoteDialog(g.id) { noting = false }
    photo?.let { f ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { photo = null }) {
            AsyncImage(f, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().clickable { photo = null })
        }
    }
}

// ---------------------------------------------------------------- Esplora
/** Argomenti della guida presi dalle categorie della wiki: Boss, Mostri, Armi, Oggetti, Missioni, Luoghi… */
@Composable
private fun ExploreTab(g: Game, data: GuideData, searching: Boolean, onCategory: (String, String) -> Unit, goWiki: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val api = data.wikiApi
    var topics by remember(api) { mutableStateOf<List<GuideTopics.Found>?>(null) }
    var failed by remember(api) { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var all by remember(api) { mutableStateOf<GameFilter.Split<String>?>(null) }
    var otherCats by remember(api) { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var site by remember(api) { mutableStateOf<String?>(null) }
    LaunchedEffect(api) {
        if (api == null) return@LaunchedEffect
        site = guide.siteName(api)
        val r = runCatching { guide.topics(api, g) }
        topics = r.getOrNull(); failed = r.isFailure
    }
    LaunchedEffect(showAll, api) { if (showAll && api != null && all == null) all = runCatching { guide.allCategories(api, g) }.getOrDefault(GameFilter.Split()) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (api == null) {
            item {
                SectionCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Esplora la guida", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Hint(if (searching) "Cerco la wiki del gioco…" else "Qui trovi boss, mostri, armi, oggetti, missioni e luoghi del gioco, presi dalla sua wiki. Prima scegli una wiki da leggere nell'app.")
                        if (!searching) OutlinedButton(goWiki) { Text("Vai alla scheda Wiki") }
                    }
                }
            }
            return@LazyColumn
        }
        item { Text(site ?: "Wiki", fontWeight = FontWeight.Bold, fontSize = 17.sp); Hint("Tocca un argomento per sfogliarne tutte le pagine; da lì puoi trasformarlo in una checklist.") }
        val t = topics
        when {
            failed -> item { Hint("Non riesco a leggere le categorie della wiki: controlla la connessione.") }
            t == null -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Leggo gli argomenti della wiki…") } }
            t.isEmpty() -> item { Hint("Non ho riconosciuto argomenti tra le categorie di questa wiki: prova \"Tutte le categorie\" qui sotto.") }
            else -> {
                val (series, mine) = t.partition { it.ofSeries }
                fun rows(l: List<GuideTopics.Found>) = items(l.chunked(2)) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { f ->
                            val done = data.checklist.filter { it.gruppo == f.category }
                            SectionCard(Modifier.weight(1f).clickable { onCategory(api, f.category) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(f.topic.emoji, fontSize = 26.sp)
                                    Text(f.topic.label, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2)
                                    Text("${f.size} pagine", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (done.isNotEmpty()) Text("✓ ${done.count { it.fatto }}/${done.size} in checklist", fontSize = 12.sp, color = LocalPalette.current.done.fg)
                                    if (f.category != f.topic.label) Text(f.category, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                rows(mine)
                if (series.isNotEmpty()) item {
                    Text(if (mine.isEmpty()) "Dalla wiki" else "Di tutta la wiki", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                    Hint("Questa wiki copre più giochi: quando apri un argomento trovi prima le pagine di questo gioco, le altre restano nascoste.")
                }
                rows(series)
            }
        }
        val alts = t.orEmpty().flatMap { f -> f.alternatives.take(3).map { it.first } }.distinct()
        if (alts.isNotEmpty()) item {
            Text("Altre categorie simili", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                alts.forEach { c -> androidx.compose.material3.AssistChip(onClick = { onCategory(api, c) }, label = { Text(c, maxLines = 1) }) }
            }
        }
        item {
            TextButton({ showAll = !showAll }) { Text(if (showAll) "Nascondi tutte le categorie" else "Tutte le categorie della wiki") }
        }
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
    }
}
