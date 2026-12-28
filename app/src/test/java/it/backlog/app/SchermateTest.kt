package it.backlog.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import it.backlog.app.ui.*
import it.backlog.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

abstract class Base(private val tag: String) {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val view = mutableStateOf("")

    @Test fun schermate() {
        val app = ApplicationProvider.getApplicationContext<BacklogApp>()
        val g = Game("er", "Elden Ring", Stato.IN_CORSO.key, "PS5", ore = 34.0, stima = 60.0, inizio = "2026-12-01", copertinaUrl = "https://upload.wikimedia.org/wikipedia/en/b/b9/Elden_Ring_Box_art.jpg")
        val games = listOf(g, Game("sk", "Hollow Knight: Silksong", Stato.IN_CORSO.key, "Switch 2", ore = 12.0, inizio = "2026-11-01"), Game("mk", "Mario Kart World", Stato.IN_CORSO.key, "Switch 2", inizio = "2026-10-01"))
        runBlocking {
            games.forEach { app.repo.save(it) }
            println("fonti " + runCatching { app.guide.ensureSources(g) }.map { it.wikiApi to it.wikiTrovate })
            val d = app.guide.data("er").value
            val api = d.wikiApi
            if (api != null) runCatching {
                val i = app.guide.mapList(api, g).also { println("mappe $it") }.first()
                val m = app.guide.map(api, i.title)
                println("copia " + app.guide.copyWikiMap("er", api, m, "La mia mappa", emptySet(), null))
                app.guide.update("er") { x -> x.withRecentMap(MappaRecente(MappaRecente.WIKI, i.title, MappaRecente.shortName(i.title), api, m.imageUrl, m.markers.size)).copy(trovati = x.trovati + (i.title to m.markers.take(2).map { it.id })) }
            }.onFailure { println("mappe: $it") }
            val now = System.currentTimeMillis()
            app.guide.update("er") { x -> x.copy(
                checklist = listOf(CheckItem("1", "Sconfiggere Radahn"), CheckItem("2", "Trovare la mappa di Caelid"), CheckItem("3", "Godrick", true), CheckItem("4", "Rennala", pagina = "Rennala", gruppo = "Bosses"), CheckItem("5", "Morgott", pagina = "Morgott", gruppo = "Bosses")),
                recenti = listOf("Starscourge Radahn", "Torrent"), salvate = listOf("Torrent"), mappeVersione = MapSites.VERSION,
                mappeWeb = listOf(SavedLink("Map Genie", "https://mapgenie.io/elden-ring"), SavedLink("Fextralife", "https://eldenring.wiki.fextralife.com/Interactive+Map")),
                sessioni = listOf(Sessione(now - 90_000_000, now - 86_400_000, 60)), diario = listOf(VoceDiario("a", now - 80_000_000, "Tornare alla cripta con più livelli"))) }
        }
        rule.setContent { BacklogTheme { Surface { key(view.value) { when (val v = view.value) {
            "" -> {}
            "gioco" -> PlayingScreen(games, {}, {}, PaddingValues())
            else -> GuideScreen("er", {}, { _, _ -> }, { _, _ -> }, {}, startTab = v.take(1).toInt())
        } } } } }
        for ((v, wait) in listOf("gioco" to 4, "0" to 5, "1" to 25, "2" to 25, "3" to 3, "4" to 6)) {
            view.value = v
            repeat(wait * 4) { rule.waitForIdle(); Thread.sleep(250); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
            runCatching { rule.onRoot().captureRoboImage("build/schermate/$tag-$v.png") }.onFailure { println("$v $it") }
        }
        if (tag != "tel") return
        fun wait(n: Int) = repeat(n * 4) { rule.waitForIdle(); Thread.sleep(250); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        view.value = "0b"; wait(2)
        for ((i, t) in listOf("Guida", "★ Salvate", "Recenti", "Trama e info", "Argomenti", "Altri 8 argomenti", "Mappe", "Offline", "Le mie", "Siti", "Progressi", "Mostra tutta la checklist", "Fonti", "Cambia", "Annulla", "Progressi", "Progressi", "Apri il diario", "Adesso").withIndex()) {
            val r = runCatching { val n = rule.onAllNodesWithText(t); n[n.fetchSemanticsNodes().size - 1].performClick(); wait(if (t == "Trama e info" || t == "Guida") 8 else 1) }
            println("gioco tocco $i $t " + (r.exceptionOrNull()?.toString()?.take(200) ?: "ok"))
            if (i in listOf(3, 5, 7, 11, 17)) runCatching { rule.onRoot().captureRoboImage("build/schermate/tocco-$i.png") }
        }
    }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = BacklogApp::class, qualifiers = "w393dp-h851dp-night-xhdpi") class TelefonoTest : Base("tel")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = BacklogApp::class, qualifiers = "w393dp-h2400dp-notnight-mdpi") class LungaTest : Base("lunga")
