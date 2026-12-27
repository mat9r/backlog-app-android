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
        /** tutte le wiki Fandom del gioco indicate da Wikidata, la più adatta per prima */
        val fandomApis: List<String> = emptyList(),
        /** serie di cui fa parte (Wikidata) */
        val series: String? = null,
    )

    /** Interroga Wikidata; se dice "troppe richieste" non si aspetta: i codici dei giochi arrivano anche da Wikipedia. */
    private fun wd(params: String): JsonObject =
        JSON.parseToJsonElement(net.getQuick("https://www.wikidata.org/w/api.php?format=json&$params", MediaWiki.HEADERS)) as JsonObject

    /** Scheda di un elemento da un indirizzo con cache (regge molto meglio i limiti di richieste di Wikidata). */
    private fun entity(id: String): JsonObject? = runCatching {
        val o = JSON.parseToJsonElement(net.getOrCache("https://www.wikidata.org/wiki/Special:EntityData/$id.json", MediaWiki.HEADERS)) as JsonObject
        (o["entities"] as? JsonObject)?.values?.firstOrNull() as? JsonObject
    }.getOrNull()

    /** Se il gioco non ha una wiki sua su Wikidata, vale quella della serie ("Rise of the Tomb Raider" -> "Tomb Raider"). */
    private fun withSeries(l: Links): Links {
        if (l.series == null || l.fandomApis.any { !isGeneric(it) }) return l
        val e = entity(l.series) ?: return l
        return l.copy(fandomApis = l.fandomApis + rankWikis(claimStrings(e, "P4073"), l.labelEn ?: l.label).filter { '.' !in it && '/' !in it }.take(2).map { MediaWiki.fandom(it) })
    }

    /** Cerca il gioco su Wikidata: prima con il codice Steam (sicuro), poi per titolo (anche in inglese). */
    fun find(g: Game, extraTitles: List<String> = emptyList()): Links? {
        val ids = LinkedHashSet<String>()
        g.steamId?.let { sid ->
            runCatching {
                val o = wd("action=query&list=search&srsearch=${NintendoEu.enc("haswbstatement:P1733=$sid")}&srlimit=3")
                ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty().forEach { (it as? JsonObject)?.get("title").s().takeIf { t -> t.startsWith("Q") }?.let(ids::add) }
            }
        }
        var lastError: Exception? = null
        val titles = (listOf(g.titolo) + extraTitles).filter { it.isNotBlank() }.distinct()
        for (t in titles) for (lang in listOf("it", "en")) {
            if (ids.size >= 8) break
            try {
                val o = wd("action=wbsearchentities&search=${NintendoEu.enc(t.take(80))}&language=$lang&uselang=$lang&type=item&limit=7")
                (o["search"] as? JsonArray).orEmpty().forEach { (it as? JsonObject)?.get("id").s().takeIf { x -> x.isNotEmpty() }?.let(ids::add) }
            } catch (e: Exception) { lastError = e }
        }
        // se Wikidata lo riconosce già, basta così: meno richieste, risposta più rapida
        if (ids.isNotEmpty()) match(g, ids.toList(), extraTitles)?.let { return it }
        val before = ids.size
        // Wikipedia trova anche titoli scritti in modo diverso, e ogni voce porta il codice Wikidata del gioco
        for (t in titles.take(2)) for (lang in listOf("en", "it")) {
            if (ids.size >= 10) break
            try { Wikipedia.searchGames(net, lang, t).take(3).mapNotNull { it.qid }.forEach { ids += it } } catch (e: Exception) { lastError = lastError ?: e }
        }
        if (ids.isEmpty()) { lastError?.let { throw it }; return null }
        return if (ids.size > before) match(g, ids.toList(), extraTitles) else null
    }

    private fun match(g: Game, ids: List<String>, extraTitles: List<String>): Links? {
        // "mul" = nomi uguali in tutte le lingue (es. "Elden Ring"): senza, molti giochi non si riconoscono
        val ents: JsonObject = runCatching {
            wd("action=wbgetentities&ids=${ids.take(12).joinToString("|")}&props=claims|sitelinks|labels|aliases&languages=mul|en|it")
        }.getOrElse {
            // Wikidata limita le richieste: si leggono le schede dagli indirizzi con cache
            JsonObject(mapOf("entities" to JsonObject(ids.take(6).parallel(3) { id -> entity(id)?.let { id to it } }.filterNotNull().toMap())))
        }
        return pick(g, ents, ids, extraTitles)?.let(::withSeries)
    }

    companion object {
        /** Tipi di elemento Wikidata accettati: videogioco, serie di videogiochi, espansione, remake/remaster. */
        private val GAME_TYPES = setOf("Q7889", "Q7058673", "Q209163", "Q21125433", "Q16070115", "Q1066707", "Q865493", "Q64170203", "Q4393107", "Q111223304")
        /** Wiki Fandom generiche (non del singolo gioco), da usare solo se non c'è di meglio. */
        val GENERIC_WIKIS = setOf("video-games", "videogames", "nintendo", "gaming", "games", "playstation", "xbox", "sega", "capcom", "steam", "videogame", "video-game-databank", "videogamedatabank", "gameshub", "vgfaq", "nintendoswitch", "switch", "community", "gamicus", "logos", "markiplier", "the-spiffing", "gamedia", "marvel", "disney", "microsoft", "ubisoft", "characters")
        fun isGeneric(api: String?) = api != null && GENERIC_WIKIS.any { g -> api.contains("//$g.fandom.com") || api.contains(".$g.fandom.com") }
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

        /** Tutti i nomi di un elemento: etichette (anche "mul"), alias e titoli delle voci di Wikipedia. */
        fun names(e: JsonObject): List<String> {
            val out = ArrayList<String>()
            (e["labels"] as? JsonObject)?.values?.forEach { out += (it as? JsonObject)?.get("value").s() }
            (e["aliases"] as? JsonObject)?.values?.forEach { l -> (l as? JsonArray)?.forEach { out += (it as? JsonObject)?.get("value").s() } }
            (e["sitelinks"] as? JsonObject)?.let { sl -> listOf("enwiki", "itwiki").forEach { k -> out += ((sl[k] as? JsonObject)?.get("title")).s().substringBefore(" (") } }
            return out.filter { it.isNotBlank() }.distinct()
        }

        /** Wiki Fandom indicate da Wikidata (P4073), in ordine: inglese e specifica del gioco prima, generiche in fondo. */
        fun rankWikis(ids: List<String>, title: String): List<String> {
            val words = baseTitle(title).split(" ").filter { it.length >= 3 }
            return ids.distinct().sortedWith(compareBy<String>(
                { it.substringAfterLast('.').lowercase() in GENERIC_WIKIS },
                { it.contains('.') || it.contains('/') },                 // versioni in altre lingue dopo
                { id -> -words.count { w -> id.lowercase().contains(w) } },
            ))
        }

        fun pick(g: Game, ents: JsonObject, order: List<String>, otherTitles: List<String> = emptyList()): Links? {
            // un altro nome con numeri diversi è di un altro capitolo
            val extraTitles = otherTitles.filter { sameNumbers(it, g.titolo) }
            val map = ents["entities"] as? JsonObject ?: return null
            val keys = (listOf(g.titolo) + extraTitles).map { arabic(titleKey(it)) }.filter { it.isNotEmpty() }.toSet()
            data class C(val id: String, val e: JsonObject, val score: Int)
            val cands = order.mapIndexedNotNull { i, id ->
                val e = map[id] as? JsonObject ?: return@mapIndexedNotNull null
                val types = claimStrings(e, "P31")
                if (types.none { it in GAME_TYPES }) return@mapIndexedNotNull null
                val nm = names(e).map { arabic(titleKey(it)) }
                val steam = g.steamId != null && g.steamId in claimStrings(e, "P1733")
                val exact = nm.any { it in keys }
                // titolo con sottotitolo diverso o edizione: tutte le parole del nome sono nel titolo
                // titolo scritto in modo diverso (ordine delle parole, sottotitolo, edizione): basta che si somiglino molto
                val all = listOf(g.titolo) + extraTitles
                val close = !exact && names(e).any { n -> all.any { t -> mayBeSameGame(n, t) } }
                val covers = close && names(e).any { n -> all.any { t -> coversTitle(n, t) && mayBeSameGame(n, t) } }
                val fandom = claimStrings(e, "P4073").isNotEmpty()
                C(id, e, (if (steam) 100 else 0) + (if (exact) 50 else if (covers) 38 else if (close) 30 else 0) + (if ("Q7889" in types) 10 else 0) + (if (fandom) 5 else 0) - i)
            }
            // un solo candidato con un nome diverso non basta: sarebbe un altro gioco
            val best = cands.filter { it.score >= 25 }.maxByOrNull { it.score } ?: return null
            val e = best.e
            val sl = e["sitelinks"] as? JsonObject
            fun site(k2: String) = ((sl?.get(k2) as? JsonObject)?.get("title")).s().ifEmpty { null }
            val labels = e["labels"] as? JsonObject
            fun label(l: String) = ((labels?.get(l) as? JsonObject)?.get("value")).s().ifEmpty { null }
            val enName = label("en") ?: label("mul") ?: site("enwiki")?.substringBefore(" (")
            val wikis = rankWikis(claimStrings(e, "P4073"), enName ?: g.titolo)
            val articles = claimStrings(e, "P6262")
            val wikiId = wikis.firstOrNull() ?: articles.firstOrNull()?.substringBefore(':', "")?.ifEmpty { null }
            // P6262 è "wiki:Titolo_della_pagina": si prende quello della wiki scelta
            val article = articles.firstOrNull { it.substringBefore(':') == wikiId } ?: articles.firstOrNull { wikiId == null }
            return Links(
                wikidata = best.id, label = label("it") ?: enName ?: g.titolo,
                wikipediaIt = site("itwiki"), wikipediaEn = site("enwiki"),
                fandomApi = wikiId?.let { MediaWiki.fandom(it) },
                fandomTitle = article?.substringAfter(':')?.replace('_', ' '),
                officialSite = claimStrings(e, "P856").firstOrNull(),
                labelEn = enName,
                fandomApis = wikis.map { MediaWiki.fandom(it) },
                series = claimStrings(e, "P179").firstOrNull(),
            )
        }
    }
}

/** Voce di Wikipedia in testo semplice, divisa per sezioni (Trama, Modalità di gioco, Sviluppo…). */
data class WikiArticle(val lang: String, val title: String, val url: String, val image: String?, val sections: List<Pair<String, String>>)

object Wikipedia {
    /** Se Wikidata non trova il gioco: ricerca su Wikipedia, accettando solo un titolo che inizia come quello del gioco. */
    /** Risultato di una ricerca di videogiochi su Wikipedia: titolo della voce e codice Wikidata. */
    data class Hit(val title: String, val qid: String?, val score: Double)

    /**
     * Cerca il gioco su Wikipedia e tiene solo le voci di videogiochi con un titolo abbastanza simile
     * (non serve che sia identico: edizioni, sottotitoli e ordine delle parole cambiano da un paese all'altro).
     */
    fun searchGames(net: Net, lang: String, title: String): List<Hit> {
        val extra = if (lang == "it") "videogioco" else "video game"
        val url = "https://$lang.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&generator=search&gsrlimit=8" +
            "&prop=pageprops|description&ppprop=wikibase_item&gsrsearch=" + NintendoEu.enc("$title $extra")
        val o = JSON.parseToJsonElement(net.getQuick(url, MediaWiki.HEADERS, 1)) as JsonObject
        val pages = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return pages.sortedBy { (it["index"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 99 }.mapNotNull { p ->
            val t = (p["title"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val desc = fold((p["description"] as? JsonPrimitive)?.content)
            val qid = ((p["pageprops"] as? JsonObject)?.get("wikibase_item") as? JsonPrimitive)?.content
            val isGame = desc.contains("video") || desc.contains("gioco") || t.contains("videogioco") || t.contains("video game") || desc.isEmpty()
            if (!isGame || desc.contains("series") || desc.contains("serie") || desc.contains("film") || desc.contains("character") || desc.contains("personaggio")) return@mapNotNull null
            val sc = titleSimilarity(t.substringBefore(" ("), title)
            if (sc < 0.5) null else Hit(t, qid, sc)
        }.sortedByDescending { it.score + if (coversTitle(it.title.substringBefore(" ("), title)) 0.3 else 0.0 }
    }

    fun search(net: Net, lang: String, title: String): String? = searchGames(net, lang, title).firstOrNull()?.title

    /** La voce a cui Wikipedia stessa rimanda per questo titolo esatto, se parla di un videogioco. */
    fun redirect(net: Net, lang: String, titles: List<String>): String? = titles.take(3).firstNotNullOfOrNull { t ->
        runCatching {
            val o = JSON.parseToJsonElement(net.getQuick("https://$lang.wikipedia.org/w/api.php?format=json&formatversion=2&action=query&redirects=1&prop=description|pageprops&titles=${NintendoEu.enc(t)}", MediaWiki.HEADERS, 1)) as JsonObject
            val p = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: return@runCatching null
            if (p.containsKey("missing") || (p["pageprops"] as? JsonObject)?.containsKey("disambiguation") == true) return@runCatching null
            val d = fold((p["description"] as? JsonPrimitive)?.content)
            val game = d.contains("videogioc") || d.contains("video game") || d.contains("video gioc") || d.isEmpty() && baseTitle(t).contains(' ')
            // la voce della serie ("Pokémon") non è quella del gioco
            if (!game || d.startsWith("serie") || d.contains("game series") || d.contains("franchise")) null else (p["title"] as? JsonPrimitive)?.content
        }.getOrNull()
    }

    /** La voce più somigliante per tutti i titoli noti; mai quella di un gioco solo vicino ("Pokopia" per "Pokémon Scarlatto"). */
    fun best(net: Net, lang: String, titles: List<String>): String? =
        titles.flatMap { t -> runCatching { searchGames(net, lang, t) }.getOrDefault(emptyList()).map { it to GameIdentity.tokens(t) } }
            .filter { (h, want) ->
                val got = GameIdentity.tokens(h.title.substringBefore(" ("))
                h.score >= 0.75 || h.score >= 0.5 && (want.containsAll(got) || got.containsAll(want))
            }.maxByOrNull { it.first.score }?.first?.title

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
