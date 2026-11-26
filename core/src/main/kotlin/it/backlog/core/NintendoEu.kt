package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.net.URLEncoder
import java.time.LocalDate

/**
 * Ricerca pubblica del sito Nintendo Europa (la stessa che usa nintendo.it): giochi Switch e Switch 2
 * con titolo italiano, data di uscita, editore, generi e copertina. Nessuna chiave, nessun costo.
 */
class NintendoEu(private val net: Net) {

    data class Doc(
        val titolo: String,
        val data: LocalDate?,
        val editore: String,
        val genere: String,
        val img: String,
        val switch2: Boolean,
        val switch1: Boolean,
    )

    /** Ricerca per titolo (per aggiungere un gioco). */
    fun search(q: String, rows: Int = 20): List<CatalogHit> =
        select(enc(q), "type:GAME", rows, 0).first.flatMap { it.toHits() }

    /** Tutti i giochi Switch 2 o Switch del sito, a pagine (per rigenerare il catalogo locale). */
    fun all(system: String, pageSize: Int = 1000, maxDocs: Int = 30000): List<Doc> {
        val fq = "type:GAME AND system_names_txt:\"$system\""
        val out = ArrayList<Doc>()
        var start = 0
        while (start < maxDocs) {
            val (docs, total) = select("*", fq, pageSize, start)
            out += docs
            start += pageSize
            if (docs.isEmpty() || start >= total) break
        }
        return out
    }

    /** Giochi usciti da poco o in arrivo (dal sito, ordinati per data). */
    fun releases(fromDaysAgo: Int = 60, max: Int = 3000): List<Doc> {
        val fq = "type:GAME AND dates_released_dts:[NOW-${fromDaysAgo}DAYS TO NOW+4YEARS]"
        val out = ArrayList<Doc>()
        var start = 0
        while (start < max) {
            val (docs, total) = select("*", fq, 500, start, sort = "dates_released_dts asc")
            out += docs
            start += 500
            if (docs.isEmpty() || start >= total) break
        }
        return out
    }

    private fun select(q: String, fq: String, rows: Int, start: Int, sort: String? = null): Pair<List<Doc>, Int> {
        val url = buildString {
            append("https://searching.nintendo-europe.com/it/select?q=").append(q)
            append("&fq=").append(enc(fq))
            append("&fl=").append(enc(FIELDS))
            append("&rows=").append(rows).append("&start=").append(start).append("&wt=json")
            if (sort != null) append("&sort=").append(enc(sort))
        }
        val root = JSON.parseToJsonElement(net.get(url)) as JsonObject
        val resp = root["response"] as JsonObject
        val total = (resp["numFound"] as? JsonPrimitive)?.intOrNull ?: 0
        val docs = (resp["docs"] as JsonArray).mapNotNull { parseDoc(it as? JsonObject) }
        return docs to total
    }

    private fun Doc.toHits(): List<CatalogHit> {
        val base = CatalogHit(titolo, "Switch", data?.year, editore, genere, img, fonte = "Nintendo")
        return buildList {
            if (switch2) add(base.copy(piattaforma = "Switch 2"))
            if (switch1 || !switch2) add(base)
        }
    }

    companion object {
        private const val FIELDS = "title,dates_released_dts,publisher,pretty_game_categories_txt,image_url_sq_s,image_url,system_names_txt"
        private val OK_HOSTS = setOf("www.nintendo.com", "fs-prod-cdn.nintendo-europe.com", "assets.nintendo.com", "img-eshop.cdn.nintendo.net")
        val GEN = listOf(
            "Gioco di ruolo" to "RPG", "Piattaforme" to "Platform", "Sparatutto" to "Sparatutto", "Picchiaduro" to "Picchiaduro",
            "Corse" to "Corse", "Sport" to "Sport", "Strategia" to "Strategia", "Simulazione" to "Simulazione", "Puzzle" to "Puzzle",
            "Avventura" to "Avventura", "Azione" to "Action", "Arcade" to "Action", "Party" to "Party", "Musica" to "Musica",
            "Da tavolo" to "Da tavolo",
        )

        fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        fun parseDoc(d: JsonObject?): Doc? {
            d ?: return null
            val name = cleanTitle(d["title"].s())
            if (name.isEmpty() || Regex("\\bdemo\\b", RegexOption.IGNORE_CASE).containsMatchIn(name)) return null
            val date = (d["dates_released_dts"] as? JsonArray)?.firstNotNullOfOrNull { el ->
                runCatching { LocalDate.parse(el.s().take(10)) }.getOrNull()
            }
            val cats = (d["pretty_game_categories_txt"] as? JsonArray)?.map { it.s() }.orEmpty()
            val gen = GEN.firstOrNull { (c, _) -> cats.any { it.contains(c) } }?.second.orEmpty()
            var img = d["image_url_sq_s"].s().ifEmpty { d["image_url"].s() }
            if (img.startsWith("//")) img = "https:$img"
            val host = runCatching { java.net.URI(img).host }.getOrNull()
            if (!img.startsWith("https://") || host !in OK_HOSTS) img = ""
            val sys = (d["system_names_txt"] as? JsonArray)?.map { it.s() }.orEmpty()
            val s2 = sys.any { it.contains("Switch 2") } || name.lowercase().contains("switch 2 edition")
            val s1 = sys.any { it.contains("Switch") && !it.contains("Switch 2") }
            return Doc(name, date, d["publisher"].s().trim(), gen, img, s2, s1)
        }

        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
    }
}
