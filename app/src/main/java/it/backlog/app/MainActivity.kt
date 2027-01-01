package it.backlog.app

import it.backlog.app.ui.SummaryScreen
import it.backlog.app.ui.RegistaScreen
import it.backlog.app.ui.Nav
import it.backlog.app.ui.MercatoScreen
import it.backlog.app.ui.LocalShared
import it.backlog.app.ui.LocalScreen
import it.backlog.app.ui.InquadraScreen
import it.backlog.app.ui.FotoGiochiScreen
import it.backlog.app.data.GuideRepo
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.ExperimentalSharedTransitionApi
import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import it.backlog.app.ui.BulkAction
import it.backlog.app.ui.PickDialog
import it.backlog.app.ui.SelectionBar
import it.backlog.app.ui.StatsScreen
import it.backlog.app.ui.SteamUi
import it.backlog.app.ui.UpdateBanner
import it.backlog.app.ui.GuideScreen
import it.backlog.app.ui.MapScreen
import it.backlog.app.ui.WebScreen
import it.backlog.app.ui.CategoryScreen
import it.backlog.app.ui.GuideSearchScreen
import it.backlog.app.ui.KeepScreenOn
import it.backlog.app.ui.SessionBar
import it.backlog.app.ui.PlayingScreen
import androidx.compose.material.icons.filled.Refresh
import it.backlog.app.ui.MapSource
import it.backlog.app.ui.WikiPageScreen
import android.net.Uri
import it.backlog.app.ui.UpdateUiState
import it.backlog.app.ui.apply
import it.backlog.app.ui.label
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import it.backlog.app.ui.BacklogTheme
import it.backlog.app.ui.EditScreen
import it.backlog.app.ui.GuideTabs
import it.backlog.app.ui.LibraryScreen
import it.backlog.app.ui.ReleasesScreen
import it.backlog.app.ui.SettingsScreen
import it.backlog.app.ui.WishlistScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startTab.value = intent?.getStringExtra("tab")
        setContent { BacklogTheme { App() } }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        startTab.value = intent.getStringExtra("tab")
    }

    companion object {
        /** Scheda da aprire (es. dalla notifica della sessione: "ingioco"). */
        val startTab = androidx.compose.runtime.mutableStateOf<String?>(null)
    }
}

/** schermate legate a un gioco (il suo id è nell'argomento "id") */
private val GAME_ROUTES = setOf("gioco", "scheda", "inquadra", "guida", "cerca", "categoria", "wiki", "mappa", "mappamia")

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val TABS = listOf(
    Tab("libreria", "Libreria", Icons.Filled.Home),
    Tab("ingioco", "In gioco", Icons.Filled.PlayArrow),
    Tab("uscite", "Uscite", Icons.Filled.DateRange),
    Tab("wishlist", "Wishlist", Icons.Filled.ShoppingCart),
    Tab("statistiche", "Statistiche", Icons.Filled.Star),
)

@Composable
private fun App(vm: MainViewModel = viewModel()) {
    val nav = rememberNavController()
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as BacklogApp
    // durante una sessione di gioco lo schermo resta acceso in tutta l'app
    val activeSession by app.sessions.active.collectAsState()
    KeepScreenOn(activeSession != null)
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) }
    // Tutti i link http(s) dell'app si aprono nel browser interno; gli altri (mail, app…) li apre il telefono.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val uriHandler = remember(nav) {
        object : androidx.compose.ui.platform.UriHandler {
            override fun openUri(uri: String) {
                if (uri.startsWith("http://") || uri.startsWith("https://")) {
                    // dalle schermate di un gioco si passa anche il gioco: le pagine salvate offline finiscono nella sua guida
                    val at = nav.currentBackStackEntry
                    val game = at?.arguments?.getString("id")?.takeIf { at.destination.route.orEmpty().substringBefore('/') in GAME_ROUTES }
                    nav.navigate("web?u=" + Uri.encode(uri) + "&g=" + Uri.encode(game.orEmpty()))
                } else if (app.offline.isWebFile(uri)) nav.navigate("web?u=" + Uri.encode(uri))
                else runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(uri))) }
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalUriHandler provides uriHandler) {
    @OptIn(ExperimentalSharedTransitionApi::class)
    SharedTransitionLayout(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { androidx.compose.runtime.CompositionLocalProvider(LocalShared provides this) {
    NavHost(nav, startDestination = "main", enterTransition = { Nav.enter }, exitTransition = { Nav.exit }, popEnterTransition = { Nav.popEnter }, popExitTransition = { Nav.popExit }) {
        composable("web?u={u}&g={g}", arguments = listOf("u", "g").map { k -> navArgument(k) { type = NavType.StringType; defaultValue = "" } }) { e ->
            WebScreen(e.arguments?.getString("u").orEmpty(), e.arguments?.getString("g")?.ifEmpty { null }) { nav.popBackStack() }
        }
        composable("main") { androidx.compose.runtime.CompositionLocalProvider(LocalScreen provides this) { Main(vm, nav) } }
        composable("gioco/nuovo") { EditScreen(vm, null, onPhoto = { nav.navigate("foto") }) { nav.popBackStack() } }
        composable("foto") { FotoGiochiScreen(vm) { nav.popBackStack("main", false) } }
        composable("programma") { RegistaScreen(vm, { nav.popBackStack() }) { id -> nav.navigate("scheda/$id") } }
        composable("occasioni") { MercatoScreen(vm, { nav.popBackStack() }) { id -> nav.navigate("scheda/$id") } }
        composable("scheda/{id}?da={da}", arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("da") { type = NavType.StringType; defaultValue = "" })) { e ->
            val id = e.arguments?.getString("id").orEmpty()
            androidx.compose.runtime.CompositionLocalProvider(LocalScreen provides this) {
                SummaryScreen(vm, id, e.arguments?.getString("da")?.ifEmpty { null }, onBack = { nav.popBackStack() }, onEdit = { nav.navigate("gioco/$id") }, onGuide = { t -> nav.navigate("guida/$id?tab=$t") })
            }
        }
        composable("gioco/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            EditScreen(vm, e.arguments?.getString("id")) { nav.popBackStack() }
        }
        // ---------- guida del gioco ----------
        fun wikiRoute(id: String, api: String, t: String) = "wiki/$id?api=${Uri.encode(api)}&t=${Uri.encode(t)}"
        fun mapRoute(id: String, api: String, t: String) = "mappa/$id?api=${Uri.encode(api)}&t=${Uri.encode(t)}"
        val guideArgs = listOf(
            navArgument("id") { type = NavType.StringType },
            navArgument("api") { type = NavType.StringType; defaultValue = "" },
            navArgument("t") { type = NavType.StringType; defaultValue = "" },
        )
        fun spot(id: String, s: GuideRepo.SuMappa) { if (s.mia != null) nav.navigate("mappamia/$id?m=${Uri.encode(s.mia)}&s=${Uri.encode(s.segnaposto)}") else if (s.api != null) nav.navigate(mapRoute(id, s.api, s.titolo) + "&s=${Uri.encode(s.segnaposto)}") }
        composable("inquadra/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            val id = e.arguments?.getString("id").orEmpty()
            InquadraScreen(id, { nav.popBackStack() }, { a, t -> nav.navigate(wikiRoute(id, a, t)) }) { q -> nav.navigate("cerca/$id?q=${Uri.encode(q)}") }
        }
        composable("cerca/{id}?q={q}", arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("q") { type = NavType.StringType; defaultValue = "" })) { e ->
            val id = e.arguments?.getString("id").orEmpty()
            GuideSearchScreen(
                id, e.arguments?.getString("q").orEmpty(), onBack = { nav.popBackStack() }, onPage = { a, t -> nav.navigate(wikiRoute(id, a, t)) },
                onPersonalMap = { m -> nav.navigate("mappamia/$id?m=${Uri.encode(m)}") },
            )
        }
        composable("guida/{id}?tab={tab}", arguments = listOf(navArgument("id") { type = NavType.StringType }, navArgument("tab") { type = NavType.IntType; defaultValue = 0 })) { e ->
            val id = e.arguments?.getString("id").orEmpty()
            GuideScreen(
                startTab = e.arguments?.getInt("tab") ?: 0,
                onSearch = { nav.navigate("cerca/$id") }, onFrame = { nav.navigate("inquadra/$id") }, onSpot = { s -> spot(id, s) }, onOpenGame = { nav.navigate("scheda/$id") },
                gameId = id, onBack = { nav.popBackStack() }, onPage = { a, t -> nav.navigate(wikiRoute(id, a, t)) },
                onMap = { a, t -> nav.navigate(mapRoute(id, a, t)) },
                onPersonalMap = { m -> nav.navigate("mappamia/$id?m=${Uri.encode(m)}") },
                onCategory = { a, c -> nav.navigate("categoria/$id?api=${Uri.encode(a)}&c=${Uri.encode(c)}") },
            )
        }
        composable(
            "categoria/{id}?api={api}&c={c}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("api") { type = NavType.StringType; defaultValue = "" },
                navArgument("c") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { e ->
            val id = e.arguments?.getString("id").orEmpty(); val api = e.arguments?.getString("api").orEmpty()
            CategoryScreen(
                id, api, e.arguments?.getString("c").orEmpty(), onBack = { nav.popBackStack() },
                onPage = { t -> nav.navigate(wikiRoute(id, api, t)) },
                onCategory = { c -> nav.navigate("categoria/$id?api=${Uri.encode(api)}&c=${Uri.encode(c)}") },
            )
        }
        composable("wiki/{id}?api={api}&t={t}", arguments = guideArgs) { e ->
            val id = e.arguments?.getString("id").orEmpty(); val api = e.arguments?.getString("api").orEmpty()
            WikiPageScreen(id, api, e.arguments?.getString("t").orEmpty(), onBack = { nav.popBackStack() }, onPage = { t -> nav.navigate(wikiRoute(id, api, t)) })
        }
        composable("mappa/{id}?api={api}&t={t}&s={s}", arguments = guideArgs + navArgument("s") { type = NavType.StringType; defaultValue = "" }) { e ->
            val id = e.arguments?.getString("id").orEmpty(); val api = e.arguments?.getString("api").orEmpty()
            MapScreen(id, api, MapSource.Wiki(e.arguments?.getString("t").orEmpty()), onBack = { nav.popBackStack() }, onPage = { t -> nav.navigate(wikiRoute(id, api, t)) },
                onPersonalMap = { m -> nav.navigate("mappamia/$id?m=${Uri.encode(m)}") }, select = e.arguments?.getString("s")?.ifEmpty { null })
        }
        composable("mappamia/{id}?m={m}&s={s}", arguments = listOf(navArgument("s") { type = NavType.StringType; defaultValue = "" }, navArgument("id") { type = NavType.StringType }, navArgument("m") { type = NavType.StringType; defaultValue = "" })) { e ->
            val id = e.arguments?.getString("id").orEmpty()
            // una mappa copiata resta legata alla sua wiki
            val gd = app.guide.data(id).value
            val api = gd.mappe.firstOrNull { it.id == e.arguments?.getString("m") }?.wiki ?: gd.wikiApi.orEmpty()
            MapScreen(id, api, MapSource.Personal(e.arguments?.getString("m").orEmpty()), onBack = { nav.popBackStack() }, onPage = { t -> if (api.isNotEmpty()) nav.navigate(wikiRoute(id, api, t)) }, select = e.arguments?.getString("s")?.ifEmpty { null })
        }
    }
    } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Main(vm: MainViewModel, root: NavHostController) {
    val tabs = rememberNavController()
    val wanted by MainActivity.startTab
    LaunchedEffect(wanted) { wanted?.let { t -> runCatching { tabs.navigate(t) { launchSingleTop = true } }; MainActivity.startTab.value = null } }
    val entry by tabs.currentBackStackEntryAsState()
    val current = entry?.destination?.route ?: "libreria"
    val games by vm.games.collectAsState()
    val uscite by vm.uscite.collectAsState()
    val esiti by vm.esiti.collectAsState()
    val updating by vm.updating.collectAsState()
    val enriching by vm.enriching.collectAsState()
    val msg by vm.msg.collectAsState()
    val obiettivo by vm.obiettivo.collectAsState()
    val backupInfo by vm.backupInfo.collectAsState()
    val steamBusy by vm.steamBusy.collectAsState()
    val usato by vm.usato.collectAsState()
    val update by vm.update.collectAsState()
    val steamError by vm.steamError.collectAsState()
    val steamPreview by vm.steamPreview.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(msg) {
        val m = msg ?: return@LaunchedEffect
        val r = snack.showSnackbar(m.text, actionLabel = if (m.undo != null) "Annulla" else null, withDismissAction = m.undo != null)
        if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
        if (vm.msg.value === m) vm.msg.value = null
    }
    val open: (String) -> Unit = { id -> root.navigate("scheda/$id") }
    val openFrom: (String) -> (String) -> Unit = { da -> { id -> root.navigate("scheda/$id?da=$da") } }
    var selected by remember { mutableStateOf<Set<String>?>(null) }
    var visible by remember { mutableStateOf<List<String>>(emptyList()) }
    var picking by remember { mutableStateOf(false) }
    BackHandler(enabled = selected != null) { selected = null }
    LaunchedEffect(current) { if (current != "libreria") selected = null }

    Scaffold(
        topBar = {
          Column {
            CenterAlignedTopAppBar(
                title = { Text(if (current == "libreria") "Il mio Backlog" else TABS.firstOrNull { it.route == current }?.label ?: "Impostazioni", fontWeight = FontWeight.Bold) },
                actions = {
                    if (current == "libreria" && selected == null) IconButton({ picking = true }) { Icon(Icons.Filled.Refresh, "Cosa gioco adesso?") }
                    if (current != "impostazioni" && selected == null) IconButton({
                        tabs.navigate("impostazioni") { launchSingleTop = true }
                    }) { Icon(Icons.Filled.Settings, "Impostazioni") }
                },
            )
            SessionBar(onOpen = { tabs.navigate("ingioco") { launchSingleTop = true } })
            UpdateBanner(update, { vm.downloadUpdate() }, { vm.installUpdate() })
          }
        },
        bottomBar = {
            val sel = selected
            if (sel != null) SelectionBar(
                count = sel.size, onAll = { selected = visible.toSet() }, onClose = { selected = null },
                onAction = { a ->
                    if (a is BulkAction.Delete) vm.deleteMany(sel) else vm.updateMany(sel, a.label()) { g -> a.apply(g) }
                    selected = null
                },
            ) else NavigationBar {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = current == t.route,
                        onClick = {
                            tabs.navigate(t.route) {
                                popUpTo("libreria") { saveState = true }
                                launchSingleTop = true; restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label, maxLines = 1, fontSize = androidx.compose.ui.unit.TextUnit(10.5f, androidx.compose.ui.unit.TextUnitType.Sp)) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (current == "libreria" && selected == null) FloatingActionButton({ root.navigate("gioco/nuovo") }) { Icon(Icons.Filled.Add, "Aggiungi gioco") }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        if (picking) PickDialog(
            games.orEmpty(), onDismiss = { picking = false },
            onStart = { g -> vm.setStato(g.id, "in-corso"); vm.message = "Buon divertimento con ${g.titolo}!"; picking = false },
            onOpen = { g -> picking = false; open(g.id) },
        )
        NavHost(tabs, startDestination = "libreria", enterTransition = { Nav.tabIn }, exitTransition = { Nav.tabOut }, popEnterTransition = { Nav.tabIn }, popExitTransition = { Nav.tabOut }) {
            composable("ingioco") {
                PlayingScreen(
                    games, onGuide = { id -> root.navigate("guida/$id") }, onOpenGame = openFrom("gio"), onPlan = { root.navigate("programma") }, contentPadding = pad,
                )
            }
            composable("libreria") { LibraryScreen(games, enriching, openFrom("lib"), { id -> root.navigate("guida/$id?tab=${GuideTabs.READ}") }, selected, { selected = it?.takeIf { s -> s.isNotEmpty() } }, { visible = it }, pad) }
            composable("uscite") { ReleasesScreen(uscite, games, updating, vm::updateNow, { u, w -> vm.addFromRelease(u, w) }, pad) }
            composable("wishlist") { WishlistScreen(games, uscite, usato, openFrom("wl"), { vm.bought(it) }, { root.navigate("occasioni") }, { root.navigate("programma") }, pad) }
            composable("statistiche") { StatsScreen(games, obiettivo, vm::setObiettivo, pad) }
            composable("impostazioni") {
                SettingsScreen(
                    games?.size ?: 0, esiti, updating, { u, r -> vm.importBackup(u, r) }, { vm.exportBackupTo(it) }, vm::updateNow,
                    backupInfo, { vm.chooseBackupFolder(it) }, { vm.backupNow() },
                    SteamUi(
                        vm.steamKey, vm.steamProfile, steamBusy, steamError, steamPreview,
                        { k, p -> vm.steamCheck(k, p) }, { o -> vm.steamImport(o) }, { vm.steamPreview.value = null },
                    ),
                    UpdateUiState(update, { vm.checkUpdate() }, { vm.downloadUpdate() }, { vm.installUpdate() }),
                    pad,
                )
            }
        }
    }
}
