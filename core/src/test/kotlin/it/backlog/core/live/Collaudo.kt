package it.backlog.core.live

import it.backlog.core.Game
import it.backlog.core.GuideTopics
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.SourceFinder
import it.backlog.core.allFor
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.test.Test

/**
 * Collaudo su larga scala: per ogni gioco di giochi.txt fa la stessa ricerca dell'app sulle wiki vere e scrive un
 * rapporto (core/build/collaudo.txt). Gira solo con COLLAUDO=1, su GitHub, dove la rete è aperta.
 */
class Collaudo {
    @Test fun tutti() {
        if (System.getenv("COLLAUDO") != "1") return
        val net = Net()
        val shard = System.getenv("PARTE")?.toIntOrNull() ?: 0
        val shards = System.getenv("PARTI")?.toIntOrNull() ?: 1
        val games = javaClass.getResource("/giochi.txt")!!.readText().lines().map { it.trim() }.filter { it.isNotEmpty() }
            .filterIndexed { i, _ -> i % shards == shard }
        val ex = Executors.newFixedThreadPool(5)
        val res = games.map { t -> ex.submit(Callable { runCatching { report(net, t) }.getOrElse { "## $t\n!! ERRORE $it" } }) }.map { it.get() }
        ex.shutdown()
        val bad = listOf("!! SENZA GIOCO", "!! SENZA WIKI", "!! SENZA ARGOMENTI", "!! SENZA WIKIPEDIA", "!! MAPPA", "!! ERRORE", "!! RETE")
        val sum = "Giochi: ${games.size}\n" + bad.joinToString("\n") { b -> "$b: ${res.count { r -> r.contains(b) }}" }
        File("build/collaudo.txt").apply { parentFile.mkdirs() }.writeText(sum + "\n\n" + res.joinToString("\n"))
        println(sum)
    }

    private fun report(net: Net, title: String): String = buildString {
        appendLine("## $title")
        val wikis = ConcurrentHashMap<String, MediaWiki>()
        val get = { a: String -> wikis.getOrPut(a) { MediaWiki(net, a) } }
        val s = SourceFinder(net, get).find(Game(id = "x", titolo = title))
        if (!s.reached) appendLine("!! RETE")
        if (s.links == null) appendLine("!! SENZA GIOCO")
        if (s.wikipediaIt == null && s.wikipediaEn == null) appendLine("!! SENZA WIKIPEDIA")
        appendLine("  gioco=${s.links?.wikidata} en=${s.links?.labelEn} | wp=${s.wikipediaIt} / ${s.wikipediaEn} | titoli=${s.titles}")
        s.wikis.forEach { appendLine("  wiki ${it.score} ${if (it.own) "SUA" else "serie"} ${it.api} «${it.name}» art=${it.articles} pagina=${it.page}") }
        val w0 = s.wikis.firstOrNull() ?: run { appendLine("!! SENZA WIKI"); return@buildString }
        val f = runCatching { GuideTopics.find(GuideTopics.allFor(get(w0.api), s.titles, w0.name), s.titles, w0.name, w0.own) }
        f.exceptionOrNull()?.let { appendLine("!! ERRORE categorie $it") }
        val l = f.getOrDefault(emptyList())
        if (l.size < 3) appendLine("!! SENZA ARGOMENTI (${l.size})")
        appendLine("  temi: " + l.joinToString("; ") { "${it.topic.key}=${it.category}(${it.size})${if (it.ofSeries) "*serie" else ""}" })
        for (wk in s.wikis.take(3)) {
            val maps = runCatching { get(wk.api).maps() }.getOrElse { appendLine("  mappe ${wk.name}: $it"); emptyList() }
            if (maps.isEmpty()) continue
            appendLine("  mappe ${wk.name}: ${maps.size} ${maps.take(8)}")
            for (t in maps.take(4)) {
                val r = runCatching { get(wk.api).map(t) }
                val m = r.getOrNull() ?: run { appendLine("!! MAPPA $t: ${r.exceptionOrNull()?.message}"); null } ?: continue
                val v = if (m.backgrounds.size > 1) m.withBackground(0, m.markers) else m
                val out = v.markers.size - v.shown.size
                val edge = v.shown.count { k -> v.fx(k) < 0.004 || v.fx(k) > 0.996 || v.fy(k) < 0.004 || v.fy(k) > 0.996 }
                val flag = if (v.markers.isNotEmpty() && (out * 5 > v.markers.size || edge * 5 > v.markers.size)) "!! MAPPA fuori posto" else "  ok"
                appendLine("  $flag $t tot=${v.markers.size} fuori=$out bordo=$edge sfondi=${m.backgrounds.size}")
            }
        }
    }
}
