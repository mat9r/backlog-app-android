package it.backlog.app.ui

import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.app.data.GuideRepo
import kotlinx.coroutines.launch

/** Le schede della guida, in basso: ognuna risponde a una domanda ("cosa faccio adesso?", "dove leggo?", "dov'è?"…). */
object GuideTabs { const val NOW = 0; const val READ = 1; const val MAPS = 2; const val PROGRESS = 3; const val SOURCES = 4 }
private val TABS = listOf(
    "Adesso" to Icons.Filled.PlayArrow, "Guida" to Icons.AutoMirrored.Filled.List, "Mappe" to Icons.Filled.Place,
    "Progressi" to Icons.Filled.CheckCircle, "Fonti" to Icons.Filled.Settings,
)

/** Guida di un gioco: quello che serve adesso, pagine da leggere, mappe, progressi e fonti. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideScreen(
    gameId: String, onBack: () -> Unit, onPage: (String, String) -> Unit, onMap: (String, String) -> Unit, onPersonalMap: (String) -> Unit,
    onCategory: (String, String) -> Unit = { _, _ -> }, onSearch: () -> Unit = {}, onFrame: () -> Unit = {}, onSpot: (GuideRepo.SuMappa) -> Unit = {}, onOpenGame: () -> Unit = {}, startTab: Int = GuideTabs.NOW,
) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val guide = app.guide
    val games by app.repo.games.collectAsState(initial = null)
    val g = games?.firstOrNull { it.id == gameId }
    val data by guide.data(gameId).collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(startTab) }
    // pagina interna di Progressi: checklist, diario o obiettivi
    var progress by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var mapsBusy by remember { mutableStateOf(false) }
    var mapsVersion by remember { mutableIntStateOf(0) }
    var newMap by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val holder = rememberSaveableStateHolder()
    val sess by app.sessions.active.collectAsState()
    LaunchedEffect(g?.id) {
        if (g != null && (!data.fontiCercate || data.fontiVersione < GuideRepo.SOURCES_VERSION)) { searching = true; runCatching { guide.ensureSources(g) }; searching = false }
    }
    // le ricerche partono da qui: continuano anche cambiando scheda
    fun searchSources() { val game = g ?: return; scope.launch { searching = true; runCatching { guide.ensureSources(game, force = true) }; searching = false } }
    fun searchMaps() { val game = g ?: return; if (mapsBusy) return; mapsBusy = true; scope.launch { runCatching { guide.searchMaps(game) }; mapsVersion++; mapsBusy = false } }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(g?.titolo ?: "Guida", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
                    actions = {
                        if (tab == GuideTabs.MAPS) IconButton({ newMap = true }) { Icon(Icons.Filled.Add, "Nuova mappa") }
                        IconButton(onFrame) { Icon(Icone.Foto, "Inquadra lo schermo") }
                        if (tab != GuideTabs.NOW) IconButton(onSearch) { Icon(Icons.Filled.Search, "Cerca in tutta la guida") }
                    },
                )
                if (searching || mapsBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                // in "Adesso" il cronometro di questo gioco è già nella pagina
                if (tab != GuideTabs.NOW || sess?.gameId != gameId) SessionBar()
            }
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { if (tab == i) progress = ""; tab = i },
                        icon = { Icon(icon, null) }, label = { Text(label, maxLines = 1, fontSize = 11.sp) },
                    )
                }
            }
        },
    ) { pad ->
        if (g == null) { Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }; return@Scaffold }
        Box(Modifier.padding(pad).fillMaxSize()) {
            // ogni scheda ricorda dove eri arrivato
            AnimatedContent(tab, transitionSpec = { Nav.tabIn togetherWith Nav.tabOut }, label = "scheda") { shown -> holder.SaveableStateProvider(shown) {
                when (shown) {
                    GuideTabs.NOW -> NowTab(g, data, onSearch, onPage, onMap, onPersonalMap, onOpenGame) { t, sub -> progress = sub; tab = t }
                    GuideTabs.READ -> ReadTab(g, data, searching, onPage, onCategory, { searchSources() }) { tab = GuideTabs.SOURCES }
                    GuideTabs.MAPS -> MapsTab(g, data, mapsBusy, mapsVersion, newMap, { newMap = it }, { searchMaps() }, onMap, onPersonalMap)
                    GuideTabs.PROGRESS -> ProgressTab(g, data, progress, { progress = it }, onPage, onSpot)
                    else -> SourcesTab(g, data, searching, mapsBusy, { searchSources() }, { searchMaps() })
                }
            } }
        }
    }
}

// ---------------------------------------------------------------- pezzi comuni alle schede
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier) = Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = modifier)

@Composable
internal fun Loading(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Hint(text)
}

/** Una riga che porta a un'altra pagina. */
@Composable
internal fun GoRow(title: String, sub: String?, onClick: () -> Unit) {
    SectionCard(Modifier.tap(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!sub.isNullOrBlank()) Text(sub, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Scelte in riga, una alla volta. */
@Composable
internal fun Choices(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, o -> FilterChip(selected == i, { onSelect(i) }, label = { Text(o, maxLines = 1) }) }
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

@Composable
internal fun PageRow(title: String, snippet: String?, onClick: () -> Unit) {
    SectionCard(Modifier.tap(onClick = onClick)) {
        Column {
            Text(title, fontWeight = FontWeight.SemiBold)
            snippet?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
