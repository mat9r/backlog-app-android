package it.backlog.app.ui

import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.app.MainViewModel
import it.backlog.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** "Il tuo programma": dalle ore a settimana, che cosa giocare, in che ordine e fino a quando. Si ricalcola da solo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegistaScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val games by vm.games.collectAsState()
    val uscite by vm.uscite.collectAsState()
    val fixed by app.repo.oreSettimana.collectAsState()
    val active by app.sessions.active.collectAsState()
    var sessions by remember { mutableStateOf<Map<String, List<Sessione>>?>(null) }
    LaunchedEffect(active) { sessions = app.guide.all().mapValues { it.value.sessioni } }
    val today = LocalDate.now()
    val rhythm = remember(sessions) { sessions?.values?.flatten()?.let { Regista.ritmo(it, today) } }
    val hours = if (fixed > 0) fixed.toDouble() else rhythm ?: DEFAULT_ORE
    val plan = remember(games, uscite, sessions, hours) { games?.let { l -> if (sessions == null) null else pianoDi(l, uscite, sessions.orEmpty(), hours, today) } }

    Scaffold(topBar = { TopAppBar(title = { Text("Il tuo programma") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item(key = "ore") {
                SectionCard(Modifier.appear()) {
                    Column {
                        // mentre si trascina il programma non si ricalcola a ogni passo
                        var v by remember(hours) { mutableFloatStateOf(hours.toFloat()) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${fmtOre(v.toDouble())} a settimana", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                                Hint(if (fixed > 0) "Scelte da te" else if (rhythm != null) "Il tuo ritmo delle ultime settimane" else "Dimmi quanto giochi di solito")
                            }
                            if (fixed > 0) TextButton({ app.repo.setOreSettimana(0f) }) { Text(if (rhythm != null) "Usa il mio ritmo" else "Azzera") }
                        }
                        Slider(v, { v = Math.round(it).toFloat().coerceAtLeast(1f) }, valueRange = 1f..40f, onValueChangeFinished = { app.repo.setOreSettimana(v) })
                    }
                }
            }
            val p = plan
            if (p == null) { item { Loading("Preparo il programma…") }; return@LazyColumn }
            if (p.turni.isEmpty()) item { SectionCard { Hint("Non c'è niente in programma: aggiungi giochi da giocare alla libreria.") } }
            // ---- uscite attese
            if (p.attese.isNotEmpty()) item(key = "ha") { Heading("In arrivo") }
            items(p.attese, key = { "a" + it.gioco.id }) { a ->
                SectionCard(Modifier.animateItem().tap { onOpen(a.gioco.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Cover(a.gioco.titolo, a.gioco.copertinaUrl, a.gioco.piattaforma, Modifier.width(56.dp), small = true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(a.gioco.titolo, fontWeight = FontWeight.Bold)
                            Text(a.testo, fontSize = 13.5.sp, color = if (a.inTempo) MaterialTheme.colorScheme.onSurfaceVariant else LocalPalette.current.danger)
                        }
                    }
                }
            }
            // ---- calendario
            if (p.turni.isNotEmpty()) item(key = "hc") { Heading("Cosa giocare", Modifier.padding(top = 4.dp)) }
            items(p.turni, key = { "t" + it.gioco.id }) { t -> TurnRow(t, first = t === p.turni.first(), last = t === p.turni.last(), Modifier.animateItem()) { onOpen(t.gioco.id) } }
            item(key = "fine") {
                Hint(
                    if (p.finito != null) "A questo ritmo finisci tutto il backlog il ${Regista.data(p.finito!!)} ${p.finito!!.year}."
                    else if (p.fuori > 0) "Nei prossimi 12 mesi non ci stanno altri ${p.fuori} giochi. Alza la priorità di quelli a cui tieni: salgono in cima." else "",
                )
            }
            // ---- acquisti
            if (p.acquisti.isNotEmpty()) {
                item(key = "hq") { Heading("Da comprare o no", Modifier.padding(top = 4.dp)) }
                items(p.acquisti, key = { "q" + it.gioco.id }) { q ->
                    SectionCard(Modifier.animateItem().tap { onOpen(q.gioco.id) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Cover(q.gioco.titolo, q.gioco.copertinaUrl, q.gioco.piattaforma, Modifier.width(48.dp), small = true)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) { Text(q.gioco.titolo, fontWeight = FontWeight.Bold); Text(q.testo, fontSize = 13.5.sp, color = if (q.aspetta) MaterialTheme.colorScheme.onSurfaceVariant else LocalPalette.current.done.fg) }
                        }
                    }
                }
            }
            item(key = "nota") { Hint("Il programma parte dalla durata della storia e si corregge con le ore che registri. Prima i giochi già iniziati, poi la priorità che hai dato.") }
        }
    }
}

internal const val DEFAULT_ORE = 7.0

/** Il programma con le uscite della lista desideri non ancora arrivate. */
internal fun pianoDi(games: List<Game>, uscite: UsciteData?, sessions: Map<String, List<Sessione>>, hours: Double, today: LocalDate): Regista.Piano {
    val rel = uscite?.uscite.orEmpty().filter { it.precisione != "tba" && it.inizio.isNotEmpty() }.associateBy { titleKey(it.titolo) }
    val waits = games.filter { it.wl }.mapNotNull { g ->
        val u = rel[titleKey(g.titolo)] ?: return@mapNotNull null
        val d = runCatching { LocalDate.parse(u.inizio) }.getOrNull()?.takeIf { it.isAfter(today) } ?: return@mapNotNull null
        g.id to (d to (u.precisione == "g"))
    }.toMap()
    return Regista.piano(games, hours, today, sessions.mapValues { (_, l) -> l.sumOf { it.minuti } / 60.0 }, waits)
}

@Composable
private fun TurnRow(t: Regista.Turno, first: Boolean, last: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val line = MaterialTheme.colorScheme.outline
    val dot = if (first) MaterialTheme.colorScheme.primary else if (t.attesa) LocalPalette.current.star else line
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        // la linea del tempo
        Column(Modifier.width(22.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(2.dp).height(20.dp).background(if (first) Color.Transparent else line))
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            Box(Modifier.width(2.dp).weight(1f).background(if (last) Color.Transparent else line))
        }
        Spacer(Modifier.width(8.dp))
        SectionCard(Modifier.weight(1f).tap(onClick = onClick)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(t.gioco.titolo, t.gioco.copertinaUrl, t.gioco.piattaforma, Modifier.width(56.dp), small = true)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(t.gioco.titolo, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text((if (first) "Da oggi" else "Dal ${Regista.data(t.dal)}") + " al ${Regista.data(t.giocaFino)}", fontSize = 13.5.sp)
                    Hint((if (t.stimata) "durata ignota, calcolo ${fmtOre(Math.round(t.ore).toDouble())}" else "${fmtOre(Math.round(t.ore).toDouble())} da giocare") + " · " + t.motivo.replaceFirstChar(Char::lowercase))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- upgrade, Game Pass e valore
/** "Occasioni": i giochi migliorati su Switch 2, quelli inclusi nel Game Pass e quanto valgono quelli fisici. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MercatoScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val games by vm.games.collectAsState()
    val m by app.mercato.data.collectAsState()
    val pass by app.repo.gamePass.collectAsState()
    val busy by app.mercato.busy.collectAsState()
    val scope = rememberCoroutineScope()
    val list = games.orEmpty()
    var refreshing by remember { mutableStateOf(false) }
    fun refresh(force: Boolean) { if (!refreshing) { refreshing = true; scope.launch { app.mercato.upgrade(list, force); app.mercato.gamePass(); if (force) app.mercato.valori(list); refreshing = false } } }
    LaunchedEffect(games != null) { app.mercato.load(); if (games != null && app.mercato.data.value.upgradeQuando.isEmpty()) refresh(false) }

    val ups = list.filter { it.id in m.upgrade && it.id !in m.upgradeNascosti }
    val inPass = remember(list, m.gamePass, pass) { list.mapNotNull { g -> app.mercato.suGamePass(g)?.let { g to it } }.sortedByDescending { it.second.staPerUscire } }
    val phys = list.filter { Valore.rivendibile(it) }
    val values = phys.mapNotNull { g -> m.valori[g.id]?.let { g to it } }.sortedByDescending { it.second.stima }

    Scaffold(topBar = {
        Column {
            TopAppBar(title = { Text("Occasioni") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } }, actions = { IconButton({ refresh(true) }, enabled = !refreshing) { Icon(Icons.Filled.Refresh, "Aggiorna") } })
            if (refreshing || busy.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item(key = "h1") { Column { Heading("Migliorati su Switch 2"); Hint(if (ups.isNotEmpty()) "Giochi Switch che hai già e che hanno una versione migliorata." else if (refreshing) "Controllo i tuoi giochi…" else if (m.upgradeQuando.isEmpty()) "Controllo non riuscito: riprova con l'aggiornamento in alto." else "Nessuno dei tuoi giochi Switch ha una versione migliorata da scaricare, per ora.") } }
            items(ups, key = { "u" + it.id }) { g -> UpgradeCard(m.upgrade.getValue(g.id), Modifier.animateItem(), title = g.titolo) { vm.hideUpgrade(g.id) } }
            if (pass) {
                item(key = "h2") { Column(Modifier.padding(top = 8.dp)) { Heading("Già nel tuo Game Pass"); Hint(if (inPass.isEmpty()) "Nessun gioco del backlog o della wishlist è su PC Game Pass." else "Non serve comprarli: li giochi su PC con l'abbonamento.") } }
                items(inPass, key = { "g" + it.first.id }) { (g, s) ->
                    GameLine(g, if (s.staPerUscire) "Sta per uscire dal catalogo" else if (g.wl) "In wishlist: puoi non comprarlo" else "Incluso", if (s.staPerUscire) LocalPalette.current.danger else null, Modifier.animateItem()) { onOpen(g.id) }
                }
            }
            item(key = "h3") {
                Column(Modifier.padding(top = 8.dp)) {
                    Heading("Quanto valgono i giochi fisici")
                    if (values.isNotEmpty()) Text("circa ${UsatoSearch.fmt(values.sumOf { it.second.stima })}", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Hint(
                        if (phys.isEmpty()) "Segna il formato \"Fisico\" sui giochi Switch che hai in scatola: qui vedrai quanto ci ricaveresti."
                        else if (values.isEmpty()) "Le stime arrivano un po' alla volta, qualche gioco a settimana. Tocca l'aggiornamento in alto per cominciare."
                        else "Somma di ${values.size} giochi su ${phys.size}. È una stima dagli annunci dell'usato.",
                    )
                }
            }
            items(values, key = { "v" + it.first.id }) { (g, v) ->
                GameLine(g, "circa ${UsatoSearch.fmt(v.stima)}" + if (v.calo() >= 5) " · in calo del ${v.calo()}%" else "", if (v.calo() >= 15) LocalPalette.current.danger else null, Modifier.animateItem()) { onOpen(g.id) }
            }
        }
    }
}

@Composable
internal fun GameLine(g: Game, sub: String, color: Color? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    SectionCard(modifier.tap(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.width(48.dp), small = true)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(g.titolo, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(sub, fontSize = 13.sp, color = color ?: MaterialTheme.colorScheme.onSurfaceVariant) }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
