package it.backlog.core.live

import it.backlog.core.*
import kotlin.test.Test

/** Scritte lette sullo schermo cercate nelle wiki vere: "api=Riga|Riga" */
fun main(a: Array<String>) = ProvaInquadra().esegui(a[0])

class ProvaInquadra {
    @Test fun prova() { esegui(System.getenv("INQUADRA")?.takeIf { it.isNotBlank() } ?: return) }

    fun esegui(spec: String) {
        val (api, r) = spec.split("=", limit = 2); val net = Net(); val t0 = System.currentTimeMillis()
        val l = Foto.nellaWiki(net, MediaWiki(net, api), r.split("|").map { RigaFoto(it, 20f) }) { it }
        println("$api $r -> ${l.map { "${it.letto} => ${it.nome}${if (it.api != null) " (wiki italiana)" else ""} ${"%.2f".format(it.punti)}" }} ${System.currentTimeMillis() - t0} ms")
    }
}
