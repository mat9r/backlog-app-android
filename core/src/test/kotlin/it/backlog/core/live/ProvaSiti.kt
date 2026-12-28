package it.backlog.core.live

import it.backlog.core.MapSites
import java.io.File
import kotlin.test.Test

/**
 * Con SITI=cartella legge gli elenchi salvati (un file per sito, col nome del sito) e stampa che cosa trova per ogni
 * gioco del collaudo: serve a controllare gli abbinamenti senza interrogare i siti.
 */
class ProvaSiti {
    @Test fun elenchi() {
        val dir = File(System.getenv("SITI") ?: return)
        val games = listOf("giochi", "giochi-nuovi").flatMap { javaClass.getResource("/$it.txt")!!.readText().lines() }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val out = StringBuilder()
        for (s in MapSites.SITES) {
            val f = File(dir, s.name).takeIf { it.exists() } ?: continue
            val e = MapSites.entries(s, f.readText())
            out.appendLine("## ${s.name}: ${e.size} giochi")
            games.forEach { g -> MapSites.best(e, listOf(g))?.let { out.appendLine("  $g -> ${it.names} ${it.url}") } }
        }
        out.appendLine("## dedicate"); games.forEach { g -> MapSites.dedicated(listOf(g)).takeIf { it.isNotEmpty() }?.let { d -> out.appendLine("  $g -> ${d.map { it.url }}") } }
        File("build/siti.txt").apply { parentFile.mkdirs() }.writeText(out.toString())
    }
}
