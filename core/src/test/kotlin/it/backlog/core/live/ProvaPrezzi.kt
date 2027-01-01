package it.backlog.core.live

import it.backlog.core.*
import it.backlog.core.Eshop.Companion.gioco
import it.backlog.core.Eshop.Companion.upgrade
import kotlin.test.Test

/** Prezzi, upgrade e Game Pass veri: PREZZI="eshop" o "gamepass" */
fun main(a: Array<String>) = ProvaPrezzi().esegui(a[0])

class ProvaPrezzi {
    @Test fun prova() { esegui(System.getenv("PREZZI")?.takeIf { it.isNotBlank() } ?: return) }

    fun esegui(what: String) {
        val t0 = System.currentTimeMillis()
        if (what == "gamepass") {
            val c = GamePass(Net()).catalogo(CatalogoGamePass(), "2027-01-01")
            println("game pass ${c.titoli.size}, in uscita ${c.inUscita.map { c.titoli[it] }}, ${System.currentTimeMillis() - t0} ms")
            println(c.titoli.values.filter { Regex("(?i)edition|\\(|pc|windows").containsMatchIn(it) }.take(40).map { it + " => " + CatalogoGamePass.pulito(it) })
            for (t in listOf("Hollow Knight: Silksong", "Hades II", "Hades", "Starfield", "Stardew Valley", "Persona 3 Reload", "Minecraft", "Forza Horizon 5", "Elden Ring")) println("$t -> ${c.cerca(t)}")
            return
        }
        val e = Eshop(Net())
        val want = listOf("Hollow Knight" to "Switch", "Splatoon 3" to "Switch", "The Legend of Zelda: Tears of the Kingdom" to "Switch", "The Legend of Zelda: Tears of the Kingdom" to "Switch 2", "Mario Kart World" to "Switch 2", "Hades" to "Switch", "Hades II" to "Switch 2",
            "Super Mario Odyssey" to "Switch", "Monster Hunter Stories 3: Twisted Reflection" to "Switch 2", "Stardew Valley" to "Switch", "Animal Crossing: New Horizons" to "Switch", "Xenoblade Chronicles 3" to "Switch", "Donkey Kong Bananza" to "Switch 2", "Pikmin 4" to "Switch")
        val v = want.parallel(4, 40) { (t, p) -> Triple(t, p, runCatching { e.trova(t, p) }.getOrNull()) }.filterNotNull()
        val pr = e.prezzi(v.mapNotNull { it.third?.gioco }, "2027-01-01")
        v.forEach { (t, p, x) -> println("$t [$p] -> ${x?.titolo} ${x?.gioco} ${pr[x?.gioco]?.let { "${it.prezzo} pieno ${it.pieno} fine ${it.fineSconto}" }} ${x?.link}") }
        val ed = e.edizioni(); println("edizioni ${ed.size}")
        val up = want.filter { it.second == "Switch" }.mapNotNull { (t, p) -> Eshop.upgradeDi(Game("x", t, piattaforma = p), ed)?.let { t to it } }
        val upr = e.prezzi(up.mapNotNull { it.second.upgrade }, "x"); up.forEach { (t, x) -> println("upgrade $t -> ${x.titolo} ${upr[x.upgrade]?.prezzo}") }
        println("${System.currentTimeMillis() - t0} ms")
    }
}
