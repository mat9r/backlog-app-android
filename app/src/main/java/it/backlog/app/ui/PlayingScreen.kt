package it.backlog.app.ui

import androidx.compose.runtime.LaunchedEffect
import it.backlog.core.Regista
import it.backlog.core.Sessione
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.core.Game
import it.backlog.core.SavedWeb
import it.backlog.core.Stato

/**
 * "In gioco": il gioco a cui stai giocando in primo piano, gli altri in una riga ciascuno.
 * Tutto il resto (mappe, pagine, cose da fare) sta nella guida del gioco, che si apre con un tocco.
 */
@Composable
fun PlayingScreen(games: List<Game>?, onGuide: (String) -> Unit, onOpenGame: (String) -> Unit, onPlan: () -> Unit, contentPadding: PaddingValues) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val webPages by app.offline.webPages.collectAsState()
    val sess by app.sessions.active.collectAsState()
    val running = sess?.gameId
    // in primo piano quello della sessione in corso, poi l'ultimo giocato
    val playing = remember(games, running) {
        games.orEmpty().filter { it.stato == Stato.IN_CORSO.key }
            .sortedWith(compareByDescending<Game> { it.id == running }.thenByDescending { g -> app.guide.data(g.id).value.sessioni.maxOfOrNull { it.inizio } ?: 0L }.thenByDescending { it.inizio })
    }
    var showSaved by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = contentPadding.calculateTopPadding() + 8.dp, bottom = contentPadding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (games != null && playing.isEmpty()) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Nessun gioco in corso", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Segna un gioco come \"In corso\" (nella sua scheda o tenendolo premuto in Libreria): qui trovi la sua guida, le mappe e i tuoi progressi.", fontSize = 14.sp)
                }
            }
        }
        playing.firstOrNull()?.let { g -> item(key = "hero" + g.id) { HeroCard(g, running == g.id, onGuide, onOpenGame) } }
        item(key = "programma") { PlanCard(games.orEmpty(), onPlan) }
        val rest = playing.drop(1)
        if (rest.isNotEmpty()) item { Heading("Altri giochi in corso", Modifier.padding(top = 4.dp)) }
        items(rest, key = { it.id }) { g ->
            SectionCard(Modifier.tap { onGuide(g.id) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(56.dp)) { Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.fillMaxWidth(), small = true) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(g.titolo, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Hint(hours(g))
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (webPages.isNotEmpty()) {
            item(key = "saved") {
                GoRow("Pagine salvate offline", if (showSaved) "Tocca per chiudere" else if (webPages.size == 1) "1 pagina, divisa per gioco" else "${webPages.size} pagine, divise per gioco") { showSaved = !showSaved }
            }
            if (showSaved) {
                // ogni pagina sotto il suo gioco: quello da cui è stata aperta o quello che ha il suo collegamento
                val left = webPages.toMutableList()
                val groups = ArrayList<Pair<String, List<SavedWeb>>>()
                for (g in playing + games.orEmpty().filter { g -> webPages.any { it.game == g.id } }) {
                    val d = app.guide.data(g.id).value
                    val l = SavedWeb.ofGame(left, g.id, (webMapLinks(d) + d.wikiWeb).map { it.url })
                    if (l.isNotEmpty()) { groups += g.titolo to l; left.removeAll(l) }
                }
                if (left.isNotEmpty()) groups += "Altre pagine" to left.toList()
                items(groups) { (title, l) ->
                    SectionCard { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { Text(title, fontWeight = FontWeight.Bold); SavedWebList(l) { app.offline.removeWeb(it.url) } } }
                }
            }
        }
    }
}

private fun hours(g: Game): String {
    val st = g.stimaOre
    val ore = g.ore
    return listOfNotNull(
        g.piattaforma,
        when {
            ore != null && st != null && st > 0 -> "${fmtOre(ore)} di ${fmtOre(st)}"
            ore != null -> "${fmtOre(ore)} giocate"
            st != null -> "circa ${fmtOre(st)}"
            else -> null
        },
    ).joinToString(" · ")
}

/** Il gioco in primo piano: copertina grande, a che punto sei, la prossima cosa da fare e un solo tasto principale. */
@Composable
private fun HeroCard(g: Game, running: Boolean, onGuide: (String) -> Unit, onOpenGame: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val d by app.guide.data(g.id).collectAsState()
    SectionCard(Modifier.tap { onGuide(g.id) }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(118.dp).tap { onOpenGame(g.id) }) { Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.fillMaxWidth().shared("gio-${g.id}")) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(g.titolo, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Hint(hours(g))
                    val st = g.stimaOre
                    val ore = g.ore
                    if (ore != null && st != null && st > 0) Bar((ore / st).coerceIn(0.0, 1.0).toFloat(), Modifier.fillMaxWidth())
                    (d.percorso?.attuale?.titolo ?: d.checklist.firstOrNull { !it.fatto }?.testo)?.let { Text("Prossimo: " + it, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onGuide(g.id) }, Modifier.weight(1f)) { Text("Continua") }
                // con la sessione già avviata i comandi sono nella barra in alto
                if (!running) FilledTonalButton({ app.sessions.start(g) }) { Text("▶ Sessione") }
            }
        }
    }
}

/** Il programma in due righe: cosa viene dopo e la prossima uscita attesa. */
@Composable
private fun PlanCard(games: List<Game>, onPlan: () -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val fixed by app.repo.oreSettimana.collectAsState()
    val uscite by app.repo.uscite.collectAsState()
    var sessions by remember { mutableStateOf<Map<String, List<Sessione>>?>(null) }
    val active by app.sessions.active.collectAsState()
    LaunchedEffect(active) { sessions = app.guide.all().mapValues { e -> e.value.sessioni } }
    val today = java.time.LocalDate.now()
    val plan = remember(games, fixed, uscite, sessions) {
        sessions?.let { s -> pianoDi(games, uscite, s, if (fixed > 0) fixed.toDouble() else Regista.ritmo(s.values.flatten(), today) ?: DEFAULT_ORE, today) }
    }
    if (games.isEmpty()) return
    val first = plan?.turni?.firstOrNull()
    val next = plan?.turni?.getOrNull(1)
    val sub = listOfNotNull(
        first?.let { "${it.gioco.titolo} fino al ${Regista.data(it.giocaFino)}" },
        next?.let { "poi ${it.gioco.titolo}" },
    ).joinToString(", ")
    GoRow("Il tuo programma", plan?.attese?.firstOrNull()?.takeIf { it.data.isBefore(today.plusDays(45)) }?.let { a -> a.gioco.titolo + ": " + a.testo.replaceFirstChar(Char::lowercase) } ?: sub.ifEmpty { "Cosa giocare, in che ordine e fino a quando" }, onPlan)
}
