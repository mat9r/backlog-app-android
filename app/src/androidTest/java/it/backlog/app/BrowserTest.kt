package it.backlog.app

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.platform.app.InstrumentationRegistry
import it.backlog.app.ui.*
import org.junit.*
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BrowserTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val html = """<!doctype html><html><head><title>Prova</title><meta name=viewport content="width=device-width,initial-scale=1"><style>
html,body{margin:0;height:100%;overflow:hidden}#h{position:fixed;top:0;left:0;right:0;height:58px;background:#dcb;z-index:9;display:flex}
#h button{flex:1}#m{position:absolute;left:0;right:0;top:0;background:#474}.p{display:none;position:fixed;left:0;right:0;background:#fff;overflow:auto;z-index:8}.on{display:block}
#a{top:58px;bottom:0}#b{top:58px;max-height:calc(100vh - 58px)}#c{top:58px;height:calc(100% - 58px)}#d{position:absolute;top:58px;height:80vh}</style></head><body>
<div id=h><button>a</button><button>b</button><button>c</button><button>d</button></div><div id=m></div>
<div class=p id=a><p>uno<p>due</div><div class=p id=b><p>uno<p>due</div><div class=p id=c><p>uno<p>due</div><div class=p id=d><p>uno<p>due</div>
<script>document.getElementById('m').style.height=screen.height+'px';window.n=0;
document.querySelectorAll('#h button').forEach(b=>b.onclick=()=>{n++;document.querySelectorAll('.p').forEach(p=>p.classList.toggle('on',p.id==b.textContent))})</script></body></html>"""

    private fun find(v: View): WebView? = if (v is WebView) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) } else null
    private fun js(w: WebView, s: String): String { val l = CountDownLatch(1); var r = "?"; rule.runOnUiThread { w.evaluateJavascript(s) { r = it; l.countDown() } }; l.await(5, TimeUnit.SECONDS); return r }

    @Test fun pulsanti() {
        val srv = ServerSocket(0)
        Thread { while (true) runCatching { srv.accept().use { s -> s.getInputStream().read(ByteArray(8192)); val b = html.toByteArray(); s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n").toByteArray() + b); s.getOutputStream().flush() } } }.apply { isDaemon = true }.start()
        val url = "http://127.0.0.1:${srv.localPort}/"
        val mode = mutableStateOf("prima")
        rule.setContent { key(mode.value) {
            if (mode.value == "prima") AndroidView({ c -> WebView(c).apply { settings.javaScriptEnabled = true; settings.loadWithOverviewMode = true; settings.useWideViewPort = true; webViewClient = android.webkit.WebViewClient(); loadUrl(url) } }, Modifier.fillMaxSize())
            else BacklogTheme { WebScreen(url) {} }
        } }
        val ins = InstrumentationRegistry.getInstrumentation()
        for (m in listOf("prima", "dopo")) {
            rule.runOnUiThread { mode.value = m }; rule.waitForIdle(); Thread.sleep(5000)
            val w = find(rule.activity.window.decorView)!!
            println("PROVA $m webview ${WebView.getCurrentWebViewPackage()?.versionName} vista ${w.width}x${w.height} pagina " + js(w, "innerWidth+'x'+innerHeight+' html '+document.documentElement.clientHeight"))
            for (i in 0..3) {
                val at = IntArray(2); rule.runOnUiThread { w.getLocationOnScreen(at) }
                val x = at[0] + w.width * (i + 0.5f) / 4; val y = at[1] + 29 * w.resources.displayMetrics.density; val t = SystemClock.uptimeMillis()
                ins.sendPointerSync(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)); ins.sendPointerSync(MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0)); Thread.sleep(700)
                println("PROVA $m pulsante ${"abcd"[i]}: " + js(w, "'tocchi '+n+' pannello alto '+(document.querySelector('.on')||{}).offsetHeight"))
            }
        }
    }
}
