package it.backlog.app.ui

import androidx.compose.foundation.clickable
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
import it.backlog.core.CheckItem
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.MediaWiki
import it.backlog.core.NintendoEu
import it.backlog.core.SteamAchievements
import it.backlog.core.SteamLibrary
import it.backlog.core.WikiArticle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val TABS = listOf("Panoramica", "Wiki", "Mappe", "Progressi", "Link")

/** Guida di un gioco: Wikipedia, wiki del gioco, mappe interattive, checklist e obiettivi, link utili. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(gameId: String, onBack: () -> Unit, onPage: (String, String) -> Unit, onMap: (String, String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val games by app.repo.games.collectAsState(initial = null)
    val g = games?.firstOrNull { it.id == gameId }
    val data by guide.data(gameId).collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(g?.id) {
        if (g != null && !data.fontiCercate) { searching = true; runCatching { guide.ensureSources(g) }; searching = false }
    }
    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text(g?.titolo?.let { "Guida · $it" } ?: "Guida", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
            )
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                TABS.forEachIndexed { i, t -> Tab(tab == i, { tab = i }, text = { Text(t) }) }
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { pad ->
        if (g == null) { Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> Overview(g, data, searching) { scope.launch { searching = true; runCatching { guide.ensureSources(g, force = true) }; searching = false } }
                1 -> WikiTab(g, data, searching, onPage)
                2 -> MapsTab(g, data, onMap)
                3 -> ProgressTab(g, data)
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
                            else -> Hint("Apro la guida…")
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
private fun WikiTab(g: Game, data: GuideData, searching: Boolean, onPage: (String, String) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val api = data.wikiApi
    var site by remember(api) { mutableStateOf<MediaWiki.Site?>(null) }
    var changing by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var q by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<MediaWiki.SearchHit>?>(null) }
    LaunchedEffect(api) { site = api?.let { a -> runCatching { withContext(Dispatchers.IO) { guide.wiki(a).site() } }.getOrNull() } }
    LaunchedEffect(api, q) {
        if (api == null || q.trim().length < 2) { hits = null; return@LaunchedEffect }
        delay(400)
        hits = runCatching { withContext(Dispatchers.IO) { guide.wiki(api).search(q.trim()) } }.getOrDefault(emptyList())
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (api == null || changing) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Scegli la wiki del gioco", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (api == null) Hint(if (searching) "Cerco la wiki del gioco…" else "Non ho trovato da solo la wiki di questo gioco. Incolla l'indirizzo di una wiki Fandom o di un'altra wiki (anche una pagina qualsiasi).")
                    OutlinedTextField(url, { url = it }, placeholder = { Text("es. hollowknight.fandom.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({
                            busy = true; msg = null
                            scope.launch {
                                val s = runCatching { guide.setWiki(g.id, url) }.getOrNull()
                                busy = false
                                if (s == null) msg = "Non riesco a leggere questa wiki: controlla l'indirizzo (deve essere una wiki MediaWiki, come quelle di Fandom)."
                                else { changing = false; url = "" }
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
            if (h != null) {
                if (h.isEmpty()) item { Hint("Nessun risultato.") }
                items(h) { r -> PageRow(r.title, r.snippet) { onPage(api, r.title) } }
            } else {
                item {
                    val main = data.wikiTitle ?: site?.mainPage
                    if (main != null) PageRow(if (data.wikiTitle != null) "Pagina del gioco: $main" else "Pagina principale della wiki", null) { onPage(api, main) }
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
            }
        }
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
private fun MapsTab(g: Game, data: GuideData, onMap: (String, String) -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val uri = LocalUriHandler.current
    val api = data.wikiApi
    var maps by remember(api) { mutableStateOf<List<String>?>(null) }
    var failed by remember(api) { mutableStateOf(false) }
    LaunchedEffect(api) {
        if (api != null) {
            val r = runCatching { guide.mapList(api) }
            maps = r.getOrNull(); failed = r.isFailure
        }
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when {
            api == null -> item { Hint("Le mappe interattive vengono dalla wiki del gioco: sceglila prima nella scheda Wiki.") }
            failed -> item { Hint("Non riesco a leggere le mappe della wiki: controlla la connessione.") }
            maps == null -> item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint("Cerco le mappe…") } }
            maps!!.isEmpty() -> item { Hint("Questa wiki non ha mappe interattive.") }
            else -> items(maps!!) { t ->
                val n = data.trovati[t].orEmpty().size
                PageRow(t.substringAfter(':'), if (n > 0) "$n segnaposti trovati" else "Mappa interattiva") { onMap(api!!, t) }
            }
        }
        item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Altre mappe", fontWeight = FontWeight.Bold)
                    Hint("Siti come Map Genie hanno mappe molto complete, ma i loro termini non permettono di copiarle: si aprono nel browser.")
                    OutlinedButton({ uri.openUri("https://www.google.com/search?q=" + NintendoEu.enc("${g.titolo} mappa interattiva")) }) { Text("Cerca una mappa interattiva") }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Progressi
@Composable
private fun ProgressTab(g: Game, data: GuideData) {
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
        items(data.checklist, key = { "c" + it.id }) { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(c.fatto, { v -> scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.map { if (it.id == c.id) it.copy(fatto = v) else it }) } } })
                Text(c.testo, modifier = Modifier.weight(1f), color = if (c.fatto) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                IconButton({ scope.launch { guide.update(g.id) { d -> d.copy(checklist = d.checklist.filter { it.id != c.id }) } } }) { Icon(Icons.Filled.Clear, "Elimina") }
            }
        }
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
        items(links) { (name, url) -> PageRow(name, url.removePrefix("https://").take(60)) { runCatching { uri.openUri(url) } } }
        item { Hint("Questi link si aprono nel browser.") }
    }
}
