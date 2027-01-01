package it.backlog.app

import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import it.backlog.app.ui.*
import it.backlog.core.*
import org.junit.Rule
import org.junit.Test

class FinestraVeraTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @Test fun finestra() {
        rule.setContent { BacklogTheme { ShareMapDialog("er", PersonalMap("m", "Mia", "file:///x.jpg", fonte = "", segnaposti = listOf(InteractiveMap.Marker("1", "boss", .5, .5, "Boss")))) {} } }
        val t = System.currentTimeMillis(); val r = runCatching { rule.waitForIdle() }
        Thread.sleep(800); val i = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        java.io.File(i.targetContext.filesDir, "condividi.png").outputStream().use { o -> i.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 90, o) }
        Log.i("PROVA", "PROVA finestra vera ${System.currentTimeMillis() - t} ms ${r.exceptionOrNull()?.toString()?.take(200) ?: "ok, si ferma"}")
    }
}
