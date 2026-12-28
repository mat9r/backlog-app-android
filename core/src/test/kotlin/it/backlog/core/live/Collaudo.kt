package it.backlog.core.live

import it.backlog.core.Game
import it.backlog.core.GuideTopics
import it.backlog.core.GuideData
import it.backlog.core.GameIdentity
import it.backlog.core.sameNumbers
import it.backlog.core.withSources
import it.backlog.core.MapFinder
import it.backlog.core.MapSites
import it.backlog.core.GameFilter
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.SourceFinder
import it.backlog.core.WikiIndex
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
    /** risposte dei siti di mappe per il gioco in corso: codice, protocollo, dimensione */
    private val mapNet = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Test fun tutti() {
        if (System.getenv("COLLAUDO") != "1") return
        val codes = ConcurrentHashMap<String, Int>()
        val sites = ConcurrentHashMap<String, LongArray>()
        mapNet.clear()
        // conta le risposte rifiutate per sito: spiega i risultati mancanti
        val net = Net(Net.defaultClient().newBuilder().addInterceptor { c ->
            val q = c.request()
            val t = System.nanoTime()
            System.getenv("REGISTRO")?.let { f -> synchronized(codes) { File(f).appendText("${System.currentTimeMillis() % 1000000} > ${q.url.host} ${q.url.query.orEmpty().take(140)}\n") } }
            try { c.proceed(q).also { r -> if (MapSites.SITES.any { q.url.host in it.index }) mapNet += "${q.url.host.removePrefix("www.")}${q.url.encodedPath} ${r.code} ${r.protocol} ${r.peekBody(3_000_000).bytes().size}b ${r.header("server")} ${(System.nanoTime() - t) / 1000000}ms"; sites.merge(q.url.host, longArrayOf(1, (System.nanoTime() - t) / 1000000)) { a, b -> longArrayOf(a[0] + b[0], a[1] + b[1]) }; if (r.code >= 400) codes.merge("${q.url.host} ${r.code}", 1, Int::plus) } }
            catch (e: java.io.IOException) { codes.merge("${q.url.host} ${e.javaClass.simpleName}", 1, Int::plus); throw e }
        }.build())
        val shard = System.getenv("PARTE")?.toIntOrNull() ?: 0
        val shards = System.getenv("PARTI")?.toIntOrNull() ?: 1
        // GIOCHI="A|B" prova solo quelli (per ricontrollare in fretta una correzione)
        val games = (System.getenv("GIOCHI")?.takeIf { it.isNotBlank() }?.split("|") ?: javaClass.getResource("/" + (System.getenv("ELENCO")?.ifBlank { null } ?: "giochi") + ".txt")!!.readText().lines()).map { it.trim() }.filter { it.isNotEmpty() }
            .filterIndexed { i, _ -> i % shards == shard }
        val ex = Executors.newFixedThreadPool(1)
        val res = games.map { t -> ex.submit(Callable { runCatching { report(net, t) }.getOrElse { "## $t\n!! ERRORE $it" } }) }.map { it.get() }
        ex.shutdown()
        val bad = listOf("!! SENZA GIOCO", "!! SENZA WIKI", "!! SENZA ARGOMENTI", "!! SOLO SERIE", "!! QUASI", "!! SENZA WIKIPEDIA", "!! MAPPA", "!! INDICE vuoto", "!! FILTRO", "!! ERRORE ricerca", "!! INDICE solo", "!! GUIDA NON", "!! NUMERO", "!! ERRORE", "!! RETE")
        val sum = "Giochi: ${games.size}\n" + bad.joinToString("\n") { b -> "$b: ${res.count { r -> r.contains(b) }}" }
        File("build/collaudo.txt").apply { parentFile.mkdirs() }.writeText(sum + "\n\n" + res.joinToString("\n") + "\nRIFIUTI " + codes.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(30) + "\nRICHIESTE " + sites.values.sumOf { it[0] } + " " + sites.entries.sortedByDescending { it.value[1] }.take(12).map { "${it.key} n=${it.value[0]} ms=${it.value[1]}" })
        println(sum)
    }

    private fun report(net: Net, title: String): String = buildString {
        appendLine("## $title")
        val t0 = System.currentTimeMillis()
        val wikis = ConcurrentHashMap<String, MediaWiki>()
        val get = { a: String -> wikis.getOrPut(a) { MediaWiki(net, a) } }
        // metà dei seguiti parte da una guida "rovinata", con salvati il titolo e la pagina del capitolo precedente
        val before = title.hashCode().takeIf { it % 2 == 0 }?.let { GameIdentity.seriesName(title) }?.let { GuideData(titoloEn = it, wikiTitle = it) }
        val s = SourceFinder(net, get).find(Game(id = "x", titolo = title), before?.titoloEn)
        val after = (before ?: GuideData()).withSources(s, emptyList(), 1)
        if (before != null) appendLine("  guida rovinata con «${before.titoloEn}» -> en=${after.titoloEn} pagina=${after.wikiTitle}")
        if (before != null && s.reached && (after.titoloEn == before.titoloEn || after.wikiTitle == before.titoloEn)) appendLine("!! GUIDA NON CORRETTA")
        s.links?.labelEn?.let { en -> if (!sameNumbers(en, title)) appendLine("!! NUMERO DIVERSO $en") }
        if (!s.reached) appendLine("!! RETE")
        if (s.links == null) appendLine("!! SENZA GIOCO")
        if (s.wikipediaIt == null && s.wikipediaEn == null) appendLine("!! SENZA WIKIPEDIA")
        appendLine("  gioco=${s.links?.wikidata} en=${s.links?.labelEn} | wp=${s.wikipediaIt} / ${s.wikipediaEn} | titoli=${s.titles}")
        s.wikis.forEach { appendLine("  wiki ${it.score} ${if (it.own) "SUA" else "serie"} ${it.api} «${it.name}» art=${it.articles} propri=${it.specific} pagina=${it.page}") }
        val w0 = s.wikis.firstOrNull() ?: run { appendLine("!! SENZA WIKI ${s.rejected}"); return@buildString }
        val t1 = System.currentTimeMillis()
        val f = runCatching { GuideTopics.find(GuideTopics.allFor(get(w0.api), s.titles, w0.own, w0.page), s.titles, w0.name, w0.own, w0.api, w0.page) }
        f.exceptionOrNull()?.let { appendLine("!! ERRORE categorie $it") }
        val l = f.getOrDefault(emptyList())
        if (l.size < 3) appendLine("!! SENZA ARGOMENTI (${l.size})")
        else if (!w0.own && l.count { !it.ofSeries } <= 1) {
            appendLine(if (l.none { !it.ofSeries }) "!! SOLO SERIE" else "!! QUASI SOLO SERIE")
            // cosa offre la wiki per questo gioco: serve a capire come chiama le sue categorie
            appendLine("  categorie: " + runCatching { get(w0.api).searchCategories(s.titles.last(), 25) }.getOrDefault(emptyList()).map { it.first })
            w0.page?.let { p -> appendLine("  categorie della pagina: " + runCatching { get(w0.api).categoriesOf(listOf(p)).values.firstOrNull() }.getOrNull()) }
        }
        appendLine("  temi: " + l.joinToString("; ") { "${it.topic.key}=${it.category}(${it.size})${if (it.ofSeries) "*" else ""}" })
        val ti = System.currentTimeMillis()
        val home = runCatching { WikiIndex.withTopics(WikiIndex.load(get(w0.api), s.titles, w0.own, w0.page), l) }.getOrElse { appendLine("!! ERRORE indice $it"); null }
        if (home != null) {
            val mine = home.cards.filter { !it.ofSeries }
            if (home.cards.isEmpty()) appendLine("!! INDICE vuoto") else if (mine.isEmpty()) appendLine("!! INDICE solo serie")
            appendLine("  indice ${System.currentTimeMillis() - ti} ms, ${mine.size} schede, ${mine.sumOf { it.entries.size }} voci, generali ${home.cards.size - mine.size}, intro=${home.intro.length} img=${home.image != null}: " +
                mine.take(14).joinToString("; ") { c -> "${c.title}(${c.entries.size}) " + c.entries.take(2).joinToString("/") { it.target } })
        }
        val tf = System.currentTimeMillis()
        val filter = GameFilter(get(w0.api), s.titles, w0.own, w0.name)
        for (q in listOf("boss", "weapon", "map")) {
            val r = runCatching { filter.search(q) }.getOrElse { appendLine("!! ERRORE ricerca $q $it"); null } ?: continue
            if (r.all.size >= 10 && r.shown.isEmpty()) appendLine("!! FILTRO nasconde tutto «$q»")
            if (w0.own && r.others.size * 2 > r.all.size) appendLine("!! FILTRO nasconde troppo «$q»")
            appendLine("  cerca «$q»: suoi ${r.mine.size} ${r.mine.take(6).map { it.title }} | comuni ${r.general.size} ${r.general.take(6).map { it.title }} | altri ${r.others.size} ${r.others.take(8).map { it.title }}")
            val odd = r.general.map { it.title }.filter { ':' in it || '(' in it || " - " in it || '/' in it }.take(4)
            if (odd.isNotEmpty()) runCatching { get(w0.api).categoriesOf(odd, true) }.getOrNull()?.let { c -> appendLine("    comuni dubbi: " + odd.joinToString("; ") { "$it <${c[it].orEmpty().take(6).joinToString()}>" }) }
        }
        appendLine("  ricerca ${System.currentTimeMillis() - tf} ms")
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
                if (v.misplaced) appendLine("!! MAPPA fuori posto ${i.title} tot=${v.markers.size}")
            }
        }
        val tm = System.currentTimeMillis()
        val ms = runCatching { MapSites.find(net, s.titles) }.getOrElse { appendLine("!! ERRORE siti: $it"); emptyList() }
        appendLine("  rete siti: ${synchronized(mapNet) { mapNet.toList().also { mapNet.clear() } }}")
        appendLine("  siti di mappe: ${ms.filter { it.link != null }.map { it.site + "=" + it.link!!.url.removePrefix("https://") }} | non rispondono ${ms.filter { it.status == MapSites.UNREACHABLE }.map { it.site }} | ms ${System.currentTimeMillis() - tm}")
        // chi rifiuta la prima richiesta risponde alla seconda?
        if (ms.any { it.status == MapSites.UNREACHABLE }) {
            Thread.sleep(4000)
            val again = runCatching { MapSites.find(net, s.titles) }.getOrDefault(emptyList())
            appendLine("  siti di mappe, secondo tentativo: ${again.filter { r -> ms.none { it.site == r.site && it.status == r.status } }.map { "${it.site}: ${it.status} ${it.link?.url.orEmpty()}" }} rete ${synchronized(mapNet) { mapNet.toList().also { mapNet.clear() } }}")
        }
        appendLine("  tempi: fonti ${t1 - t0} temi ${t2 - t1} mappe ${System.currentTimeMillis() - t2}")
    }
}
