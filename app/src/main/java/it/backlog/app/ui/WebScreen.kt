package it.backlog.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import it.backlog.core.SavedWeb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Browser interno: i siti esterni (Map Genie, Wikipedia, YouTube, offerte…) si aprono dentro l'app.
 * I login restano salvati (cookie) tra un'apertura e l'altra. Indietro torna alla pagina precedente del sito.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(url: String, gameId: String? = null, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("") }
    var current by remember { mutableStateOf(url) }
    var progress by remember { mutableIntStateOf(0) }
    var canBack by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var desktop by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var slow by remember { mutableStateOf(false) }
    var loads by remember { mutableIntStateOf(0) }
    // se la pagina non finisce di caricare entro 25 secondi, si propone di aprirla nel browser del telefono
    LaunchedEffect(loads) { slow = false; kotlinx.coroutines.delay(25_000); if (progress in 0..99) slow = true }
    val store = (ctx.applicationContext as it.backlog.app.BacklogApp).offline
    // copia salvata sul telefono: aperta dall'elenco, oppure al posto della pagina che non si carica
    val isArchive = store.isWebFile(url)
    val showingCopy = isArchive || current.startsWith("file://")
    val copyTitle = if (showingCopy) store.webPages.value.firstOrNull { p -> (p.images + p.file).any { it.isNotEmpty() && current.endsWith(it) } }?.title else null
    var savedMsg by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    /** Salva la pagina e l'immagine di quello che si vede: una mappa interattiva senza connessione resta solo come immagine. */
    fun saveOffline(w: WebView) {
        val pageUrl = current; val pageTitle = title
        scope.launch {
            savedMsg = null
            delay(350) // il tempo di chiudere il menu
            val pic = store.webImageFile(pageUrl)
            val hasPic = savePicture(w, pic)
            if (!hasPic) pic.delete()
            val isMap = withTimeoutOrNull(3000) { suspendCancellableCoroutine<Boolean> { c -> w.evaluateJavascript(MAP_JS) { r -> if (c.isActive) c.resume(r == "true") } } } ?: false
            val f = store.webArchiveFile(pageUrl)
            // una mappa pesante può non rispondere: dopo 20 secondi si tiene l'immagine
            val page = withTimeoutOrNull(20_000) { suspendCancellableCoroutine<String?> { c -> w.saveWebArchive(f.absolutePath, false) { p -> if (c.isActive) c.resume(p) } } }
            if (page == null && !hasPic) { savedMsg = "Non sono riuscito a salvare questa pagina."; return@launch }
            val links = gameId?.let { g -> webMapLinks((ctx.applicationContext as it.backlog.app.BacklogApp).guide.data(g).value).map { l -> l.url } }.orEmpty()
            val onMapSite = links.any { l -> url == l || SavedWeb.under(pageUrl, l) }
            store.addWeb(SavedWeb(pageTitle.ifBlank { pageUrl }, pageUrl, if (page != null) f.absolutePath else "", System.currentTimeMillis(), from = url, game = gameId, images = if (hasPic) listOf(pic.absolutePath) else emptyList(), map = isMap))
            savedMsg = (if (isMap && hasPic) "Salvata l'immagine della zona che vedi: senza connessione la mappa non si muove. Per un'altra zona spostati e salva di nuovo." else "Pagina salvata.") +
                (if (gameId == null) " La trovi in In gioco, tra le pagine salvate." else if (isMap || onMapSite) " La trovi nella guida del gioco: Mappe, filtro Offline." else " La trovi nella guida del gioco: Guida, Salvate.")
        }
    }
    // senza connessione si prova la memoria del browser: se il sito permette di conservarla, la mappa già aperta torna con i suoi segnalini
    var offlineNow by remember { mutableStateOf(!isArchive && !online(ctx)) }
    var offlineNoteClosed by remember { mutableStateOf(false) }
    fun reload() {
        offlineNow = !showingCopy && !online(ctx)
        web?.let { w -> w.settings.cacheMode = cacheMode(offlineNow); w.reload() }
    }
    fun openOutside() { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current))) } }
    BackHandler { if (web?.canGoBack() == true) web?.goBack() else onClose() }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush(); web?.destroy() } }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(copyTitle ?: title.ifEmpty { "Caricamento…" }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 16.sp)
                    Text(if (showingCopy) "Copia salvata sul telefono" else Uri.parse(current).host.orEmpty().removePrefix("www."), maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { IconButton(onClose) { Icon(Icons.Filled.Close, "Chiudi") } },
            actions = {
                IconButton({ reload() }) { Icon(Icons.Filled.Refresh, "Ricarica") }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "Altro") }
                    DropdownMenu(menu, { menu = false }) {
                        if (canBack) DropdownMenuItem(text = { Text("Pagina precedente") }, onClick = { menu = false; web?.goBack() })
                        DropdownMenuItem(text = { Text(if (desktop) "Versione per telefono" else "Versione desktop") }, onClick = {
                            menu = false; desktop = !desktop
                            web?.let { w -> w.settings.userAgentString = ua(w, desktop); w.settings.useWideViewPort = true; w.reload() }
                        })
                        if (!showingCopy && problem == null) DropdownMenuItem(text = { Text("Salva per leggere offline") }, onClick = { menu = false; web?.let { saveOffline(it) } })
                        if (!showingCopy) DropdownMenuItem(text = { Text("Apri nel browser") }, onClick = { menu = false; openOutside() })
                        if (!showingCopy) DropdownMenuItem(text = { Text("Condividi link") }, onClick = {
                            menu = false
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current), null))
                        })
                    }
                }
            },
        )
    }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        // senza queste misure il WebView si comporta come "alto quanto il contenuto" e dice alla pagina che lo schermo è alto 0:
                        // menu, filtri e ricerca dei siti (Map Genie) si aprono ma restano invisibili
                        layoutParams = android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.mediaPlaybackRequiresUserGesture = false
                        // le copie offline (.mht) sono file dell'app: solo per quelle si permette l'accesso ai file
                        settings.allowFileAccess = isArchive
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        // alcuni siti (controlli anti-bot, mappe) rifiutano i browser "interni": ci si presenta come Chrome
                        settings.userAgentString = ua(this, false)
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                                val u = req.url
                                if (u.scheme == "http" || u.scheme == "https") return false
                                // link speciali (app di YouTube, Play Store, mail…): li apre il telefono
                                runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                return true
                            }
                            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) { current = u ?: current; problem = null; loads++ }
                            override fun onReceivedError(view: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                                if (req.isForMainFrame) problem = "La pagina non si carica (${err.description}). Controlla la connessione."
                            }
                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                // la pagina (spesso una mappa molto pesante) ha fatto chiudere il motore web: non si chiude l'app
                                problem = "La pagina è troppo pesante per il browser interno e si è chiusa."
                                if (web === view) web = null
                                (view.parent as? android.view.ViewGroup)?.removeView(view)
                                view.destroy()
                                return true
                            }
                            override fun onPageFinished(view: WebView, u: String?) {
                                canBack = view.canGoBack(); current = u ?: current
                                CookieManager.getInstance().flush()
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView, p: Int) { progress = p }
                            override fun onReceivedTitle(view: WebView, t: String?) { title = t.orEmpty() }
                        }
                        settings.cacheMode = cacheMode(offlineNow)
                        loadUrl(url)
                        web = this
                    }
                },
            )
            if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            savedMsg?.let { m ->
                Text(m, fontSize = 13.sp, color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(10.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xE617804C)).padding(horizontal = 12.dp, vertical = 8.dp))
                LaunchedEffect(m) { delay(8000); savedMsg = null }
            }
            val offlineCopy = if ((problem != null || offlineNow) && !showingCopy) store.webFor(current, url) else null
            val msg = problem ?: if (offlineNow && !showingCopy && !offlineNoteClosed) "Sei senza connessione: vedi quello che il telefono ha conservato dall'ultima visita, può mancare qualcosa." else if (slow) "La pagina ci mette molto a caricare. Alcuni siti di mappe funzionano meglio nel browser del telefono o in versione desktop." else null
            if (msg != null) Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(msg, fontSize = 14.sp)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    offlineCopy?.let { c -> Button({ problem = null; web?.settings?.allowFileAccess = true; web?.loadUrl("file://" + c.main) }) { Text("Apri la copia offline") } }
                    Button({ openOutside() }) { Text("Apri nel browser") }
                    if (web != null) OutlinedButton({ problem = null; slow = false; reload() }) { Text("Ricarica") }
                    if (web != null && !desktop) OutlinedButton({
                        desktop = true; problem = null; slow = false
                        web?.let { w -> w.settings.userAgentString = ua(w, true); w.reload() }
                    }) { Text("Versione desktop") }
                    TextButton({ problem = null; slow = false; offlineNoteClosed = true }) { Text("Chiudi") }
                }
            }
        }
    }
}

private fun online(ctx: android.content.Context) =
    (ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).activeNetwork != null

private fun cacheMode(offline: Boolean) =
    if (offline) android.webkit.WebSettings.LOAD_CACHE_ELSE_NETWORK else android.webkit.WebSettings.LOAD_DEFAULT

/** La pagina contiene una mappa interattiva? (le librerie di mappe più usate, o un disegno grande) */
private const val MAP_JS = "(function(){if(document.querySelector('.leaflet-container,.mapboxgl-map,.maplibregl-map,.ol-viewport,iframe[src*=\"map\" i]'))return true;" +
    "return Array.from(document.querySelectorAll('canvas')).some(function(c){return c.clientWidth*c.clientHeight>innerWidth*innerHeight*0.25})})()"

/** User agent come Chrome per Android (senza il segno "wv" dei browser interni); in versione desktop come Chrome per PC. */
private fun ua(w: WebView, desktop: Boolean): String {
    val def = android.webkit.WebSettings.getDefaultUserAgent(w.context)
    val chrome = Regex("Chrome/[\\d.]+").find(def)?.value ?: "Chrome/131.0.0.0"
    return if (desktop) "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    else def.replace("; wv", "").replace(Regex("Version/[\\d.]+ "), "")
}
