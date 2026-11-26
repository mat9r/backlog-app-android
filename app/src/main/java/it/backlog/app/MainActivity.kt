package it.backlog.app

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
import it.backlog.app.ui.LibraryScreen
import it.backlog.app.ui.ReleasesScreen
import it.backlog.app.ui.SettingsScreen
import it.backlog.app.ui.WishlistScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BacklogTheme { App() } }
    }
}

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val TABS = listOf(
    Tab("libreria", "Libreria", Icons.Filled.Home),
    Tab("uscite", "Uscite", Icons.Filled.DateRange),
    Tab("wishlist", "Wishlist", Icons.Filled.ShoppingCart),
    Tab("impostazioni", "Impostazioni", Icons.Filled.Settings),
)

@Composable
private fun App(vm: MainViewModel = viewModel()) {
    val nav = rememberNavController()
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS) }
    NavHost(nav, startDestination = "main") {
        composable("main") { Main(vm, nav) }
        composable("gioco/nuovo") { EditScreen(vm, null) { nav.popBackStack() } }
        composable("gioco/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { e ->
            EditScreen(vm, e.arguments?.getString("id")) { nav.popBackStack() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Main(vm: MainViewModel, root: NavHostController) {
    val tabs = rememberNavController()
    val entry by tabs.currentBackStackEntryAsState()
    val current = entry?.destination?.route ?: "libreria"
    val games by vm.games.collectAsState()
    val uscite by vm.uscite.collectAsState()
    val esiti by vm.esiti.collectAsState()
    val updating by vm.updating.collectAsState()
    val enriching by vm.enriching.collectAsState()
    val msg by vm.message.collectAsState()
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(msg) { msg?.let { snack.showSnackbar(it); vm.message.value = null } }
    val open: (String) -> Unit = { id -> root.navigate("gioco/$id") }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(title = {
                Text(if (current == "libreria") "Il mio Backlog" else TABS.first { it.route == current }.label, fontWeight = FontWeight.Bold)
            })
        },
        bottomBar = {
            NavigationBar {
                TABS.forEach { t ->
                    NavigationBarItem(
                        selected = current == t.route,
                        onClick = {
                            tabs.navigate(t.route) {
                                popUpTo("libreria") { saveState = true }
                                launchSingleTop = true; restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                    )
                }
            }
        },
        floatingActionButton = {
            if (current == "libreria") FloatingActionButton({ root.navigate("gioco/nuovo") }) { Icon(Icons.Filled.Add, "Aggiungi gioco") }
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        NavHost(tabs, startDestination = "libreria") {
            composable("libreria") { LibraryScreen(games, enriching, open, { id, s -> vm.setStato(id, s) }, pad) }
            composable("uscite") { ReleasesScreen(uscite, games, updating, vm::updateNow, { u, w -> vm.addFromRelease(u, w) }, pad) }
            composable("wishlist") { WishlistScreen(games, uscite, open, { vm.bought(it) }, pad) }
            composable("impostazioni") {
                SettingsScreen(games?.size ?: 0, esiti, updating, { u, r -> vm.importBackup(u, r) }, { vm.exportBackupTo(it) }, vm::updateNow, pad)
            }
        }
    }
}
