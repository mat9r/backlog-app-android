package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** I giochi di PC Game Pass: gli elenchi pubblici che usa xbox.com. */
@Serializable
data class CatalogoGamePass(val aggiornato: String = "", val titoli: Map<String, String> = emptyMap(), val inUscita: Set<String> = emptySet()) {
    /** Com'è messo un gioco nel catalogo. */
    data class Presenza(val titolo: String, val staPerUscire: Boolean)

    private val index by lazy { titoli.entries.groupBy { titleKey(pulito(it.value)) } }

    fun cerca(titolo: String): Presenza? {
        if (titoli.isEmpty()) return null
        val k = titleKey(titolo)
        val hit = index[k]?.firstOrNull() ?: titoli.entries.firstOrNull { (_, t) -> val p = pulito(t); sameNumbers(p, titolo) && baseTitle(p) == baseTitle(titolo) && baseTitle(p).isNotEmpty() } ?: return null
        return Presenza(hit.value, hit.key in inUscita)
    }
    companion object {
        /** "Hades II (Game Preview)", "Gears 5: edizione standard per PC" -> il nome del gioco */
        internal fun pulito(t: String) = cleanTitle(t).replace(Regex("(?i)\\s*\\((game preview|anteprima[^)]*|pc|windows[^)]*|xbox[^)]*)\\)"), "")
            .replace(Regex("(?i)\\s*[-–—:]?\\s*((standard|edizione standard|standard edition|pc edition|windows edition|windows 10 edition)( per pc)?|per (windows|pc)|for (windows|pc)|- windows|- pc)$"), "").replace(Regex("(?i)\\s+(pc|windows|edizione standard)$"), "").trim()
    }
}

class GamePass(private val net: Net) {
    private fun elenco(id: String): List<String> =
        (JSON.parseToJsonElement(net.get("https://catalog.gamepass.com/sigls/v2?id=$id&language=it-it&market=IT")) as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("id") as? JsonPrimitive)?.contentOrNull }

    /** Scarica il catalogo; i titoli già conosciuti non si richiedono di nuovo. */
    fun catalogo(vecchio: CatalogoGamePass, oggi: String): CatalogoGamePass {
        val ids = elenco(PC)
        if (ids.size < 50) throw NetError(-1, "elenco di Game Pass incompleto")
        val leaving = runCatching { elenco(PC_IN_USCITA) }.getOrDefault(emptyList()).toSet()
        val known = vecchio.titoli.filterKeys { it in ids }
        val new = ids.filter { it !in known }.chunked(20).parallel(4, 60) { c ->
            parseTitoli(net.get("https://displaycatalog.mp.microsoft.com/v7.0/products?bigIds=${c.joinToString(",")}&market=IT&languages=it-it&fieldsTemplate=browse"))
        }.filterNotNull().fold(emptyMap<String, String>()) { a, b -> a + b }
        return CatalogoGamePass(oggi, known + new, leaving)
    }

    companion object {
        private const val PC = "fdd9e2a7-0fee-49f6-ad69-4354098401ff"
        private const val PC_IN_USCITA = "cc7fc951-d00f-410e-9e02-5e4628e04163"
        fun parseTitoli(text: String): Map<String, String> = ((JSON.parseToJsonElement(text) as? JsonObject)?.get("Products") as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["ProductId"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val t = (((o["LocalizedProperties"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("ProductTitle") as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            id to cleanTitle(t)
        }.toMap()
    }
}
