package it.backlog.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import it.backlog.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

abstract class Base(private val tag: String) {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private var n = 0
    private fun idle(sec: Double) = repeat((sec * 5).toInt().coerceAtLeast(1)) { runCatching { rule.waitForIdle() }; Thread.sleep(200); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
    private fun shot(name: String) { n++; runCatching { val r = rule.onAllNodes(isRoot()); r[r.fetchSemanticsNodes().size - 1].captureRoboImage("build/schermate/$tag-${"%02d".format(n)}-$name.png") }.onFailure { println("PASSO foto $name $it") } }
    private fun tap(t: String, sec: Double = 1.5, desc: Boolean = false, last: Boolean = true, scroll: Boolean = true) {
        val r = runCatching {
            val l = if (desc) rule.onAllNodesWithContentDescription(t, substring = true) else rule.onAllNodesWithText(t, substring = true)
            val c = l.fetchSemanticsNodes().size
            if (c == 0 && scroll) { val s = rule.onAllNodes(hasScrollToNodeAction()); for (i in 0 until s.fetchSemanticsNodes().size) if (runCatching { s[i].performScrollToNode(hasText(t, substring = true)) }.isSuccess) break }
            val k = l.fetchSemanticsNodes().size; if (k == 0) error("non trovato")
            val x = l[if (last) k - 1 else 0]; runCatching { x.performScrollTo() }; x.performClick(); idle(sec)
        }
        println("PASSO $tag tocco $t " + (r.exceptionOrNull()?.toString()?.take(160) ?: "ok"))
    }
    private fun back(sec: Double = 1.0) { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; idle(sec) }

    @Test fun schermate() {
        val app = ApplicationProvider.getApplicationContext<BacklogApp>()
        val er = Game("er", "Elden Ring", Stato.IN_CORSO.key, "PC", ore = 34.0, stima = 60.0, inizio = "2026-12-01", genere = "RPG", sviluppatore = "FromSoftware", anno = 2022, priorita = 3, voto = 5, note = "Tornare a Caelid con la spada +9.", hltb = Hltb(1, "Elden Ring", 60.0, 101.0, 135.0, 92))
        val games = listOf(er,
            Game("hk", "Hollow Knight", Stato.DA_GIOCARE.key, "Switch", formato = "Fisico", stima = 27.0, priorita = 2, aggiunto = 5),
            Game("zt", "The Legend of Zelda: Tears of the Kingdom", Stato.IN_CORSO.key, "Switch", formato = "Fisico", ore = 20.0, stima = 59.0, inizio = "2026-11-01", aggiunto = 4),
            Game("pk", "Pikmin 4", Stato.GIOCATO.key, "Switch", formato = "Fisico", ore = 22.0, fine = "2026-10-10", voto = 4, aggiunto = 3),
            Game("gf", "Gris", Stato.DA_GIOCARE.key, "PC", stima = 4.0, aggiunto = 2),
            Game("ha", "Hades II", Stato.DA_GIOCARE.key, "Switch 2", wl = true, wlPrezzo = 20.0, stima = 30.0), Game("st", "Starfield", Stato.DA_GIOCARE.key, "PC", wl = true, stima = 23.0),
            Game("xx", "Monster Hunter Stories 3: Twisted Reflection", Stato.DA_GIOCARE.key, "Switch 2", wl = true, wlPrezzo = 30.0, stima = 40.0), Game("nn", "Gioco Atteso", Stato.DA_GIOCARE.key, "Switch 2", wl = true, stima = 20.0, priorita = 3))
        runBlocking {
            games.forEach { app.repo.save(it) }
            val u = app.repo.loadUscite(); val d = LocalDate.now().plusDays(24).toString()
            app.repo.saveUscite(u.copy(uscite = u.uscite + Uscita("Gioco Atteso", d, d, "g", "", listOf("Switch 2"), listOf("x"))))
            println("PASSO fonti " + runCatching { app.guide.ensureSources(er) }.map { it.wikiApi to it.wikiTrovate })
            app.guide.update("er") { x -> x.copy(checklist = listOf(CheckItem("1", "Sconfiggere Radahn"), CheckItem("3", "Godrick", true)), mappeVersione = MapSites.VERSION, sessioni = listOf(Sessione(System.currentTimeMillis() - 90_000_000, System.currentTimeMillis() - 86_400_000, 60))) }
            app.mercato.update { m -> m.copy(valori = mapOf("hk" to Valore("2027-01-01", 22.5, 9, 12.0, 15.0, listOf(PrezzoGiorno("2026-12-01", 28.0), PrezzoGiorno("2027-01-01", 22.5))), "zt" to Valore("2027-01-01", 38.0, 14, null, null, listOf(PrezzoGiorno("2027-01-01", 38.0))))) }
            runCatching { app.guide.mapList(app.guide.data("er").value.wikiApi!!, er).first().let { i -> val m = app.guide.map(app.guide.data("er").value.wikiApi!!, i.title); println("PASSO copia " + app.guide.copyWikiMap("er", app.guide.data("er").value.wikiApi!!, m, "La mia mappa", emptySet(), null)) } }.onFailure { println("PASSO mappa $it") }
        }
        idle(3.0); shot("libreria")
        // a metà del passaggio: la copertina è in volo
        rule.mainClock.autoAdvance = false
        rule.onAllNodesWithText("Elden Ring")[0].performClick()
        rule.mainClock.advanceTimeBy(130); shot("volo-130"); rule.mainClock.advanceTimeBy(130); shot("volo-260")
        rule.mainClock.autoAdvance = true; idle(2.0); shot("scheda")
        tap("Modifica"); shot("modifica"); back(); back(1.5); shot("ritorno")
        tap("In gioco"); idle(1.0); shot("ingioco")
        tap("Il tuo programma", 2.0); shot("programma"); back()
        tap("Wishlist", 14.0); shot("wishlist")
        tap("Occasioni", 22.0); shot("occasioni"); back()
        tap("Hades II", 3.0); shot("scheda-prezzo"); back()
        tap("In gioco"); tap("Hollow", 0.2); tap("Libreria"); tap("Hollow Knight", 3.0); shot("scheda-fisico"); back()
        tap("In gioco"); tap("Continua", 4.0, last = false); shot("adesso")
        tap("Percorso guidato", 14.0); shot("percorsi")
        tap("Elden Ring Guide", 8.0, last = false); shot("percorso")
        tap("Boss", 1.5); shot("percorso-boss"); tap("Fatta, avanti", 6.0); shot("percorso-avanti")
        tap("Mappe", 6.0); tap("Comunità", 4.0); shot("comunita"); tap("Le mie", 1.0); tap("La mia mappa", 5.0, last = false); tap("Condividi", 1.5, desc = true); shot("condividi")
        tap("Chiudi", 1.0); back(); tap("Inquadra", 1.5, desc = true); shot("inquadra"); back(); back()
        tap("Libreria"); tap("Aggiungi gioco", 1.5, desc = true); shot("nuovo"); tap("Aggiungi tanti", 1.5); shot("da-foto"); back(); back()
        tap("Statistiche", 2.0); shot("statistiche"); tap("Impostazioni", 1.5, desc = true); shot("impostazioni")
    }
}
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = BacklogApp::class, qualifiers = "w393dp-h851dp-night-xhdpi") class TelefonoTest : Base("tel")
@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = BacklogApp::class, qualifiers = "w393dp-h1900dp-notnight-mdpi") class LungaTest : Base("lunga")
