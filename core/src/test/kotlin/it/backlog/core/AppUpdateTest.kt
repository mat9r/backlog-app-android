package it.backlog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppUpdateTest {
    @Test fun parse() {
        val r = AppUpdate.parse("""{"tag_name":"v0.1.12","body":"note","assets":[{"name":"IlMioBacklog-0.1.12.apk","size":20000000,
          "browser_download_url":"https://github.com/mat9r/backlog-app-android/releases/download/v0.1.12/IlMioBacklog-0.1.12.apk"}]}""")!!
        assertEquals(12, r.versionCode); assertEquals("0.1.12", r.name); assertEquals(20000000, r.size)
        // dalla 0.2 il numero di compilazione sta dopo il trattino: resta più alto di quello della 0.1.37
        val n = AppUpdate.parse("""{"tag_name":"v0.2-38","assets":[{"name":"IlMioBacklog-0.2.apk","browser_download_url":"https://github.com/mat9r/backlog-app-android/releases/download/v0.2-38/IlMioBacklog-0.2.apk"}]}""")!!
        assertEquals(38, n.versionCode); assertEquals("0.2", n.name)
        val p = AppUpdate.parse("""{"tag_name":"v0.2.1-39","assets":[{"name":"IlMioBacklog-0.2.1.apk","browser_download_url":"https://github.com/mat9r/backlog-app-android/releases/download/v0.2.1-39/IlMioBacklog-0.2.1.apk"}]}""")!!
        assertEquals(39, p.versionCode); assertEquals("0.2.1", p.name)
        // un indirizzo che non è del nostro repository non viene accettato
        assertNull(AppUpdate.parse("""{"tag_name":"v0.1.13","assets":[{"name":"x.apk","browser_download_url":"https://example.com/x.apk"}]}"""))
        assertNull(AppUpdate.parse("""{"message":"Not Found"}"""))
    }
}
