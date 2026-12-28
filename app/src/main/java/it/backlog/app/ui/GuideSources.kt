package it.backlog.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.backlog.app.BacklogApp
import it.backlog.app.data.GuideRepo
import it.backlog.app.work.WikiDownloadWorker
import it.backlog.core.Game
import it.backlog.core.GuideData
import it.backlog.core.MapSites
import it.backlog.core.MediaWiki
import it.backlog.core.NintendoEu
import it.backlog.core.SavedLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Guida di un gioco: scheda "Fonti"

/** "Fonti e download": quale wiki si legge, copie offline, siti di mappe e altre wiki. */
@Composable
internal fun SourcesTab(g: Game, data: GuideData, searching: Boolean, mapsBusy: Boolean, onSearchSources: () -> Unit, onSearchMaps: () -> Unit) {
    val guide = (LocalContext.current.applicationContext as BacklogApp).guide
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val api = data.wikiApi
    var site by remember(api) { mutableStateOf<MediaWiki.Site?>(null) }
    var changing by rememberSaveable { mutableStateOf(false) }
    var url by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var webMsg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(api) { site = api?.let { a -> runCatching { withContext(Dispatchers.IO) { guide.wiki(a).site() } }.getOrNull() } }
    // link di una mappa da salvare a mano
    var mgAsk by rememberSaveable { mutableStateOf(false) }
    var mgUrl by rememberSaveable { mutableStateOf("") }
    var mgName by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    LazyColumn(state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading("Fonti e download") }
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
        if (api != null && !changing) item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading("Wiki in uso"); Text(site?.name ?: "Wiki", fontWeight = FontWeight.SemiBold)
                            Hint(site?.base?.removePrefix("https://") ?: api.removePrefix("https://").removeSuffix("/api.php"))
                        }
                        FilledTonalButton({ changing = true }) { Text("Cambia") }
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
            }
        }
        if (api != null) item { OfflineCard(g, api, site?.name) }
        // ---- siti di mappe (MapSites.SITES), mappe dedicate alla serie e link salvati
        item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading("Siti di mappe")
                    val links = webMapLinks(data)
                    Hint(if (links.isEmpty()) "Nessuna pagina trovata finora." else "Si aprono dentro l'app con il sito originale: restano il tuo account e i progressi salvati lì.")
                    links.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { uri.openUri(l.url) }.padding(vertical = 4.dp)) {
                                Text(l.nome, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(l.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({
                                scope.launch {
                                    guide.update(g.id) { d ->
                                        d.copy(mappeWeb = d.mappeWeb.filter { it.url != l.url }, mapGenieMappe = d.mapGenieMappe.filter { it.url != l.url }, mapGenie = d.mapGenie?.takeIf { it != l.url }, mappeRecenti = d.mappeRecenti.filter { it.id != l.url })
                                    }
                                }
                            }) { Icon(Icons.Filled.Clear, "Togli") }
                        }
                    }
                    val status by guide.mapSiteStatus.collectAsState()
                    status[g.id]?.let { rs ->
                        val missing = rs.filter { it.link == null && it.status != MapSites.UNREACHABLE }.joinToString { it.site }
                        val silent = rs.filter { it.status == MapSites.UNREACHABLE }.joinToString { it.site }
                        if (missing.isNotEmpty()) Text("Non hanno questo gioco: $missing", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (silent.isNotEmpty()) Text("Non hanno risposto (riprova più tardi): $silent", fontSize = 12.sp, color = LocalPalette.current.danger)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onSearchMaps, enabled = !mapsBusy) { Text(if (mapsBusy) "Cerco…" else "Cerca di nuovo") }
                        FilledTonalButton({ mgAsk = !mgAsk }) { Text(if (mgAsk) "Chiudi" else "+ Link") }
                    }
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
        item {
            SectionCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Heading("Altre wiki e guide")
                    Hint("Siti che non si possono leggere nell'app: li trovi in Guida, sotto Altri siti, e si aprono nel browser interno.")
                    data.wikiWeb.forEach { l ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { uri.openUri(l.url) }.padding(vertical = 4.dp)) {
                                Text(l.nome, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(l.url.removePrefix("https://").removePrefix("www."), fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton({ scope.launch { guide.update(g.id) { d -> d.copy(wikiWeb = d.wikiWeb.filter { it.url != l.url }) } } }) { Icon(Icons.Filled.Clear, "Togli") }
                        }
                    }
                    if (api != null) FilledTonalButton({ changing = true; scope.launch { list.animateScrollToItem(0) } }) { Text("+ Aggiungi") }
                }
            }
        }
        item {
            TextButton(onSearchSources, enabled = !searching) { Text(if (searching) "Cerco le fonti…" else "Cerca di nuovo tutte le fonti") }
        }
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
