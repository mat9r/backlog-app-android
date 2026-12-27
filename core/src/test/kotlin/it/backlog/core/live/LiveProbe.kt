package it.backlog.core.live

import it.backlog.core.Game
import it.backlog.core.GameLinks
import it.backlog.core.GuideTopics
import it.backlog.core.allFor
import it.backlog.core.InteractiveMap
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.WikiFinder
import it.backlog.core.Wikipedia
import kotlin.test.Test

/** Prove sui dati veri delle wiki: girano solo con LIVE=1 (in locale, con la rete). */
class LiveProbe {
    private val live = System.getenv("LIVE") == "1"
    private val net by lazy { Net() }

    private fun mapReport(w: MediaWiki, title: String) {
        val full = try { w.map(title) } catch (e: Exception) { println("  $title: ERRORE ${e.message}"); return }
        val out = System.getenv("OUT")
        val views = if (full.backgrounds.isEmpty()) listOf(full) else full.backgrounds.indices.map { full.withBackground(it, full.markers) }
        views.forEachIndexed { i, m ->
            val shown = m.shown
            println("  $title [${full.backgrounds.getOrNull(i)?.name ?: "-"}]: bounds=${m.bounds} tot=${m.markers.size} dentro=${shown.size} cat=${m.categories.size} catUsate=${m.markers.map { it.category }.distinct().count { c -> m.categories.any { it.id == c } }}/${m.markers.map { it.category }.distinct().size}")
            if (out != null) java.io.File(out, (title + "_" + i).replace(Regex("[^A-Za-z0-9]+"), "_") + ".txt").writeText(
                m.imageUrl + "\n" + shown.joinToString("\n") { "${m.fx(it)} ${m.fy(it)} ${it.title}" })
        }
    }

    @Test fun maps() {
        if (!live) return
        for (api in (System.getenv("APIS") ?: "https://eldenring.fandom.com/api.php").split(",")) {
            val w = MediaWiki(net, api)
            val list = runCatching { w.maps() }.getOrElse { println("$api maps ERRORE $it"); emptyList() }
            println("$api -> ${list.size} mappe: ${list.take(12)}")
            list.take((System.getenv("NMAPS") ?: "6").toInt()).forEach { mapReport(w, it) }
        }
    }

    @Test fun links() {
        if (!live) return
        for (t in (System.getenv("GAMES") ?: "Elden Ring|Hollow Knight|The Legend of Zelda: Tears of the Kingdom|Monster Hunter Stories 3: Twisted Reflection").split("|")) {
            val g = Game(id = "x", titolo = t)
            println("  wp it=${runCatching { Wikipedia.searchGames(net, "it", t).take(2) }.getOrElse { it.message }} en=${runCatching { Wikipedia.searchGames(net, "en", t).take(2) }.getOrElse { it.message }}")
            val l = runCatching { GameLinks(net).find(g) }
            val found = runCatching { WikiFinder.find(net, t, listOfNotNull(l.getOrNull()?.fandomApi)) }
            println("$t -> links=${l.getOrNull()?.let { x -> "${x.wikidata} ${x.labelEn} wpIt=${x.wikipediaIt} wpEn=${x.wikipediaEn} wiki=${x.fandomApi} tutte=${x.fandomApis}" } ?: l.exceptionOrNull()} | finder=${found.getOrNull()?.map { it.api + " (" + it.name + ")" } ?: found.exceptionOrNull()}")
        }
    }

    @Test fun topics() {
        if (!live) return
        for (pair in (System.getenv("TOPICS") ?: "https://eldenring.fandom.com/api.php=Elden Ring").split(";")) {
            val (api, t) = pair.split("=", limit = 2)
            val r = runCatching { GuideTopics.allFor(MediaWiki(net, api), listOf(t)) }
            if (r.isFailure) { println("$api categorie ERRORE ${r.exceptionOrNull()}"); continue }
            val cats = r.getOrThrow()
            println("$api ($t): ${cats.size} categorie")
            GuideTopics.find(cats, listOf(t)).forEach { println("  ${it.topic.key}: ${it.category} (${it.size}) alt=${it.alternatives.take(3)}") }
        }
    }
}
