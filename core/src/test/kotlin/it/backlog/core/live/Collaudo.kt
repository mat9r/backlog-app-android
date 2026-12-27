package it.backlog.core.live

import it.backlog.core.Game
import it.backlog.core.GuideTopics
import it.backlog.core.MapFinder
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
        val codes = ConcurrentHashMap<String, Int>()
        // conta le risposte rifiutate per sito: spiega i risultati mancanti
        val net = Net(Net.defaultClient().newBuilder().addInterceptor { c ->
            val q = c.request()
            try { c.proceed(q).also { r -> if (r.code >= 400) codes.merge("${q.url.host} ${r.code}", 1, Int::plus) } }
            catch (e: java.io.IOException) { codes.merge("${q.url.host} ${e.javaClass.simpleName}", 1, Int::plus); throw e }
        }.build())
        val shard = System.getenv("PARTE")?.toIntOrNull() ?: 0
        val shards = System.getenv("PARTI")?.toIntOrNull() ?: 1
        val games = javaClass.getResource("/giochi.txt")!!.readText().lines().map { it.trim() }.filter { it.isNotEmpty() }
            .filterIndexed { i, _ -> i % shards == shard }
        val ex = Executors.newFixedThreadPool(4)
        val res = games.map { t -> ex.submit(Callable { runCatching { report(net, t) }.getOrElse { "## $t\n!! ERRORE $it" } }) }.map { it.get() }
        ex.shutdown()
        val bad = listOf("!! SENZA GIOCO", "!! SENZA WIKI", "!! SENZA ARGOMENTI", "!! SOLO SERIE", "!! SENZA WIKIPEDIA", "!! MAPPA", "!! ERRORE", "!! RETE")
        val sum = "Giochi: ${games.size}\n" + bad.joinToString("\n") { b -> "$b: ${res.count { r -> r.contains(b) }}" }
        File("build/collaudo.txt").apply { parentFile.mkdirs() }.writeText(sum + "\n\n" + res.joinToString("\n") + "\nRIFIUTI " + codes.entries.filter { it.value > 1 }.sortedByDescending { it.value }.take(12))
        println(sum)
    }

    private fun report(net: Net, title: String): String = buildString {
        appendLine("## $title")
        val t0 = System.currentTimeMillis()
        val wikis = ConcurrentHashMap<String, MediaWiki>()
        val get = { a: String -> wikis.getOrPut(a) { MediaWiki(net, a) } }
        val s = SourceFinder(net, get).find(Game(id = "x", titolo = title))
        if (!s.reached) appendLine("!! RETE")
        if (s.links == null) appendLine("!! SENZA GIOCO")
        if (s.wikipediaIt == null && s.wikipediaEn == null) appendLine("!! SENZA WIKIPEDIA")
        appendLine("  gioco=${s.links?.wikidata} en=${s.links?.labelEn} | wp=${s.wikipediaIt} / ${s.wikipediaEn} | titoli=${s.titles}")
        s.wikis.forEach { appendLine("  wiki ${it.score} ${if (it.own) "SUA" else "serie"} ${it.api} «${it.name}» art=${it.articles} propri=${it.specific} pagina=${it.page}") }
        val w0 = s.wikis.firstOrNull() ?: run { appendLine("!! SENZA WIKI"); return@buildString }
        val t1 = System.currentTimeMillis()
        val f = runCatching { GuideTopics.find(GuideTopics.allFor(get(w0.api), s.titles, w0.own, w0.page), s.titles, w0.name, w0.own, w0.api) }
        f.exceptionOrNull()?.let { appendLine("!! ERRORE categorie $it") }
        val l = f.getOrDefault(emptyList())
        if (l.size < 3) appendLine("!! SENZA ARGOMENTI (${l.size})")
        else if (!w0.own && l.none { !it.ofSeries }) appendLine("!! SOLO SERIE")
        appendLine("  temi: " + l.joinToString("; ") { "${it.topic.key}=${it.category}(${it.size})${if (it.ofSeries) "*" else ""}" })
        val t2 = System.currentTimeMillis()
        for (wk in s.wikis.take(3)) {
            val maps = runCatching { MapFinder.find(get(wk.api), s.titles, wk.own) }.getOrElse { appendLine("!! ERRORE mappe ${wk.name}: $it"); emptyList() }
            if (maps.isEmpty()) continue
            val mine = maps.filter { it.ofGame }
            appendLine("  mappe ${wk.name}: del gioco ${mine.size} ${mine.take(6).map { it.title + "=" + it.markers }} | altre ${maps.size - mine.size} ${maps.filter { !it.ofGame }.take(4).map { it.title }}")
            for (i in mine.take(3)) {
                val r = runCatching { get(wk.api).map(i.title) }
                val m = r.getOrNull() ?: run { appendLine("!! MAPPA ${i.title}: ${r.exceptionOrNull()?.message}"); null } ?: continue
                val v = if (m.backgrounds.size > 1) m.withBackground(0, m.markers) else m
                val out = v.markers.size - v.shown.size
                val edge = v.shown.count { k -> v.fx(k) < 0.004 || v.fx(k) > 0.996 || v.fy(k) < 0.004 || v.fy(k) > 0.996 }
                if (v.markers.isNotEmpty() && (out * 5 > v.markers.size || edge * 5 > v.markers.size)) appendLine("!! MAPPA fuori posto ${i.title} tot=${v.markers.size} fuori=$out bordo=$edge")
            }
        }
        appendLine("  tempi: fonti ${t1 - t0} temi ${t2 - t1} mappe ${System.currentTimeMillis() - t2}")
    }
}
