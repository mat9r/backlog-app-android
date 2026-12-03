package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Collega un gioco alle sue fonti con Wikidata (il database libero dietro Wikipedia):
 * pagina Wikipedia italiana/inglese, wiki Fandom (proprietà P4073) e pagina del gioco sulla wiki (P6262).
 */
class GameLinks(private val net: Net) {

    data class Links(
        val wikidata: String,
        val label: String,
        val wikipediaIt: String?,
        val wikipediaEn: String?,
        val fandomApi: String?,
        val fandomTitle: String?,
        val officialSite: String?,
        val labelEn: String? = null,
    )

    private fun wd(params: String): JsonObject =
        JSON.parseToJsonElement(net.getOrCache("https://www.wikidata.org/w/api.php?format=json&$params", MediaWiki.HEADERS)) as JsonObject

    /** Cerca il gioco su Wikidata: prima con il codice Steam (sicuro), poi per titolo. */
    fun find(g: Game): Links? {
        val ids = LinkedHashSet<String>()
        g.steamId?.let { sid ->
            val o = wd("action=query&list=search&srsearch=${NintendoEu.enc("haswbstatement:P1733=$sid")}&srlimit=3")
            ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty().forEach { (it as? JsonObject)?.get("title").s().takeIf { t -> t.startsWith("Q") }?.let(ids::add) }
        }
        for (lang in listOf("it", "en")) {
            if (ids.size >= 6) break
            val o = wd("action=wbsearchentities&search=${NintendoEu.enc(g.titolo.take(80))}&language=$lang&uselang=$lang&type=item&limit=7")
            (o["search"] as? JsonArray).orEmpty().forEach { (it as? JsonObject)?.get("id").s().takeIf { t -> t.isNotEmpty() }?.let(ids::add) }
        }
        if (ids.isEmpty()) return null
        val ents = wd("action=wbgetentities&ids=${ids.take(12).joinToString("|")}&props=claims|sitelinks|labels&languages=it|en")
        return pick(g, ents, ids.toList())
    }

    companion object {
        /** Tipi di elemento Wikidata accettati: videogioco, serie di videogiochi, espansione, remake/remaster. */
        private val GAME_TYPES = setOf("Q7889", "Q7058673", "Q209163", "Q21125433", "Q16070115", "Q1066707", "Q865493", "Q64170203")
        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

        private fun claimStrings(e: JsonObject, prop: String): List<String> =
            ((e["claims"] as? JsonObject)?.get(prop) as? JsonArray).orEmpty().mapNotNull { c ->
                val v = ((c as? JsonObject)?.get("mainsnak") as? JsonObject)?.get("datavalue") as? JsonObject ?: return@mapNotNull null
                when (val value = v["value"]) {
                    is JsonPrimitive -> value.content
                    is JsonObject -> value["id"].s().ifEmpty { null }
                    else -> null
                }
            }

        fun pick(g: Game, ents: JsonObject, order: List<String>): Links? {
            val map = ents["entities"] as? JsonObject ?: return null
            val k = titleKey(g.titolo)
            data class C(val id: String, val e: JsonObject, val score: Int)
            val cands = order.mapIndexedNotNull { i, id ->
                val e = map[id] as? JsonObject ?: return@mapIndexedNotNull null
                val types = claimStrings(e, "P31")
                if (types.none { it in GAME_TYPES }) return@mapIndexedNotNull null
                val labels = (e["labels"] as? JsonObject)?.values?.map { (it as? JsonObject)?.get("value").s() }.orEmpty()
                val steam = g.steamId != null && g.steamId in claimStrings(e, "P1733")
                val exact = labels.any { titleKey(it) == k }
                val fandom = claimStrings(e, "P4073").isNotEmpty()
                C(id, e, (if (steam) 100 else 0) + (if (exact) 50 else 0) + (if ("Q7889" in types) 10 else 0) + (if (fandom) 5 else 0) - i)
            }
            val best = cands.filter { it.score >= 50 || cands.size == 1 && it.score >= 10 }.maxByOrNull { it.score } ?: return null
            val e = best.e
            val sl = e["sitelinks"] as? JsonObject
            fun site(k2: String) = ((sl?.get(k2) as? JsonObject)?.get("title")).s().ifEmpty { null }
            val fandomId = claimStrings(e, "P4073").firstOrNull()
            val article = claimStrings(e, "P6262").firstOrNull()
            val label = ((e["labels"] as? JsonObject)?.let { it["it"] ?: it["en"] } as? JsonObject)?.get("value").s()
            // P6262 è "wiki:Titolo_della_pagina"
            val fandomFromArticle = article?.substringBefore(':', "")?.ifEmpty { null }
            val wikiId = fandomId ?: fandomFromArticle
            return Links(
                wikidata = best.id, label = label.ifEmpty { g.titolo },
                wikipediaIt = site("itwiki"), wikipediaEn = site("enwiki"),
                fandomApi = wikiId?.let { MediaWiki.fandom(it) },
                fandomTitle = article?.substringAfter(':')?.replace('_', ' ')?.takeIf { fandomFromArticle == null || fandomFromArticle == wikiId },
                officialSite = claimStrings(e, "P856").firstOrNull(),
                labelEn = ((e["labels"] as? JsonObject)?.get("en") as? JsonObject)?.get("value").s().ifEmpty { null },
            )
        }
    }
}

/** Voce di Wikipedia in testo semplice, divisa per sezioni (Trama, Modalità di gioco, Sviluppo…). */
data class WikiArticle(val lang: String, val title: String, val url: String, val image: String?, val sections: List<Pair<String, String>>)

object Wikipedia {
    /** Se Wikidata non trova il gioco: ricerca su Wikipedia, accettando solo un titolo che inizia come quello del gioco. */
    fun search(net: Net, lang: String, title: String): String? {
        val extra = if (lang == "it") "videogioco" else "video game"
        val url = "https://$lang.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&list=search&srlimit=5&srsearch=" +
            NintendoEu.enc("$title $extra")
        val o = JSON.parseToJsonElement(net.getOrCache(url, MediaWiki.HEADERS)) as JsonObject
        val k = titleKey(title)
        return ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty()
            .mapNotNull { ((it as? JsonObject)?.get("title") as? JsonPrimitive)?.content }
            .firstOrNull { t -> titleKey(t.substringBefore(" (")) == k }
    }

    fun article(net: Net, lang: String, title: String): WikiArticle? {
        val url = "https://$lang.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&prop=extracts|pageimages" +
            "&explaintext=1&exsectionformat=wiki&redirects=1&pithumbsize=800&titles=${NintendoEu.enc(title)}"
        val o = JSON.parseToJsonElement(net.getOrCache(url, MediaWiki.HEADERS)) as JsonObject
        val p = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val text = (p["extract"] as? JsonPrimitive)?.content ?: return null
        val t = (p["title"] as? JsonPrimitive)?.content ?: title
        val img = ((p["thumbnail"] as? JsonObject)?.get("source") as? JsonPrimitive)?.content
        return WikiArticle(lang, t, "https://$lang.wikipedia.org/wiki/" + t.replace(' ', '_'), img, sections(text, if (lang == "it") "Introduzione" else "Introduction"))
    }

    /** "intro\n== Trama ==\ntesto\n=== Sotto ===\n…" -> [(Introduzione, intro), (Trama, testo), (Trama › Sotto, …)] */
    fun sections(text: String, introName: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val skip = Regex("(?i)^(note|bibliografia|collegamenti esterni|voci correlate|altri progetti|references|external links|see also|notes|further reading)$")
        var name = introName; var parent = ""
        val buf = StringBuilder()
        fun flush() {
            val body = buf.toString().trim().replace(Regex("\n{3,}"), "\n\n")
            if (body.isNotEmpty() && !skip.matches(name.substringAfterLast(" › "))) out += name to body
            buf.clear()
        }
        for (line in text.lines()) {
            val m = Regex("^(={2,6})\\s*(.*?)\\s*\\1$").matchEntire(line.trim())
            if (m != null) {
                flush()
                val lvl = m.groupValues[1].length; val h = m.groupValues[2]
                if (lvl == 2) { parent = h; name = h } else name = if (parent.isNotEmpty() && !skip.matches(parent)) "$parent › $h" else h
                if (skip.matches(parent)) name = parent
            } else buf.append(line).append('\n')
        }
        flush()
        return out
    }
}
