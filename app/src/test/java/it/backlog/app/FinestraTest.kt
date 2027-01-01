package it.backlog.app

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.IdlingPolicies
import it.backlog.app.ui.*
import it.backlog.core.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = BacklogApp::class, qualifiers = "w393dp-h851dp-night-xhdpi")
class FinestraTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @Test fun prova() {
        IdlingPolicies.setMasterPolicyTimeout(6, TimeUnit.SECONDS)
        val app = ApplicationProvider.getApplicationContext<BacklogApp>()
        val v = mutableStateOf(""); var n = 0
        val pm = PersonalMap("m", "Mia", "file:///x.jpg", fonte = "", segnaposti = listOf(InteractiveMap.Marker("1", "boss", .5, .5, "Boss")))
        rule.setContent { BacklogTheme { key(v.value) { SideEffect { n++ }; when (v.value) {
            "intera" -> ShareMapDialog("er", pm) {}
            "intera-wiki" -> ShareMapDialog("er", pm.copy(fonte = "https://x.fandom.com/wiki/Y")) {}
            "un campo" -> AlertDialog({}, {}, text = { OutlinedTextField("", {}, singleLine = true) })
            "un campo piu righe" -> AlertDialog({}, {}, text = { OutlinedTextField("", {}) })
            "campo con etichetta" -> AlertDialog({}, {}, text = { OutlinedTextField("", {}, label = { Text("Firma") }, singleLine = true) })
            "due campi scorrevoli" -> AlertDialog({}, {}, text = { Column(Modifier.verticalScroll(rememberScrollState())) { OutlinedTextField("", {}, label = { Text("Firma") }); OutlinedTextField("", {}, label = { Text("Note") }) } })
            "solo testo" -> AlertDialog({}, {}, text = { Text("ciao") })
            "fuori finestra" -> Column { OutlinedTextField("", {}, label = { Text("Firma") }); OutlinedTextField("", {}, label = { Text("Note") }) }
        } } } }
        for (x in listOf("solo testo", "fuori finestra", "un campo", "un campo piu righe", "campo con etichetta", "due campi scorrevoli", "intera", "intera-wiki", "solo testo")) {
            n = 0; rule.runOnUiThread { v.value = x }
            val t = System.currentTimeMillis(); val r = runCatching { rule.waitForIdle() }
            java.io.File("build/schermate").mkdirs(); java.io.File("build/schermate/passi.txt").appendText("PASSO finestra '$x' ${System.currentTimeMillis() - t} ms composizioni $n ${if (r.isFailure) "NON SI FERMA" else "ok"}\n")
        }
    }
}
