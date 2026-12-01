package it.backlog.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.MainViewModel
import it.backlog.core.CatalogHit
import it.backlog.core.FORMATI
import it.backlog.core.GENERI
import it.backlog.core.Game
import it.backlog.core.PIATTAFORME
import it.backlog.core.PRIORITA
import it.backlog.core.Stato
import it.backlog.core.UsatoSearch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(vm: MainViewModel, gameId: String?, onGuide: (String) -> Unit = {}, onBack: () -> Unit) {
    val isNew = gameId == null
    var g by remember { mutableStateOf<Game?>(if (isNew) Game(id = vm.newId(), titolo = "") else null) }
    val all by vm.games.collectAsState()
    val live = all?.firstOrNull { it.id == gameId }
    LaunchedEffect(gameId) { if (!isNew) g = vm.repo.game(gameId!!) }
    // Copertina e durata trovate in background mentre la scheda è aperta: si aggiornano anche qui.
    LaunchedEffect(live?.copertinaUrl, live?.hltb, live?.copertinaEsito) {
        val cur = g
        if (live != null && cur != null) g = cur.copy(copertinaUrl = live.copertinaUrl ?: cur.copertinaUrl, hltb = live.hltb ?: cur.hltb, stima = cur.stima ?: live.stima, copertinaEsito = live.copertinaEsito)
    }
    var confirmDelete by remember { mutableStateOf(false) }
    val openMG = rememberMapGenieOpener()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Nuovo gioco" else "Scheda del gioco") },
                navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") } },
                actions = {
                    if (!isNew) TextButton({ g?.let { openMG(it) } }) { Text("Map Genie") }
                    if (!isNew) TextButton({ onGuide(gameId!!) }) { Text("Guida") }
                    if (!isNew) IconButton({ confirmDelete = true }) { Icon(Icons.Filled.Delete, "Elimina") }
                    TextButton(
                        enabled = g?.titolo?.isNotBlank() == true,
                        onClick = { g?.let { vm.save(it.copy(titolo = it.titolo.trim()), isNew) }; onBack() },
                    ) { Text("Salva", fontWeight = FontWeight.Bold) }
                },
            )
        },
    ) { pad ->
        val cur = g
        if (cur == null) { Column(Modifier.padding(pad).padding(24.dp)) { CircularProgressIndicator() }; return@Scaffold }
        Column(
            Modifier.padding(pad).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isNew) FinderBlock(vm, cur.piattaforma) { h -> g = applyHit(cur, h) }
            Form(vm, cur, isNew, onCover = { url -> g = g?.copy(copertinaUrl = url, copertinaEsito = "foto tua") }) { g = it }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Eliminare il gioco?") },
        text = { Text("\"${g?.titolo}\" verrà tolto dal backlog.") },
        confirmButton = { TextButton({ confirmDelete = false; vm.delete(gameId!!); onBack() }) { Text("Elimina") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Annulla") } },
    )
}

private fun applyHit(g: Game, h: CatalogHit) = g.copy(
    titolo = h.titolo, piattaforma = h.piattaforma, anno = h.anno ?: g.anno,
    sviluppatore = h.editore.ifEmpty { g.sviluppatore }, genere = h.genere.ifEmpty { g.genere },
    copertinaUrl = h.img.ifEmpty { null } ?: g.copertinaUrl, steamId = h.steamId ?: g.steamId, sistema = h.sistema ?: g.sistema,
)

/** Ricerca del gioco: istantanea nei cataloghi sul telefono, e "Cerca online" su Nintendo e Steam. */
@Composable
private fun FinderBlock(vm: MainViewModel, plat: String, onPick: (CatalogHit) -> Unit) {
    var q by remember { mutableStateOf("") }
    var local by remember { mutableStateOf<List<CatalogHit>>(emptyList()) }
    var online by remember { mutableStateOf<List<CatalogHit>?>(null) }
    var onlineMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(q) {
        delay(150)
        local = if (q.trim().length >= 2) vm.searchLocal(q, plat) else emptyList()
        online = null; onlineMsg = null
    }
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cerca il gioco", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { q = it; picked = null }, placeholder = { Text("Titolo, anche parziale") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = q.trim().length >= 2 && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val (r, fails) = vm.searchOnline(q.trim())
                            online = r
                            onlineMsg = when {
                                fails.size == 2 -> "Ricerca online non riuscita: controlla la connessione"
                                fails.isNotEmpty() -> "${fails[0]} non ha risposto"
                                r.isEmpty() -> "Nessun risultato online"
                                else -> null
                            }
                            busy = false
                        }
                    },
                ) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Online") }
            }
            Text("Mentre scrivi cerco nei cataloghi sul telefono (Nintendo eShop, Steam, console retro); \"Online\" interroga il sito Nintendo e il negozio Steam.",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            picked?.let { Text("✓ Dati compilati da: $it", color = LocalPalette.current.done.fg, fontSize = 13.sp) }
            val shown = (online.orEmpty() + local).distinctBy { it.titolo.lowercase() + it.piattaforma }.take(16)
            if (picked == null) shown.forEach { h ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(h); picked = h.titolo + " (" + h.fonte + ")" }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(h.titolo, h.img.ifEmpty { null }, h.piattaforma, Modifier.size(44.dp), small = true)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.titolo, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(listOfNotNull(h.sistema ?: h.piattaforma, h.anno?.toString(), h.editore.ifEmpty { null }, h.fonte).joinToString(" · "),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            onlineMsg?.let { Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (q.trim().length >= 2 && shown.isEmpty() && online == null) Text("Non è nei cataloghi sul telefono: prova \"Online\", oppure compila i campi qui sotto.", fontSize = 13.sp)
        }
    }
}

@Composable
private fun Form(vm: MainViewModel, g: Game, isNew: Boolean, onCover: (String) -> Unit, set: (Game) -> Unit) {
    val uri = LocalUriHandler.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u -> if (u != null) vm.setCoverFromUri(g.id, u, onCover) }
    var camUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = camUri; if (ok && u != null) vm.setCoverFromUri(g.id, u, onCover) }
    Row(verticalAlignment = Alignment.Top) {
        Cover(g.titolo.ifEmpty { "Nuovo gioco" }, g.copertinaUrl, g.piattaforma, Modifier.width(120.dp))
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!isNew) {
                OutlinedButton({ vm.refreshCover(g.id) }) { Text("Cerca online") }
                g.copertinaEsito?.let { Text("Copertina: $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else Text("Se manca, la copertina viene cercata online dopo il salvataggio.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton({ gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("Dalla galleria") }
            OutlinedButton({
                val f = java.io.File(ctx.cacheDir, "foto").apply { mkdirs() }.resolve("scatto.jpg")
                val u = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                camUri = u
                camera.launch(u)
            }) { Text("Scatta una foto") }
        }
    }
    OutlinedTextField(g.titolo, { set(g.copy(titolo = it)) }, label = { Text("Titolo") }, singleLine = true, modifier = Modifier.fillMaxWidth())

    Text("STATO", fontSize = 11.sp, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Stato.entries.forEach { s ->
            FilterChip(g.stato == s.key, {
                val today = LocalDate.now().toString()
                set(g.copy(stato = s.key, inizio = if (s == Stato.IN_CORSO && g.inizio.isEmpty()) today else g.inizio,
                    fine = if (s == Stato.GIOCATO && g.fine.isEmpty()) today else g.fine))
            }, label = { Text(s.label) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Picker("Piattaforma", g.piattaforma, PIATTAFORME, { it }, { set(g.copy(piattaforma = it, altrePiattaforme = g.altrePiattaforme - it)) }, Modifier.weight(1f))
        Picker("Formato", g.formato, FORMATI, { it.ifEmpty { "—" } }, { set(g.copy(formato = it)) }, Modifier.weight(1f))
    }
    Text("CE L'HAI ANCHE SU", fontSize = 11.sp, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (PIATTAFORME - g.piattaforma - "Altro").forEach { p ->
            FilterChip(p in g.altrePiattaforme, {
                set(g.copy(altrePiattaforme = if (p in g.altrePiattaforme) g.altrePiattaforme - p else g.altrePiattaforme + p))
            }, label = { Text(p) })
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Picker("Genere", g.genere, listOf("") + GENERI + listOfNotNull(g.genere.takeIf { it.isNotEmpty() && it !in GENERI }), { it.ifEmpty { "—" } }, { set(g.copy(genere = it)) }, Modifier.weight(1f))
        NumField("Anno", g.anno?.toString(), Modifier.weight(1f)) { set(g.copy(anno = it?.toInt())) }
    }
    OutlinedTextField(g.sviluppatore, { set(g.copy(sviluppatore = it.take(60))) }, label = { Text("Sviluppatore / Editore") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Picker("Priorità", g.priorita, PRIORITA.map { it.first }, { p -> PRIORITA.first { it.first == p }.second }, { set(g.copy(priorita = it)) }, Modifier.weight(1f))
        NumField("Ore giocate", g.ore?.let { fmtNum(it) }, Modifier.weight(1f)) { set(g.copy(ore = it)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DateField("Iniziato il", g.inizio, Modifier.weight(1f)) { set(g.copy(inizio = it)) }
        DateField("Finito il", g.fine, Modifier.weight(1f)) { set(g.copy(fine = it)) }
    }
    NumField("Durata stimata (ore)", g.stima?.let { fmtNum(it) }, Modifier.fillMaxWidth()) { set(g.copy(stima = it)) }

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("HowLongToBeat", fontWeight = FontWeight.Bold)
            val h = g.hltb
            if (h != null) {
                Text("Storia ${fmtOre(h.storia)} · Extra ${fmtOre(h.extra)} · Completo ${fmtOre(h.completo)}")
                h.voto?.let { Text("Voto dei giocatori: $it/100", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp) }
                if (h.nome != null && h.id != null) TextButton({ uri.openUri("https://howlongtobeat.com/game/${h.id}") }) { Text("Apri \"${h.nome}\" su HowLongToBeat") }
            } else Text(if (isNew) "Le durate vengono cercate dopo il salvataggio." else "Durate non ancora trovate.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            if (!isNew) OutlinedButton({ vm.refreshHltb(g.id) }) { Text(if (h == null) "Cerca durata" else "Aggiorna durata") }
        }
    }

    Text("VOTO", fontSize = 11.sp, letterSpacing = 1.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Stars(g.voto, { set(g.copy(voto = it)) })
    OutlinedTextField(g.note, { set(g.copy(note = it)) }, label = { Text("Note") }, minLines = 3, modifier = Modifier.fillMaxWidth())

    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("In wishlist (da comprare)", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(g.wl, { set(g.copy(wl = it, wlAggiunto = if (it) g.wlAggiunto ?: LocalDate.now().toString() else g.wlAggiunto)) })
            }
            if (g.wl) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Picker("Formato voluto", g.wlFormato, listOf("", "Fisico", "Digitale"), { it.ifEmpty { "Indifferente" } }, { set(g.copy(wlFormato = it)) }, Modifier.weight(1f))
                    NumField("Prezzo massimo €", g.wlPrezzo?.let { fmtNum(it) }, Modifier.weight(1f)) { set(g.copy(wlPrezzo = it)) }
                }
                OutlinedTextField(g.wlNegozio, { set(g.copy(wlNegozio = it)) }, label = { Text("Negozio") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(g.wlLink, { set(g.copy(wlLink = it.trim())) }, label = { Text("Link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    if (!isNew && g.tuttePiattaforme.any { it == "Switch" || it == "Switch 2" }) UsatoSection(vm, g)
    HorizontalDivider()
    OutlinedTextField(g.copertinaUrl.orEmpty(), { set(g.copy(copertinaUrl = it.trim().ifEmpty { null })) },
        label = { Text("Indirizzo della copertina (facoltativo)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.size(40.dp))
}

private fun fmtNum(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString().replace('.', ',')

@Composable
private fun NumField(label: String, value: String?, modifier: Modifier, onChange: (Double?) -> Unit) {
    var text by remember(value == null) { mutableStateOf(value.orEmpty()) }
    OutlinedTextField(
        text, { t ->
            val clean = t.filter { it.isDigit() || it == ',' || it == '.' }.take(8)
            text = clean
            onChange(clean.replace(',', '.').toDoubleOrNull())
        },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}

/** Data come AAAA-MM-GG (stesso formato della versione web). */
@Composable
private fun DateField(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val ok = value.isEmpty() || runCatching { LocalDate.parse(value) }.isSuccess
    OutlinedTextField(
        value, { onChange(it.filter { c -> c.isDigit() || c == '-' }.take(10)) }, label = { Text(label) }, singleLine = true,
        placeholder = { Text("AAAA-MM-GG") }, isError = !ok, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

@Composable
private fun UsatoSection(vm: MainViewModel, g: Game) {
    val all by vm.usato.collectAsState()
    val running by vm.usatoRunning.collectAsState()
    val r = all[g.id]
    val uri = LocalUriHandler.current
    val busy = g.id in running
    SectionCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Offerte usato", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton({ vm.searchUsato(g.id) }, enabled = !busy) {
                    if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text(if (r == null) "Cerca usato" else "Aggiorna")
                }
            }
            if (r == null) Text("Cerca su CEX, Subito, Vinted e Amazon (prezzo del nuovo). I giochi in wishlist si controllano da soli ogni settimana.",
                fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else {
                Text(r.consiglio, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold,
                    color = if (r.sottoSoglia) LocalPalette.current.done.fg else MaterialTheme.colorScheme.onSurface)
                r.nuovo?.let { n ->
                    Row(Modifier.fillMaxWidth().clickable { uri.openUri(n.link) }.padding(vertical = 2.dp)) {
                        Text("Nuovo · ${n.sito}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(UsatoSearch.fmt(n.prezzo), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                r.offerte.forEach { o ->
                    Column(Modifier.fillMaxWidth().clickable { uri.openUri(o.link) }.padding(vertical = 4.dp)) {
                        Row {
                            Text(o.sito, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(60.dp))
                            Text(o.titolo, fontSize = 13.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(" " + UsatoSearch.fmt(o.totale), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Text(
                            listOfNotNull(
                                "${UsatoSearch.fmt(o.prezzo)} + spedizione ${o.spedizione?.let { s -> UsatoSearch.fmt(s) } ?: "?"}" + if (o.stima) " (stima)" else "",
                                o.condizioni.ifEmpty { null }, o.note.ifEmpty { null },
                            ).joinToString(" · "),
                            fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    "Controllato il ${r.aggiornato.take(10)} · " + r.siti.entries.joinToString(" · ") { (k, v) -> "$k: $v" } + " · eBay e Wallapop non controllati",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
