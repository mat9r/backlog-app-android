package it.backlog.core.live

import it.backlog.core.GameFilter
import it.backlog.core.MediaWiki
import it.backlog.core.Net
import kotlin.test.Test

/** Stampa come vengono filtrate le ricerche. Gira solo con FILTRO="api#gioco#propria#parola,parola|…". */
class ProvaFiltro {
    @Test fun filtro() {
        val spec = System.getenv("FILTRO")?.takeIf { it.isNotBlank() } ?: return
        val net = Net()
        val out = java.util.Collections.synchronizedList(ArrayList<String>())
        spec.split("|").mapIndexed { i, s ->
            Thread {
                val (api, game, own, qs) = s.split("#")
                val w = MediaWiki(net, api)
                val r = runCatching {
                    val f = GameFilter(w, listOf(game), own == "1", w.site().name)
                    qs.split(",").joinToString("\n") { q ->
                        val t0 = System.currentTimeMillis()
                        val x = if (q.startsWith("§")) f.split(w.categoryMembers(q.drop(1)).first, { it.isCategory }) { it.title }.let { m -> GameFilter.Split(m.mine.map { it.title }, m.general.map { it.title }, m.others.map { it.title }) }
                        else f.search(q).let { m -> GameFilter.Split(m.mine.map { it.title }, m.general.map { it.title }, m.others.map { it.title }) }
                        "  «$q» ${System.currentTimeMillis() - t0} ms\n    SUE ${x.mine.size}: ${x.mine.take(14)}\n    ?   ${x.general.size}: ${x.general.take(12)}\n    ALTRI ${x.others.size}: ${x.others.take(12)}"
                    }
                }.getOrElse { "  ERRORE $it" }
                out += "%02d ## $game  $api\n$r".format(i)
            }.apply { start() }
        }.forEach { it.join() }
        java.io.File("build/filtro.txt").writeText(out.sorted().joinToString("\n"))
    }
}
