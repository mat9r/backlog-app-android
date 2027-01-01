package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import org.jsoup.Jsoup
import java.util.Locale
import kotlin.math.round

@Serializable
data class Offerta(
    val sito: String,
    val titolo: String,
    val prezzo: Double,
    val spedizione: Double? = null,
    val totale: Double,
    val stima: Boolean,
    val condizioni: String = "",
    val link: String,
    val note: String = "",
)

@Serializable
data class Nuovo(val prezzo: Double, val sito: String, val link: String)

@Serializable
data class UsatoResult(
    val aggiornato: String,
    val titolo: String,
    val piattaforma: String,
    val nuovo: Nuovo? = null,
    val offerte: List<Offerta>,
    val migliore: Double? = null,
    val sottoSoglia: Boolean = false,
    val consiglio: String,
    /** esito per sito: "ok", "nessun risultato", "bloccato", "non disponibile" */
    val siti: Map<String, String>,
)

/**
 * Offerte dell'usato (e prezzo del nuovo) per i giochi Switch / Switch 2, cercate dal telefono sulle pagine
 * pubbliche: CEX, Subito, Vinted e Amazon. Niente accessi, niente acquisti: solo lettura dei risultati di ricerca.
 */
class UsatoSearch(private val net: Net, private val vintedNet: Net = Net(Net.defaultClient().newBuilder().cookieJar(MemoryCookies()).build())) {

    /** Un annuncio grezzo, prima dei filtri. */
    data class Raw(val sito: String, val titolo: String, val prezzo: Double, val spedizione: Double?, val condizioni: String, val link: String, val nuovo: Boolean = false, val contanti: Double? = null, val buono: Double? = null)

    fun search(g: Game, today: String): UsatoResult = cerca(g, today).first

    /** Anche gli annunci grezzi, da cui si stima il valore di rivendita. */
    fun cerca(g: Game, today: String, conNuovo: Boolean = true): Pair<UsatoResult, List<Raw>> {
        val q = baseTitle(g.titolo).ifEmpty { fold(g.titolo) }
        val pl = if (g.piattaforma == "Switch 2") "switch 2" else "switch"
        val siti = LinkedHashMap<String, String>()
        val raw = ArrayList<Raw>()
        fun run(name: String, f: () -> List<Raw>) {
            try {
                val r = f(); raw += r
                siti[name] = if (r.isEmpty()) "nessun risultato" else "ok"
            } catch (e: NetError) {
                siti[name] = if (e.code == 403 || e.code == 429 || e.code == 503) "bloccato" else "non disponibile"
            } catch (e: Exception) { siti[name] = "non disponibile" }
        }
        run("CEX") { cex(q) }
        run("Subito") { subito("$q $pl") }
        run("Vinted") { vinted("$q $pl") }
        if (conNuovo) run("Amazon") { amazon("$q $pl") }
        return evaluate(g, raw, siti, today) to raw
    }

    fun cex(q: String): List<Raw> {
        val url = "https://wss2.cex.it.webuy.io/v3/boxes?q=${NintendoEu.enc(q)}&firstRecord=1&count=50&sortBy=sellprice&sortOrder=asc"
        return parseCex(net.get(url, mapOf("Origin" to "https://it.webuy.com", "Referer" to "https://it.webuy.com/")))
    }

    fun subito(q: String): List<Raw> =
        parseSubito(net.get("https://www.subito.it/annunci-italia/vendita/videogiochi/?q=${NintendoEu.enc(q)}&shp=true&order=priceasc"))

    fun vinted(q: String): List<Raw> {
        // La ricerca di Vinted vuole i cookie che il sito dà alla prima visita (come in un browser).
        vintedNet.get("https://www.vinted.it/")
        val url = "https://www.vinted.it/api/v2/catalog/items?search_text=${NintendoEu.enc(q)}&per_page=40&order=price_low_to_high"
        return parseVinted(vintedNet.get(url, mapOf("Accept" to "application/json", "Referer" to "https://www.vinted.it/catalog")))
    }

    fun amazon(q: String): List<Raw> = parseAmazon(net.get("https://www.amazon.it/s?k=${NintendoEu.enc(q)}&i=videogames"))

    companion object {
        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
        private fun JsonElement?.d(): Double? = (this as? JsonPrimitive)?.let { p ->
            if (p is JsonNull) null else p.doubleOrNull ?: euro(p.content)
        }
        private fun JsonElement?.o(): JsonObject? = this as? JsonObject

        /** "24,90 €", "€ 1.234,50", "24.9" -> numero */
        fun euro(s: String?): Double? {
            val t = s?.replace(" ", " ")?.trim() ?: return null
            val m = Regex("(\\d{1,3}(?:[.\\s]\\d{3})+|\\d+)(?:[,.](\\d{1,2}))?").find(t) ?: return null
            val int = m.groupValues[1].replace(".", "").replace(" ", "")
            val dec = m.groupValues[2]
            return "$int.${dec.ifEmpty { "0" }}".toDoubleOrNull()
        }

        fun parseCex(text: String): List<Raw> {
            val root = JSON.parseToJsonElement(text).o() ?: return emptyList()
            val data = root["response"].o()?.get("data").o() ?: root["data"].o() ?: return emptyList()
            val boxes = data["boxes"] as? JsonArray ?: return emptyList()
            return boxes.mapNotNull { el ->
                val b = el.o() ?: return@mapNotNull null
                val cat = (b["categoryFriendlyName"].s() + " " + b["categoryName"].s()).lowercase()
                if (!cat.contains("switch")) return@mapNotNull null
                if (b["outOfStock"].d()?.toInt() == 1) return@mapNotNull null
                val price = b["sellPrice"].d() ?: return@mapNotNull null
                val id = b["boxId"].s()
                Raw("CEX", b["boxName"].s() + if (cat.contains("switch 2")) " (Switch 2)" else "", price, 2.99, "usato garantito CEX",
                    "https://it.webuy.com/product-detail?id=${NintendoEu.enc(id)}", contanti = b["cashPrice"].d(), buono = b["exchangePrice"].d())
            }
        }

        /** Subito è un sito Next.js: gli annunci stanno nel JSON "__NEXT_DATA__" della pagina. */
        fun parseSubito(html: String): List<Raw> {
            val doc = Jsoup.parse(html)
            val json = doc.selectFirst("script#__NEXT_DATA__")?.data() ?: return emptyList()
            val out = ArrayList<Raw>()
            fun walk(e: JsonElement, depth: Int) {
                if (depth > 14) return
                when (e) {
                    is JsonObject -> {
                        if (e.containsKey("subject") && e.containsKey("urls")) {
                            val title = e["subject"].s()
                            val link = e["urls"].o()?.get("default").s()
                            val features = e["features"].o()
                            val price = features?.get("/price").o()?.get("values")?.let { it as? JsonArray }?.firstOrNull()?.o()?.let { v -> v["key"].d() ?: v["value"].d() }
                            if (title.isNotEmpty() && link.startsWith("https://") && price != null) {
                                val cond = features?.get("/item_condition").o()?.get("values")?.let { it as? JsonArray }?.firstOrNull()?.o()?.get("value").s()
                                out += Raw("Subito", title, price, null, cond, link)
                            }
                            return
                        }
                        e.values.forEach { walk(it, depth + 1) }
                    }
                    is JsonArray -> e.forEach { walk(it, depth + 1) }
                    else -> {}
                }
            }
            walk(JSON.parseToJsonElement(json), 0)
            return out.distinctBy { it.link }
        }

        fun parseVinted(text: String): List<Raw> {
            val root = JSON.parseToJsonElement(text).o() ?: return emptyList()
            val items = root["items"] as? JsonArray ?: return emptyList()
            return items.mapNotNull { el ->
                val x = el.o() ?: return@mapNotNull null
                fun money(k: String) = x[k].let { v -> v.o()?.get("amount").d() ?: v.d() }
                val price = money("price") ?: return@mapNotNull null
                val total = money("total_item_price") ?: (price + (money("service_fee") ?: 0.0))
                val url = x["url"].s().ifEmpty { "https://www.vinted.it/items/" + x["id"].s() }
                // "prezzo" = quello che paghi senza spedizione (prezzo + commissione di Vinted)
                Raw("Vinted", x["title"].s(), total, null, x["status"].s(), url)
            }
        }

        fun parseAmazon(html: String): List<Raw> {
            val doc = Jsoup.parse(html, "https://www.amazon.it/")
            if (doc.title().contains("captcha", true) || doc.title().contains("robot", true)) throw NetError(503, "Amazon ha chiesto una verifica")
            return doc.select("div[data-component-type=s-search-result]").take(12).mapNotNull { d ->
                val t = d.selectFirst("h2")?.text()?.trim().orEmpty()
                val p = euro(d.selectFirst(".a-price .a-offscreen")?.text())
                val asin = d.attr("data-asin").ifEmpty { Regex("/dp/([A-Z0-9]{10})").find(d.selectFirst("a[href*=/dp/]")?.attr("href").orEmpty())?.groupValues?.get(1).orEmpty() }
                if (t.isEmpty() || p == null || asin.isEmpty()) null else Raw("Amazon", t, p, 0.0, "nuovo", "https://www.amazon.it/dp/$asin", nuovo = true)
            }
        }

        private val EXCLUDE = Regex(
            "(?i)\\b(codice|code|download|digitale|key ?card only|solo custodia|custodia vuota|senza gioco|nfc|carta|carte|poster|amiibo|" +
                "console|lotto|bundle di|cerco|scambio|scambi|ps4|ps5|playstation|xbox|guida|strategy guide|dlc|season pass|pass d'espansione|" +
                "steelbook vuoto|cover|copertina sostitutiva|replica|reproduction)\\b",
        )
        private val STOP = setOf("the", "of", "and", "edition", "nintendo", "switch", "di", "il", "la", "le", "lo", "e", "per", "del", "della")

        /**
         * Il titolo dell'annuncio è lo stesso gioco? Le parole dopo i due punti (il sottotitolo) devono esserci tutte,
         * di quelle prima ne basta metà ("Zelda Tears of the Kingdom" = "The Legend of Zelda: Tears of the Kingdom").
         * Senza due punti servono tutte ("Super Mario Party" non è "Super Mario Odyssey").
         */
        fun relevant(game: String, listing: String): Boolean {
            fun words(s: String) = baseTitle(s).split(" ").filter { it.length >= 2 && it !in STOP }
            val parts = game.split(Regex("[:–—]| - "), limit = 2)
            val have = " " + fold(listing) + " "
            fun count(ws: List<String>) = ws.count { have.contains(" $it ") }
            return if (parts.size == 2) {
                val head = words(parts[0]); val tail = words(parts[1])
                tail.isNotEmpty() && count(tail) == tail.size && count(head) * 2 >= head.size
            } else {
                val all = words(game)
                all.isNotEmpty() && count(all) == all.size
            }
        }

        private fun r2(d: Double) = round(d * 100) / 100

        /** Gli annunci che riguardano davvero questo gioco. */
        fun validi(g: Game, raw: List<Raw>): List<Raw> = raw.filter { r ->
            relevant(g.titolo, r.titolo) && !EXCLUDE.containsMatchIn(r.titolo) && r.prezzo > 3.0 &&
                !(g.piattaforma == "Switch" && Regex("(?i)switch 2|2 edition").containsMatchIn(r.titolo))
        }

        /** Filtri, totale con spedizione, scelta delle 6 migliori e consiglio (stesse regole della versione web). */
        fun evaluate(g: Game, raw: List<Raw>, siti: Map<String, String>, today: String): UsatoResult {
            val ok = validi(g, raw)
            val nuovo = ok.filter { it.nuovo }.minByOrNull { it.prezzo }?.let { Nuovo(it.prezzo, it.sito, it.link) }
            val offerte = ok.filter { !it.nuovo }.map { r ->
                val (sped, stima) = when (r.sito) {
                    "Vinted" -> 3.5 to true
                    "Subito" -> (r.spedizione ?: 6.0) to (r.spedizione == null)
                    "CEX" -> 2.99 to true
                    else -> (r.spedizione ?: 0.0) to (r.spedizione == null)
                }
                val note = buildList {
                    if (Regex("(?i)key[- ]?card").containsMatchIn(r.titolo)) add("Game-Key Card: la cartuccia contiene solo la chiave")
                    if (Regex("(?i)\\b(uk|usa|us|jap|jpn|import|ita? no|spagnol[ao]|tedesc[ao]|ingles[ae])\\b").containsMatchIn(r.titolo)) add("possibile versione estera")
                    if (Regex("(?i)solo cartuccia|senza custodia|no custodia|loose").containsMatchIn(r.titolo)) add("solo cartuccia")
                }.joinToString("; ")
                Offerta(r.sito, r.titolo.take(140), r2(r.prezzo), sped, r2(r.prezzo + sped), stima, r.condizioni.take(60), r.link, note)
            }.sortedBy { it.totale }.distinctBy { it.link }.take(6)
            val best = offerte.firstOrNull()?.totale
            val max = g.wlPrezzo
            val sotto = max != null && ((best != null && best <= max) || (nuovo != null && nuovo.prezzo <= max))
            val consiglio = when {
                best == null && nuovo == null -> "Nessuna offerta trovata adesso: riprovo al prossimo controllo."
                best == null -> "Nessun usato valido; il nuovo costa ${fmt(nuovo!!.prezzo)} su ${nuovo.sito}."
                nuovo != null && (nuovo.prezzo - best < 8 || nuovo.prezzo - best < nuovo.prezzo * 0.15) ->
                    "L'usato costa quasi come il nuovo: conviene il nuovo a ${fmt(nuovo.prezzo)} su ${nuovo.sito}."
                nuovo != null -> "Migliore: ${fmt(best)} su ${offerte[0].sito}, risparmi ${fmt(nuovo.prezzo - best)} rispetto al nuovo."
                else -> "Migliore: ${fmt(best)} su ${offerte[0].sito}" + if (offerte[0].stima) " (spedizione stimata)." else "."
            }
            return UsatoResult(today, g.titolo, g.piattaforma, nuovo, offerte, best, sotto, consiglio, siti)
        }

        fun fmt(d: Double) = String.format(Locale.ITALY, "%.2f €", d)
    }
}

/** Cookie in memoria, solo per la sessione di ricerca (serve a Vinted). */
class MemoryCookies : CookieJar {
    private val store = HashMap<String, MutableList<Cookie>>()
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val l = store.getOrPut(url.host) { ArrayList() }
        cookies.forEach { c -> l.removeAll { it.name == c.name }; l += c }
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> =
        store[url.host].orEmpty().filter { it.expiresAt > System.currentTimeMillis() }
}
