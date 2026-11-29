package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI

/**
 * Una wiki basata su MediaWiki (tutte le wiki Fandom, Wikipedia, e molte wiki indipendenti),
 * letta con la sua API pubblica (api.php). I testi delle wiki sono di solito con licenza CC BY-SA:
 * l'app mostra sempre da dove vengono, con il link alla pagina originale.
 */
class MediaWiki(private val net: Net, val api: String) {

    data class SearchHit(val title: String, val snippet: String)
    data class Page(val title: String, val blocks: List<Block>, val url: String, val sections: List<String>)
    data class Site(val name: String, val mainPage: String, val base: String, val lang: String, val articlePath: String)

    private var site: Site? = null

    private fun call(params: String): JsonObject {
        val url = "$api?format=json&formatversion=2&$params"
        val o = JSON.parseToJsonElement(net.getOrCache(url, HEADERS)) as? JsonObject ?: throw NetError(-1, "risposta non valida")
        (o["error"] as? JsonObject)?.let { throw NetError(-1, (it["info"] as? JsonPrimitive)?.content ?: "errore della wiki") }
        return o
    }

    fun site(): Site {
        site?.let { return it }
        val g = (call("action=query&meta=siteinfo&siprop=general")["query"] as JsonObject)["general"] as JsonObject
        val server = g.s("server").let { if (it.startsWith("//")) "https:$it" else it }
        val s = Site(g.s("sitename"), g.s("mainpage"), server, g.s("lang"), g.s("articlepath").ifEmpty { "/wiki/$1" })
        site = s
        return s
    }

    fun pageUrl(title: String): String {
        val s = site()
        return s.base + s.articlePath.replace("$1", title.replace(' ', '_').let { NintendoEu.enc(it).replace("%2F", "/").replace("%3A", ":") })
    }

    fun search(q: String, limit: Int = 20): List<SearchHit> {
        val o = call("action=query&list=search&srsearch=${NintendoEu.enc(q)}&srlimit=$limit&srprop=snippet&srwhat=text")
        val l = ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty()
        return l.mapNotNull { el ->
            val x = el as? JsonObject ?: return@mapNotNull null
            SearchHit(x.s("title"), org.jsoup.Jsoup.parse(x.s("snippet")).text())
        }
    }

    /** Titoli che iniziano come quello scritto (per i suggerimenti mentre si scrive). */
    fun prefix(q: String, limit: Int = 10): List<String> {
        val o = call("action=query&list=prefixsearch&pssearch=${NintendoEu.enc(q)}&pslimit=$limit")
        return ((o["query"] as? JsonObject)?.get("prefixsearch") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }
    }

    fun page(title: String): Page {
        val o = call("action=parse&page=${NintendoEu.enc(title)}&prop=text|sections|displaytitle&redirects=1&disableeditsection=1&disabletoc=1")
        val p = o["parse"] as? JsonObject ?: throw NetError(-1, "pagina non trovata")
        val t = p.s("title")
        val html = p["text"].let { if (it is JsonObject) it.s("*") else (it as? JsonPrimitive)?.content.orEmpty() }
        val secs = (p["sections"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("line")?.let { l -> org.jsoup.Jsoup.parse(l).text() } }
        return Page(t, WikiHtml.parse(html, site().base), pageUrl(t), secs)
    }

    /** Indirizzo diretto di un file della wiki (es. l'immagine di una mappa). */
    fun fileUrl(name: String, width: Int? = null): String? {
        val n = if (name.contains(':')) name else "File:$name"
        val o = call("action=query&titles=${NintendoEu.enc(n)}&prop=imageinfo&iiprop=url|size" + (width?.let { "&iiurlwidth=$it" } ?: ""))
        val page = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return info.s("thumburl").ifEmpty { info.s("url") }.ifEmpty { null }
    }

    data class WikiImage(val title: String, val thumb: String, val url: String, val width: Int, val height: Int)

    /**
     * Immagini di mappe caricate sulla wiki (molte wiki senza mappe interattive hanno le mappe delle zone come immagini):
     * si usano come base per una mappa personale.
     */
    fun mapImages(extra: String = ""): List<WikiImage> {
        val q = "map OR mappa OR karte OR carte OR mapa" + if (extra.isNotBlank()) " $extra" else ""
        val o = call("action=query&generator=search&gsrnamespace=6&gsrlimit=50&gsrsearch=${NintendoEu.enc(q)}&prop=imageinfo&iiprop=url|size|mime&iiurlwidth=360")
        return parseImages(o)
    }

    /** Mappe interattive di Fandom (spazio dei nomi "Map"). */
    fun maps(): List<String> {
        val nsO = call("action=query&meta=siteinfo&siprop=namespaces")
        val nss = ((nsO["query"] as? JsonObject)?.get("namespaces") as? JsonObject) ?: return emptyList()
        val ns = nss.values.mapNotNull { it as? JsonObject }.firstOrNull { n ->
            n.s("canonical").equals("Map", true) || n.s("name").equals("Map", true) || n.s("name").equals("Mappa", true)
        }?.get("id")?.let { (it as? JsonPrimitive)?.intOrNull } ?: return emptyList()
        val o = call("action=query&list=allpages&apnamespace=$ns&aplimit=100")
        return ((o["query"] as? JsonObject)?.get("allpages") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }
    }

    fun map(title: String): InteractiveMap {
        val o = call("action=query&prop=revisions&rvprop=content&rvslots=main&titles=${NintendoEu.enc(title)}")
        val page = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: throw NetError(-1, "mappa non trovata")
        val rev = (page["revisions"] as? JsonArray)?.firstOrNull() as? JsonObject ?: throw NetError(-1, "mappa vuota")
        val content = ((rev["slots"] as? JsonObject)?.get("main") as? JsonObject)?.s("content") ?: rev.s("content")
        val m = InteractiveMap.parse(title, content)
        return m.copy(imageUrl = fileUrl(m.imageName, 3000) ?: throw NetError(-1, "immagine della mappa non trovata"))
    }

    companion object {
        val HEADERS = mapOf("Api-User-Agent" to "IlMioBacklog/0.1 (app Android)")

        fun parseImages(o: JsonObject): List<WikiImage> {
            val pages = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            return pages.sortedBy { (it["index"] as? JsonPrimitive)?.intOrNull ?: 999 }.mapNotNull { p ->
                val info = (p["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@mapNotNull null
                val mime = info.s("mime")
                val w = (info["width"] as? JsonPrimitive)?.intOrNull ?: 0
                val h = (info["height"] as? JsonPrimitive)?.intOrNull ?: 0
                // solo immagini vere e abbastanza grandi da servire come mappa (niente icone né animazioni)
                if (!(mime == "image/png" || mime == "image/jpeg" || mime == "image/webp") || maxOf(w, h) < 500) return@mapNotNull null
                WikiImage(p.s("title").substringAfter(':'), info.s("thumburl").ifEmpty { info.s("url") }, info.s("url"), w, h)
            }
        }
        private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

        fun fandom(id: String): String {
            // "hollowknight" -> https://hollowknight.fandom.com/api.php; "zelda/it" o "it.zelda" -> wiki in italiano
            val parts = id.trim().split('/', limit = 2)
            val (wiki, lang) = if (parts.size == 2) parts[0] to parts[1] else id.split('.').let { if (it.size == 2 && it[0].length <= 3) it[1] to it[0] else id to "" }
            return "https://$wiki.fandom.com" + (if (lang.isNotEmpty() && lang != "en") "/$lang" else "") + "/api.php"
        }

        /** Da un indirizzo qualsiasi di una wiki (pagina o pagina principale) agli indirizzi possibili di api.php. */
        fun apiCandidates(url: String): List<String> {
            val u = runCatching { URI(url.trim().let { if (it.startsWith("http")) it else "https://$it" }) }.getOrNull() ?: return emptyList()
            val origin = "${u.scheme}://${u.host}"
            val path = u.path.orEmpty()
            val lang = Regex("^/([a-z]{2,3}(?:-[a-z]+)?)/").find("$path/")?.groupValues?.get(1)?.takeIf { u.host.endsWith("fandom.com") }
            return buildList {
                if (path.endsWith("api.php")) add(origin + path)
                if (lang != null) add("$origin/$lang/api.php")
                add("$origin/api.php"); add("$origin/w/api.php")
            }.distinct()
        }

        /** Trova l'api.php funzionante tra i candidati. */
        fun discover(net: Net, url: String): MediaWiki? {
            for (a in apiCandidates(url)) {
                val w = MediaWiki(net, a)
                if (runCatching { w.site() }.isSuccess) return w
            }
            return null
        }
    }
}

/** Mappa interattiva di Fandom: immagine di sfondo, categorie e segnaposti. */
@Serializable
data class InteractiveMap(
    val title: String,
    val imageName: String,
    val imageUrl: String = "",
    /** limiti delle coordinate dei segnaposti: [x0, y0, x1, y1] */
    val bounds: List<Double>,
    val categories: List<Category>,
    val markers: List<Marker>,
) {
    @Serializable data class Category(val id: String, val name: String, val color: String)
    @Serializable data class Marker(
        val id: String, val category: String, val x: Double, val y: Double, val title: String,
        val description: String = "", val link: String = "", val image: String = "",
    )

    /** Posizione del segnaposto da 0 a 1 sull'immagine (0,0 = in alto a sinistra). */
    fun fx(m: Marker) = ((m.x - bounds[0]) / (bounds[2] - bounds[0])).coerceIn(0.0, 1.0)
    fun fy(m: Marker) = ((m.y - bounds[1]) / (bounds[3] - bounds[1])).coerceIn(0.0, 1.0)

    companion object {
        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
        private fun JsonElement?.d(): Double? = (this as? JsonPrimitive)?.doubleOrNull

        fun parse(title: String, json: String): InteractiveMap {
            val o = JSON.parseToJsonElement(json) as JsonObject
            val order = o["coordinateOrder"].s().ifEmpty { "yx" }.lowercase()
            val bottomLeft = o["origin"].s().lowercase() == "bottom-left"
            fun xy(a: JsonArray?): Pair<Double, Double>? {
                if (a == null) return null
                val p0 = a.getOrNull(0).d() ?: return null; val p1 = a.getOrNull(1).d() ?: return null
                return if (order == "xy") p0 to p1 else p1 to p0
            }
            val b = (o["mapBounds"] as? JsonArray)?.mapNotNull { xy(it as? JsonArray) }
            var (x0, y0) = b?.getOrNull(0) ?: (0.0 to 0.0)
            var (x1, y1) = b?.getOrNull(1) ?: (100.0 to 100.0)
            if (x1 < x0) { val t = x0; x0 = x1; x1 = t }
            if (y1 < y0) { val t = y0; y0 = y1; y1 = t }
            val cats = (o["categories"] as? JsonArray).orEmpty().mapNotNull { el ->
                val c = el as? JsonObject ?: return@mapNotNull null
                Category(c["listId"].s().ifEmpty { c["id"].s() }, c["name"].s().ifEmpty { "Altro" }, c["color"].s().ifEmpty { "#e3a008" })
            }
            val markers = (o["markers"] as? JsonArray).orEmpty().mapIndexedNotNull { i, el ->
                val m = el as? JsonObject ?: return@mapIndexedNotNull null
                val (x, yRaw) = xy(m["position"] as? JsonArray) ?: return@mapIndexedNotNull null
                // con l'origine in basso a sinistra la y cresce verso l'alto: la si ribalta
                val y = if (bottomLeft) y1 - (yRaw - y0) else yRaw
                val pop = m["popup"] as? JsonObject
                val link = (pop?.get("link") as? JsonObject)?.get("url").s()
                Marker(
                    id = m["id"].s().ifEmpty { "m$i" }, category = m["categoryId"].s(), x = x, y = y,
                    title = pop?.get("title").s().ifEmpty { m["title"].s() }.ifEmpty { "Segnaposto" },
                    description = org.jsoup.Jsoup.parse(pop?.get("description").s()).text(),
                    link = link, image = pop?.get("image").s(),
                )
            }
            return InteractiveMap(title.substringAfter(':'), o["mapImage"].s(), "", listOf(x0, y0, x1, y1), cats, markers)
        }
    }
}
