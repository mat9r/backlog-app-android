package it.backlog.app

import android.graphics.*
import android.net.Uri
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import it.backlog.app.data.Lettore
import it.backlog.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

class LettoreTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BacklogApp
    private fun file(b: Bitmap, n: String): Uri { val f = File(app.cacheDir, n); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 70, it) }; return Uri.fromFile(f) }

    @Test fun prova(): Unit = runBlocking {
        val t = listOf("SPLATOON 3", "METROID DREAD", "The Legend of Zelda: Breath of the Wild", "Hollow Knight", "Pikmin 4", "Mario Kart 8 Deluxe", "Xenoblade Chronicles 3", "Kirby e la terra perduta")
        val fonts = listOf(Typeface.DEFAULT_BOLD, Typeface.SERIF, Typeface.create("sans-serif-condensed", Typeface.BOLD))
        val colors = listOf(0xFFCC2222.toInt(), 0xFF224488.toInt(), 0xFF333333.toInt(), 0xFFEEEEEE.toInt())
        for (side in listOf(false, true)) {
            val b = Bitmap.createBitmap(2400, 1800, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFF8A6A4A.toInt()); c.rotate(2f)
            t.forEachIndexed { i, s ->
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 62f; typeface = fonts[i % 3]; color = if (i % 4 == 3) Color.BLACK else Color.WHITE }
                val bg = Paint().apply { color = colors[i % 4] }
                if (side) { c.save(); c.translate(260f + i * 250f, 100f); c.drawRect(0f, 0f, 200f, 1600f, bg); c.rotate(90f); c.drawText("NINTENDO SWITCH   $s", 40f, -75f, p); c.restore() }
                else { c.drawRect(100f, 40f + i * 215f, 2200f, 230f + i * 215f, bg); c.drawText(s, 160f, 160f + i * 215f, p) }
            }
            val t0 = System.currentTimeMillis()
            val l = Lettore.leggi(app, file(b, "scaffale.jpg"), girata = true); val t1 = System.currentTimeMillis()
            val vm = MainViewModel(app); val cat = app.repo.catalog(); val t2 = System.currentTimeMillis()
            val r = l.flatMap { x -> Foto.giochi(x) { q -> vm.perFoto(cat, q, "Switch") } }.sortedByDescending { it.sicuro }.distinctBy { titleKey(it.hit.titolo) }
            Log.i("PROVA", "PROVA verticale=$side lettura ${t1 - t0} ms, titoli ${System.currentTimeMillis() - t2} ms: " + r.map { (if (it.sicuro) "" else "?") + it.hit.titolo })
            Log.i("PROVA", "PROVA righe " + l.map { x -> x.map { it.testo }.take(9) })
        }
        val b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFF1B1A16.toInt())
        c.drawText("Margit, Presagio Caduto", 420f, 860f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 46f; typeface = Typeface.SERIF; color = 0xFFD8D0B8.toInt() })
        c.drawText("Sepolcride", 800f, 420f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 90f; typeface = Typeface.SERIF; color = 0xFFD8C890.toInt() })
        val g = Game("er", "Elden Ring", Stato.IN_CORSO.key, "PC"); app.repo.save(g); runCatching { app.guide.ensureSources(g) }
        val l = Lettore.leggi(app, file(b, "schermo.jpg")).flatten()
        Log.i("PROVA", "PROVA schermo ${l.map { it.testo }} -> ${runCatching { app.guide.riconosci(g, l) }}")
    }
}
