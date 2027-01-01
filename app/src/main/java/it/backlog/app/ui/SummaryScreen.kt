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

/** "2026-12-03" -> "3 dicembre 2026" */
internal fun dataIt(iso: String): String? = runCatching { val d = LocalDate.parse(iso); "${Regista.data(d)} ${d.year}" }.getOrNull()

/**
 * La scheda di un gioco: che gioco è, a che punto sei e quello che vale la pena sapere. Si guarda soltanto: per
 * cambiare i propri dati c'è "Modifica" in alto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryScreen(vm: MainViewModel, gameId: String, origin: String?, onBack: () -> Unit, onEdit: () -> Unit, onGuide: (Int) -> Unit) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val games by vm.games.collectAsState()
    val g = games?.firstOrNull { it.id == gameId }
    val d by app.guide.data(gameId).collectAsState()
    val market by app.mercato.data.collectAsState()
    val pass by app.repo.gamePass.collectAsState()
    val uscite by vm.uscite.collectAsState()
    val sess by app.sessions.active.collectAsState()
    val openMaps = rememberMapGenieOpener()
    LaunchedEffect(Unit) { app.mercato.load() }
    // gioco eliminato dalla modifica: questa scheda non ha più niente da mostrare
    var had by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(games) { if (g != null) had = true else if (had && games != null) onBack() }

    Scaffold(topBar = {
        TopAppBar(
            title = {}, colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
            actions = { if (g != null) TextButton(onEdit) { Icon(Icons.Filled.Edit, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Modifica") } },
        )
    }) { pad ->
        if (g == null) return@Scaffold
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad).padding(horizontal = 16.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---- chi è
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(g.titolo, g.copertinaUrl, g.piattaforma, Modifier.width(138.dp).shared(origin?.let { "$it-$gameId" }))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f).appear(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(g.titolo, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 27.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Hint(listOfNotNull(g.tuttePiattaforme.joinToString(" · "), g.anno?.toString()).joinToString(" · "))
                    var pick by remember { mutableStateOf(false) }
                    Box {
                        StatusPill(g.statoEnum, Modifier.clip(RoundedCornerShape(99.dp)).clickable(onClickLabel = "Cambia stato") { pick = true }, more = true)
                        DropdownMenu(pick, { pick = false }) { Stato.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { pick = false; if (s != g.statoEnum) vm.setStato(g.id, s.key) }) } }
                    }
                    if (g.voto > 0) Stars(g.voto, size = 18)
                }
            }
            Row(Modifier.appear(1), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ onGuide(if (g.statoEnum == Stato.IN_CORSO) GuideTabs.NOW else GuideTabs.READ) }, Modifier.weight(1f)) { Text("Guida") }
                FilledTonalButton({ openMaps(g) }, Modifier.weight(1f)) { Text("Mappe") }
                if (g.statoEnum == Stato.IN_CORSO && sess == null) FilledTonalButton({ app.sessions.start(g) }, Modifier.weight(1f)) { Text("▶ Gioca", maxLines = 1) }
            }

            // ---- il tuo giocato (un gioco che non hai ancora comprato di solito non ha niente da dire qui)
            if (!g.wl || g.note.isNotBlank() || g.priorita > 0 || (g.ore ?: 0.0) > 0 || d.checklist.isNotEmpty() || d.sessioni.isNotEmpty()) SectionCard(Modifier.appear(2)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading("Il tuo gioco")
                    val ore = g.ore; val st = g.stimaOre
                    if (ore != null && ore > 0 || g.statoEnum == Stato.IN_CORSO) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(fmtOre(ore ?: 0.0), fontWeight = FontWeight.Bold, fontSize = 25.sp)
                            if (st != null && st > 0) Hint("  su circa ${fmtOre(st)}", Modifier.padding(bottom = 4.dp))
                        }
                        if (st != null && st > 0) Bar(((ore ?: 0.0) / st).toFloat(), height = 7.dp, color = LocalPalette.current.of(g.statoEnum).fg)
                    }
                    val done = d.checklist.count { it.fatto }
                    val rows = listOfNotNull(
                        g.inizio.takeIf { it.isNotEmpty() }?.let { "Iniziato" to (dataIt(it) ?: it) },
                        g.fine.takeIf { it.isNotEmpty() }?.let { "Finito" to (dataIt(it) ?: it) },
                        g.formato.takeIf { it.isNotEmpty() }?.let { "Formato" to it },
                        g.priorita.takeIf { it > 0 }?.let { p -> "Priorità" to PRIORITA.first { it.first == p }.second },
                        d.percorso?.attuale?.let { "Sei a" to it.titolo },
                        d.checklist.size.takeIf { it > 0 }?.let { "Checklist" to "$done di $it" },
                        d.sessioni.maxByOrNull { it.inizio }?.let { "Ultima sessione" to dayLabel(it.inizio) + ", " + PlayTime.fmt(it.minuti) },
                    )
                    rows.forEach { (k, v) -> Fact(k, v) }
                    if (g.note.isNotBlank()) Text(g.note.trim(), fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                    if (rows.isEmpty() && g.note.isBlank() && (ore ?: 0.0) <= 0) Hint("Non hai ancora scritto niente su questo gioco.")
                }
            }

            // ---- da sapere: solo quello che riguarda davvero questo gioco
            val onPass = if (pass) app.mercato.suGamePass(g).also { market.gamePass } else null
            val up = market.upgrade[g.id]?.takeIf { g.id !in market.upgradeNascosti }
            val value = market.valori[g.id]?.takeIf { Valore.rivendibile(g) }
            if (onPass != null) Notice(
                if (onPass.staPerUscire) "Sta per uscire da PC Game Pass" else if (g.wl) "Non comprarlo: è su PC Game Pass" else "È su PC Game Pass",
                if (onPass.staPerUscire) "Se vuoi giocarlo con l'abbonamento, comincialo adesso." else "Con l'abbonamento lo giochi su PC senza altri costi.", Modifier.appear(3), strong = onPass.staPerUscire || g.wl,
            )
            if (up != null) UpgradeCard(up, Modifier.appear(3)) { vm.hideUpgrade(g.id) }
            if (g.wl) PriceCard(vm, g, Modifier.appear(4))
            if (value != null) ValueCard(value, Modifier.appear(4))

            // ---- il gioco
            SectionCard(Modifier.appear(5)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading("Informazioni")
                    val rel = uscite?.uscite.orEmpty().firstOrNull { it.precisione == "g" && titleKey(it.titolo) == titleKey(g.titolo) && it.inizio > LocalDate.now().toString() }
                    rel?.let { Fact("Esce il", dataIt(it.inizio) ?: it.inizio) }
                    if (g.sviluppatore.isNotEmpty()) Fact("Di", g.sviluppatore)
                    if (g.genere.isNotEmpty()) Fact("Genere", g.genere)
                    g.sistema?.takeIf { it.isNotEmpty() }?.let { Fact("Sistema", it) }
                    val h = g.hltb
                    (h?.storia ?: g.stima)?.let { Fact("Storia", fmtOre(it)) }
                    h?.extra?.let { Fact("Con gli extra", fmtOre(it)) }
                    h?.completo?.let { Fact("Al 100%", fmtOre(it)) }
                    h?.voto?.let { Fact("Voto dei giocatori", "$it/100") }
                    if (g.sviluppatore.isEmpty() && g.genere.isEmpty() && h == null && g.stima == null) Hint("Non ho ancora trovato altre informazioni.")
                }
            }
        }
    }
}

@Composable
internal fun Fact(k: String, v: String) = Row(Modifier.fillMaxWidth()) {
    Text(k, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(132.dp))
    Text(v, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
}

/** Un avviso che riguarda il gioco; [strong] se conviene agire. */
@Composable
internal fun Notice(title: String, text: String, modifier: Modifier = Modifier, strong: Boolean = false, action: (@Composable () -> Unit)? = null) {
    val bg = if (strong) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val fg = if (strong) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(bg).border(1.dp, if (strong) Color.Transparent else MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, fontWeight = FontWeight.Bold, color = fg)
        Text(text, fontSize = 13.5.sp, color = fg.copy(alpha = .85f))
        action?.invoke()
    }
}

/** La versione migliorata per Switch 2 di un gioco che hai. */
@Composable
internal fun UpgradeCard(u: Upgrade, modifier: Modifier = Modifier, title: String? = null, onHide: () -> Unit) {
    val uri = LocalUriHandler.current
    val out = u.uscita <= LocalDate.now().toString()
    val p = u.prezzo
    Notice(
        title ?: "Versione migliorata per Switch 2",
        (if (p == null) "Il prezzo non è ancora stato annunciato" else if (p == 0.0) "L'aggiornamento è gratuito" else "L'aggiornamento costa ${UsatoSearch.fmt(p)}") + (if (!out) ", esce il ${dataIt(u.uscita) ?: u.uscita}" else "") + ".",
        modifier, strong = p == 0.0,
    ) {
        Row(Modifier.padding(top = 2.dp)) {
            if (u.link.isNotEmpty()) TextButton({ uri.openUri(u.link) }, contentPadding = PaddingValues(end = 14.dp)) { Text("Vedi sull'eShop") }
            TextButton(onHide) { Text("Ce l'ho già") }
        }
    }
}

/** Quanto costa adesso: eShop, nuovo e usato, e dove conviene. Le singole offerte si aprono solo se servono. */
@Composable
internal fun PriceCard(vm: MainViewModel, g: Game, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext as BacklogApp
    val uri = LocalUriHandler.current
    val market by app.mercato.data.collectAsState()
    val busy by app.mercato.busy.collectAsState()
    val all by vm.usato.collectAsState()
    val running by vm.usatoRunning.collectAsState()
    val scope = rememberCoroutineScope()
    val p = market.prezzi[g.id]
    val u = all[g.id]
    var open by rememberSaveable { mutableStateOf(false) }
    val switch = app.mercato.suSwitch(g)
    LaunchedEffect(g.id) { if (switch && p == null) app.mercato.prezzi(listOf(g)) }
    SectionCard(modifier.animateContentSize()) {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Heading("Prezzo", Modifier.weight(1f))
                g.wlPrezzo?.let { Hint("il tuo massimo è ${UsatoSearch.fmt(it)}") }
            }
            if (!switch) Hint("Per i giochi PC l'app non controlla ancora i prezzi.")
            else {
                if (p != null) PriceLine(p, g.wlPrezzo) { uri.openUri(p.link) }
                else Hint(if (busy == "prezzi") "Guardo sull'eShop…" else "Sull'eShop italiano non lo trovo.")
                Conviene.dove(p, u)?.let { Text(it.testo, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
                if (u == null && g.id !in running) TextButton({ vm.searchUsato(g.id) }, contentPadding = PaddingValues(0.dp)) { Text("Confronta con usato e nuovo in negozio") }
                else TextButton({ open = !open }, contentPadding = PaddingValues(0.dp)) { Text(if (g.id in running) "Cerco le offerte…" else if (open) "Nascondi le offerte" else "Mostra le offerte") }
                if (p != null && p.storico.size > 1) Hint("Minimo da quando lo seguo: ${UsatoSearch.fmt(p.minimo!!.prezzo)}, il ${Conviene.giornoIt(p.minimo!!.giorno)}")
                if (open) UsatoSection(vm, g)
                if (busy != "prezzi" && p != null && p.aggiornato != LocalDate.now().toString()) LaunchedEffect(p.nsuid) { scope.launch { app.mercato.prezzi(listOf(g)) } }
            }
        }
    }
}

@Composable
internal fun PriceLine(p: PrezzoEshop, max: Double?, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val now = p.prezzo
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = p.link.isNotEmpty(), onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (now == null) "Non in vendita" else if (now == 0.0) "Gratis" else UsatoSearch.fmt(now), fontSize = 23.sp, fontWeight = FontWeight.Bold, color = if (now != null && max != null && now <= max) pal.done.fg else MaterialTheme.colorScheme.onSurface)
                if (p.percento > 0) {
                    Text("-${p.percento}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pal.done.fg, modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(pal.done.bg).padding(horizontal = 8.dp, vertical = 2.dp))
                    Text(UsatoSearch.fmt(p.pieno!!), fontSize = 13.sp, textDecoration = TextDecoration.LineThrough, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Hint("eShop italiano" + (p.fineSconto?.let { " · sconto fino al ${Conviene.giornoIt(it)}" } ?: "") + if (p.minimoStorico) " · mai così basso" else "")
        }
    }
}

/** Quanto si può ricavare rivendendo la propria copia. */
@Composable
internal fun ValueCard(v: Valore, modifier: Modifier = Modifier) {
    SectionCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Heading("Se lo rivendi")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("circa ${UsatoSearch.fmt(v.stima)}", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                if (v.calo() >= 5) Text("  in calo del ${v.calo()}%", fontSize = 13.sp, color = LocalPalette.current.danger)
            }
            Hint((if (v.annunci > 0) "Stima da ${v.annunci} annunci simili su Subito e Vinted." else "Quanto lo paga CEX.") + (v.cexContanti?.takeIf { v.annunci > 0 }?.let { " CEX lo paga ${UsatoSearch.fmt(it)}." } ?: ""))
        }
    }
}
