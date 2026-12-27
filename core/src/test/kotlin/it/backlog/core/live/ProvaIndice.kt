package it.backlog.core.live

import it.backlog.core.MediaWiki
import it.backlog.core.Net
import it.backlog.core.WikiIndex
import kotlin.test.Test

/** Stampa l'indice di alcune wiki vere. Gira solo con INDICE="api#gioco#propria#pagina|…". */
class ProvaIndice {
    @Test fun indice() {
        val spec = System.getenv("INDICE")?.takeIf { it.isNotBlank() } ?: return
        val net = Net()
        val out = spec.split("|").map { s ->
            val (api, game, own, page) = s.split("#")
            runCatching {
                val t0 = System.currentTimeMillis()
                val h = WikiIndex.load(MediaWiki(net, api), listOf(game), own == "1", page.ifEmpty { null })
                "## $game ${System.currentTimeMillis() - t0} ms\n  ${h.page} img=${h.image != null} «${h.intro.take(90)}» fatti=${h.facts.map { it.first }}\n  sezioni=${h.sections.take(12)}\n" +
                    h.cards.joinToString("\n") { c -> "  ${if (c.ofSeries) "*" else " "} ${c.topic?.emoji ?: "·"} ${c.title} (${c.entries.size}): " + c.entries.take(7).joinToString(", ") { (if (it.category) "§" else "") + it.target } }
            }.getOrElse { "## $game ERRORE $it ${it.stackTrace.take(4)}" }
        }
        java.io.File("build/indice.txt").writeText(out.joinToString("\n"))
    }
}
