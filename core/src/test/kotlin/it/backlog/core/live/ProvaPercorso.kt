package it.backlog.core.live

import it.backlog.core.*
import kotlin.test.Test

/** Percorsi trovati sulle wiki vere: PERCORSO="api=Gioco;api=Gioco" */
fun main(a: Array<String>) = ProvaPercorso().esegui(a[0])

class ProvaPercorso {
    @Test fun prova() { esegui(System.getenv("PERCORSO")?.takeIf { it.isNotBlank() } ?: return) }

    fun esegui(spec: String) {
        for (x in spec.split(";")) {
            val (api, t0s) = x.split("=", limit = 2); val t = t0s.removeSuffix("!")
            val w = MediaWiki(Net(), api); val t0 = System.currentTimeMillis()
            val sb = StringBuilder("##### $t · $api\n")
            runCatching {
                val own = t0s.endsWith("!") || SourceFinder.isOwn(w.site().name, listOf(t))
                val f = GameFilter(w, listOf(t), own, w.site().name)
                val l = Percorsi.cerca(w, listOf(t), own) { f.isMine(it) }
                if (l.isEmpty()) sb.append("  categorie: " + w.searchCategories("main quests " + t.substringAfterLast(": "), 12) + " " + listOf("Main Quests in Tears of the Kingdom").map { it to f.isMine(it) } + GameIdentity(listOf(t)).about("Main Quests in " + t.substringAfterLast(": ")) + Percorsi.tipo("Main Quests in Tears of the Kingdom") + "\n")
                sb.append("  propria=$own, ${System.currentTimeMillis() - t0} ms\n")
                l.forEach { p -> sb.append("  [${p.punti}] ${p.tipo.label}${if (p.ordinato) "" else " (senza ordine)"} · ${p.titolo} · ${p.tappe.size}: " + p.tappe.take(9).joinToString(" > ") { it.titolo + (if (it.sezione.isEmpty()) "" else " {${it.sezione}}") } + " … " + p.tappe.takeLast(2).joinToString(" > ") { it.titolo } + "\n") }
                l.firstOrNull()?.tappe?.getOrNull(1)?.pagina?.let { pg -> val d = Percorsi.dettagli(w, pg, listOf(t)); sb.append("  tappa 2 $pg: ${d.intro.take(120)} | ${d.fatti} | ${d.gruppi.map { it.first.label to it.second.take(5) }}\n") }
            }.onFailure { sb.append("  ERRORE $it\n") }
            println(sb)
        }
    }
}
