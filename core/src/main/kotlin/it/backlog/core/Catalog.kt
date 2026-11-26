package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder

/** Una riga dei cataloghi locali, con la chiave di ricerca già calcolata. */
class CatalogEntry(val hit: CatalogHit) {
    val k: String = " " + fold(hit.titolo)
}

/**
 * Cataloghi per la ricerca istantanea mentre scrivi, senza rete: Nintendo eShop (+ Switch 2 dal sito Nintendo),
 * Steam e console retro. Sono gli stessi file della versione web; l'app aggiorna quello Nintendo da sola.
 */
class Catalog(val entries: List<CatalogEntry>) {

    private val byKey: Map<String, List<CatalogEntry>> by lazy { entries.groupBy { titleKey(it.hit.titolo) } }

    fun search(query: String, preferPlat: String? = null, limit: Int = 12): List<CatalogHit> {
        val q = fold(query)
        if (q.length < 2) return emptyList()
        val toks = q.split(" ")
        data class S(val sc: Int, val pl: Int, val len: Int, val e: CatalogEntry)
        val scored = ArrayList<S>()
        for (e in entries) {
            if (!toks.all { e.k.contains(it) }) continue
            val sc = when {
                e.k.startsWith(" $q") -> 0
                e.k.contains(" $q") -> 1
                toks.all { e.k.contains(" $it") } -> 2
                else -> 3
            }
            scored += S(sc, if (e.hit.piattaforma == preferPlat) 0 else 1, e.k.length, e)
        }
        scored.sortWith(compareBy<S>({ it.sc }, { it.pl }, { it.len }))
        return scored.take(limit).map { it.e.hit }
    }

    /** Il primo gioco del catalogo con lo stesso titolo (chiave) e, se possibile, la stessa piattaforma. */
    fun exact(title: String, plat: String?): CatalogHit? {
        val k = titleKey(title)
        if (k.isEmpty()) return null
        val all = byKey[k]?.map { it.hit } ?: return null
        return all.firstOrNull { it.piattaforma == plat && it.img.isNotEmpty() }
            ?: all.firstOrNull { it.img.isNotEmpty() && samePlatformFamily(it.piattaforma, plat) }
            ?: all.firstOrNull { it.piattaforma == plat }
    }

    companion object {
        fun of(vararg parts: List<CatalogEntry>) = Catalog(parts.flatMap { it })

        /** catalogo.json: {img, giochi: [[titolo, anno, editore, genere, sw2, icona]]} */
        fun parseNintendo(text: String): List<CatalogEntry> {
            val o = JSON.parseToJsonElement(text) as JsonObject
            val base = o["img"].s()
            return (o["giochi"] as JsonArray).mapNotNull { el ->
                val r = el as? JsonArray ?: return@mapNotNull null
                val icon = r.getOrNull(5).s()
                CatalogEntry(
                    CatalogHit(
                        titolo = r[0].s(),
                        piattaforma = if (r.getOrNull(4).i() == 1) "Switch 2" else "Switch",
                        anno = r.getOrNull(1).i()?.takeIf { it > 0 },
                        editore = r.getOrNull(2).s(),
                        genere = r.getOrNull(3).s(),
                        img = when {
                            icon.isEmpty() -> ""
                            icon.startsWith("https://") -> icon
                            else -> base + icon
                        },
                        fonte = "Nintendo",
                    ),
                )
            }
        }

        /** steam.json: {img: ".../{id}/header.jpg", giochi: [[titolo, appid]]} */
        fun parseSteam(text: String): List<CatalogEntry> {
            val o = JSON.parseToJsonElement(text) as JsonObject
            val tpl = o["img"].s()
            return (o["giochi"] as JsonArray).mapNotNull { el ->
                val r = el as? JsonArray ?: return@mapNotNull null
                val id = r.getOrNull(1).s()
                CatalogEntry(CatalogHit(titolo = r[0].s(), piattaforma = "PC", steamId = id, img = tpl.replace("{id}", id), fonte = "Steam"))
            }
        }

        /** retro.json: {img, sistemi: [[nome, repo]], giochi: [[titolo, anno, editore, genere, sistema, file]]} */
        fun parseRetro(text: String): List<CatalogEntry> {
            val o = JSON.parseToJsonElement(text) as JsonObject
            val tpl = o["img"].s()
            val sys = (o["sistemi"] as JsonArray).map { (it as JsonArray)[0].s() to it[1].s() }
            return (o["giochi"] as JsonArray).mapNotNull { el ->
                val r = el as? JsonArray ?: return@mapNotNull null
                val s = sys.getOrNull(r.getOrNull(4).i() ?: -1) ?: ("Retro" to "")
                val file = r.getOrNull(5).s()
                CatalogEntry(
                    CatalogHit(
                        titolo = r[0].s(),
                        piattaforma = "Retro",
                        anno = r.getOrNull(1).i()?.takeIf { it > 0 },
                        editore = r.getOrNull(2).s(),
                        genere = r.getOrNull(3).s(),
                        sistema = s.first,
                        img = if (file.isEmpty()) "" else tpl.replace("{repo}", s.second).replace("{file}", urlPart(file)),
                        fonte = "Retro",
                    ),
                )
            }
        }

        private fun urlPart(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        private fun kotlinx.serialization.json.JsonElement?.s(): String = (this as? JsonPrimitive)?.content?.takeIf { this !is kotlinx.serialization.json.JsonNull }.orEmpty()
        private fun kotlinx.serialization.json.JsonElement?.i(): Int? = (this as? JsonPrimitive)?.intOrNull
    }
}

fun samePlatformFamily(a: String?, b: String?): Boolean {
    fun fam(p: String?) = when (p) { "Switch", "Switch 2" -> "N"; "PC", "Steam Deck" -> "PC"; else -> p }
    return fam(a) == fam(b)
}
