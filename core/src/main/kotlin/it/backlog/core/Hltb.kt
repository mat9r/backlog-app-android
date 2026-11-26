package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.roundToInt

/**
 * Durate e voto dei giocatori da HowLongToBeat, con la ricerca pubblica del sito (la stessa della pagina web).
 * HowLongToBeat non ha API ufficiali: se cambia il sito, questa fonte risulta "non disponibile" finché non si aggiorna l'app.
 */
class HowLongToBeat(private val net: Net) {

    data class Result(val hltb: Hltb, val certo: Boolean)

    private var token: String? = null
    private val headers get() = mapOf("Referer" to "https://howlongtobeat.com/", "Origin" to "https://howlongtobeat.com")

    private fun auth(): String {
        token?.let { return it }
        val o = JSON.parseToJsonElement(net.get("https://howlongtobeat.com/api/search/site/init?t=${System.currentTimeMillis()}", headers)) as JsonObject
        return (o["token"] as JsonPrimitive).content.also { token = it }
    }

    fun raw(query: String): List<JsonObject> {
        var last: Exception? = null
        repeat(2) {
            try {
                val res = net.postJson(
                    "https://howlongtobeat.com/api/search/site", body(query),
                    headers + mapOf("x-auth-token" to auth()),
                )
                val o = JSON.parseToJsonElement(res) as JsonObject
                return (o["data"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
            } catch (e: NetError) {
                last = e; token = null
                if (e.code == 0 || e.code == 404) throw e
            }
        }
        throw last ?: NetError(0, "HowLongToBeat non risponde")
    }

    /** Cerca un gioco; null se non c'è una corrispondenza abbastanza sicura. */
    fun find(title: String): Result? {
        val q = baseTitle(title).ifEmpty { fold(title) }
        if (q.isEmpty()) return null
        var cands = raw(q).map { Triple(score(title, it), it.n("count_comp") ?: 0.0, it) }.sortedWith(compareBy({ -it.first }, { -it.second }))
        if (cands.isEmpty() || cands[0].first < 1.2) {
            // titoli italiani o con sottotitolo diverso: riprova con la parte prima dei due punti
            val q2 = baseTitle(title.split(Regex("[:–—]| - "))[0])
            if (q2.split(" ").size >= 2) {
                cands = raw(q2).filter { (baseTitle(it.t("game_name")) + " ").startsWith("$q2 ") }
                    .map { Triple(1.5, it.n("count_comp") ?: 0.0, it) }.sortedBy { -it.second }
            }
        }
        val best = cands.firstOrNull()?.takeIf { it.first >= 1.2 } ?: return null
        val x = best.third
        val voto = x.n("review_score")?.toInt()?.takeIf { it > 0 && (x.n("count_comp") ?: 0.0) >= 5 }
        return Result(
            Hltb(x.n("game_id")?.toLong(), x.t("game_name"), ore(x.n("comp_main")), ore(x.n("comp_plus")), ore(x.n("comp_100")), voto),
            certo = best.first >= 3,
        )
    }

    companion object {
        fun ore(sec: Double?): Double? = sec?.let { (it / 3600 * 2).roundToInt() / 2.0 }?.takeIf { it > 0 }

        fun score(title: String, x: JsonObject): Double {
            val t = baseTitle(title)
            val names = listOf(baseTitle(x.t("game_name")), baseTitle(x.t("game_alias")))
            if (t in names) return 3.0
            val tt = t.split(" ").toSet()
            var best = 0.0
            for (n in names) {
                if (n.isEmpty()) continue
                val nn = n.split(" ").toSet()
                val common = (tt intersect nn).size
                if (common == 0) continue
                best = maxOf(best, common.toDouble() / maxOf(tt.size, nn.size) * 2)
            }
            return best
        }

        fun body(q: String): String = buildJsonObject {
            put("searchType", "games")
            putJsonArray("searchTerms") { q.split(" ").filter { it.isNotEmpty() }.forEach { add(JsonPrimitive(it)) } }
            put("searchPage", 1)
            put("size", 20)
            putJsonObject("searchOptions") {
                putJsonObject("games") {
                    put("userId", 0)
                    putJsonObject("platform") { put("mode", "include"); putJsonArray("values") {} }
                    put("sortCategory", "popular")
                    put("rangeCategory", "main")
                    putJsonObject("rangeTime") { put("min", null as Int?); put("max", null as Int?) }
                    putJsonObject("gameplay") {
                        for (k in listOf("perspective", "flow", "genre")) putJsonObject(k) { put("mode", "include"); putJsonArray("values") {} }
                    }
                    putJsonObject("year") { put("mode", "include"); putJsonArray("values") {} }
                    put("modifier", "")
                }
                putJsonObject("users") { put("sortCategory", "postcount") }
                putJsonObject("lists") { put("sortCategory", "follows") }
                put("filter", "")
                put("sort", 0)
                put("randomizer", 0)
            }
            put("useCache", true)
        }.toString()

        private fun JsonObject.t(k: String): String = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        private fun JsonObject.n(k: String): Double? = (this[k] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.longOrNull?.toDouble() }
    }
}
