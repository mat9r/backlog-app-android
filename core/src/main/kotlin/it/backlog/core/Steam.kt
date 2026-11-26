package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.jsoup.Jsoup
import java.time.LocalDate
import java.time.YearMonth

/** Negozio Steam: ricerca, scheda del gioco e uscite in arrivo. Sono le pagine pubbliche del negozio, senza chiave. */
class Steam(private val net: Net) {

    data class Details(val anno: Int?, val sviluppatore: String?, val genere: String?, val header: String?)

    data class Upcoming(val titolo: String, val appid: String, val dateText: String, val img: String)

    fun search(term: String): List<CatalogHit> {
        val url = "https://store.steampowered.com/api/storesearch/?term=${NintendoEu.enc(term)}&l=italian&cc=IT"
        val o = JSON.parseToJsonElement(net.get(url)) as JsonObject
        return (o["items"] as? JsonArray).orEmpty().mapNotNull { el ->
            val it = el as? JsonObject ?: return@mapNotNull null
            if (it["type"].s() != "app") return@mapNotNull null
            val id = it["id"].s()
            CatalogHit(titolo = it["name"].s(), piattaforma = "PC", steamId = id, img = header(id), fonte = "Steam")
        }
    }

    fun details(appid: String): Details? {
        val url = "https://store.steampowered.com/api/appdetails?appids=$appid&filters=basic,release_date,developers,genres&l=english"
        val o = JSON.parseToJsonElement(net.get(url)) as? JsonObject ?: return null
        val entry = o[appid] as? JsonObject ?: return null
        if ((entry["success"] as? JsonPrimitive)?.booleanOrNull != true) return null
        val d = entry["data"] as? JsonObject ?: return null
        val anno = yearOf((d["release_date"] as? JsonObject)?.get("date").s())
        val dev = (d["developers"] as? JsonArray)?.map { it.s().trim() }?.firstOrNull { it.isNotEmpty() }?.take(60)
        val gs = (d["genres"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.get("description").s().lowercase() }.orEmpty()
        val gen = GENRES.firstOrNull { (w, _) -> gs.any { it.contains(w) } }?.second
        val head = d["header_image"].s().takeIf { it.startsWith("https://") }
        return Details(anno, dev, gen, head)
    }

    /** Giochi popolari in arrivo su Steam (pagina "In arrivo" del negozio). */
    fun upcoming(pages: Int = 3): List<Upcoming> {
        val out = ArrayList<Upcoming>()
        for (p in 0 until pages) {
            val url = "https://store.steampowered.com/search/results/?filter=popularcomingsoon&infinite=1&count=100&start=${p * 100}&cc=IT&l=english"
            val o = JSON.parseToJsonElement(net.get(url)) as JsonObject
            val html = o["results_html"].s()
            val rows = parseResultsHtml(html)
            out += rows
            if (rows.size < 50) break
        }
        return out.distinctBy { it.appid }
    }

    companion object {
        private val GENRES = listOf(
            "rpg" to "RPG", "action" to "Action", "adventure" to "Avventura", "strategy" to "Strategia",
            "simulation" to "Simulazione", "sports" to "Sport", "racing" to "Corse", "indie" to "Indie",
        )
        private const val CDN = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/"
        fun header(id: String) = "$CDN$id/header.jpg"
        fun capsule(id: String) = "$CDN$id/library_600x900.jpg"

        fun parseResultsHtml(html: String): List<Upcoming> =
            Jsoup.parseBodyFragment(html).select("a.search_result_row").mapNotNull { a ->
                val id = a.attr("data-ds-appid").substringBefore(',').trim()
                val t = a.selectFirst(".title")?.text()?.trim().orEmpty()
                if (id.isEmpty() || t.isEmpty()) return@mapNotNull null
                Upcoming(cleanTitle(t), id, a.selectFirst(".search_released")?.text()?.trim().orEmpty(), header(id))
            }

        private val MON = mapOf(
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
            "jul" to 7, "aug" to 8, "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
        )
        private fun mon(w: String) = MON[w.lowercase().trimEnd('.').take(4)] ?: MON[w.lowercase().take(3)]

        /**
         * Converte la data del negozio Steam ("12 Dec, 2026", "Dec 12, 2026", "December 2026", "Q1 2027", "2027",
         * "Coming soon", "To be announced") in un periodo: (inizio, fine, precisione, etichetta).
         */
        fun parseDate(raw: String): Period {
            val t = raw.replace(",", " ").replace(Regex("\\s+"), " ").trim()
            Regex("(\\d{1,2}) ([A-Za-z.]+) (\\d{4})").matchEntire(t)?.let { m ->
                val mo = mon(m.groupValues[2]) ?: return@let
                return runCatching { LocalDate.of(m.groupValues[3].toInt(), mo, m.groupValues[1].toInt()) }.getOrNull()
                    ?.let { Period(it, it, "g") } ?: Period.TBA
            }
            Regex("([A-Za-z.]+) (\\d{1,2}) (\\d{4})").matchEntire(t)?.let { m ->
                val mo = mon(m.groupValues[1]) ?: return@let
                return runCatching { LocalDate.of(m.groupValues[3].toInt(), mo, m.groupValues[2].toInt()) }.getOrNull()
                    ?.let { Period(it, it, "g") } ?: Period.TBA
            }
            Regex("([A-Za-z.]+) (\\d{4})").matchEntire(t)?.let { m ->
                val mo = mon(m.groupValues[1]) ?: return@let
                val ym = YearMonth.of(m.groupValues[2].toInt(), mo)
                return Period(ym.atDay(1), ym.atEndOfMonth(), "m")
            }
            Regex("(?i)q([1-4]) (\\d{4})").matchEntire(t)?.let { m ->
                val q = m.groupValues[1].toInt(); val y = m.groupValues[2].toInt()
                return Period(LocalDate.of(y, q * 3 - 2, 1), YearMonth.of(y, q * 3).atEndOfMonth(), "q", "Q$q $y")
            }
            Regex("(\\d{4})").matchEntire(t)?.let { m ->
                val y = m.groupValues[1].toInt()
                return Period(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "a", "$y")
            }
            return Period.TBA
        }

        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it.isString || it.content.isNotEmpty() }?.content
            ?.takeIf { this !is kotlinx.serialization.json.JsonNull }.orEmpty()
    }
}

data class Period(val start: LocalDate?, val end: LocalDate?, val prec: String, val label: String = "") {
    companion object { val TBA = Period(null, null, "tba", "Da annunciare") }
}
