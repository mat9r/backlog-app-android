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
    @Serializable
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

    data class Member(val title: String, val thumb: String?, val isCategory: Boolean)

    /** Categorie della wiki con almeno [min] pagine (fino a [pages] blocchi da 500). -> (nome senza "Category:", pagine) */
    fun categories(min: Int = 3, pages: Int = 4): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var cont: String? = null
        var n = 0
        do {
            val o = call("action=query&list=allcategories&acprop=size&aclimit=500&acmin=$min" + (cont?.let { "&accontinue=" + NintendoEu.enc(it) } ?: ""))
            ((o["query"] as? JsonObject)?.get("allcategories") as? JsonArray).orEmpty().forEach { el ->
                val c = el as? JsonObject ?: return@forEach
                val name = c.s("category").ifEmpty { c.s("*") }
                val size = (c["pages"] as? JsonPrimitive)?.intOrNull ?: (c["size"] as? JsonPrimitive)?.intOrNull ?: 0
                if (name.isNotEmpty()) out += name to size
            }
            cont = ((o["continue"] as? JsonObject)?.get("accontinue") as? JsonPrimitive)?.content
            n++
        } while (cont != null && n < pages)
        return out
    }

    /** Pagine e sottocategorie di una categoria, con le miniature. -> (voci, segnalibro per continuare o null) */
    fun categoryMembers(category: String, cont: String? = null): Pair<List<Member>, String?> {
        val cat = if (category.startsWith("Category:", true)) category else "Category:$category"
        val o = call(
            "action=query&generator=categorymembers&gcmtitle=${NintendoEu.enc(cat)}&gcmlimit=200&gcmtype=page|subcat&gcmsort=sortkey" +
                "&prop=pageimages&piprop=thumbnail&pithumbsize=200" + (cont?.let { "&gcmcontinue=" + NintendoEu.enc(it) } ?: ""),
        )
        val pages = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val members = pages.map { p ->
            val ns = (p["ns"] as? JsonPrimitive)?.intOrNull ?: 0
            val t = p.s("title")
            Member(if (ns == 14) t.substringAfter(':') else t, (p["thumbnail"] as? JsonObject)?.s("source")?.ifEmpty { null }, ns == 14)
        }.sortedWith(compareBy({ !it.isCategory }, { it.title.lowercase() }))
        val next = ((o["continue"] as? JsonObject)?.get("gcmcontinue") as? JsonPrimitive)?.content
        return members to next
    }

    /** Anteprima di una pagina: primo paragrafo e prima immagine (per l'anteprima dei link). */
    fun summary(title: String): Triple<String, String, String?> {
        val o = call("action=parse&page=${NintendoEu.enc(title)}&prop=text&section=0&redirects=1&disableeditsection=1&disabletoc=1")
        val p = o["parse"] as? JsonObject ?: throw NetError(-1, "pagina non trovata")
        val html = p["text"].let { if (it is JsonObject) it.s("*") else (it as? JsonPrimitive)?.content.orEmpty() }
        val blocks = WikiHtml.parse(html, site().base)
        val para = blocks.filterIsInstance<Block.Para>().firstOrNull { it.rich.text.length > 40 }?.rich?.text
            ?: blocks.filterIsInstance<Block.Para>().firstOrNull()?.rich?.text.orEmpty()
        return Triple(p.s("title").ifEmpty { title }, para.take(700), blocks.imageUrls().firstOrNull())
    }

    /** Numero di pagine di contenuto della wiki (per stimare il download completo). */
    fun articleCount(): Int {
        val o = call("action=query&meta=siteinfo&siprop=statistics")
        val st = (o["query"] as? JsonObject)?.get("statistics") as? JsonObject
        return (st?.get("articles") as? JsonPrimitive)?.intOrNull ?: 0
    }

    /** Un blocco di titoli di tutte le pagine (senza i redirect). -> (titoli, segnalibro per il blocco successivo o null) */
    fun allPages(cont: String?): Pair<List<String>, String?> {
        val o = call("action=query&list=allpages&apnamespace=0&apfilterredir=nonredirects&aplimit=500" + (cont?.let { "&apcontinue=" + NintendoEu.enc(it) } ?: ""))
        val titles = ((o["query"] as? JsonObject)?.get("allpages") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }
        val next = ((o["continue"] as? JsonObject)?.get("apcontinue") as? JsonPrimitive)?.content
        return titles to next
    }

    /** Titoli delle pagine che parlano di qualcosa (es. un gioco su una wiki di serie). -> (titoli, offset successivo o null) */
    fun searchTitles(q: String, offset: Int): Pair<List<String>, Int?> {
        val o = call("action=query&list=search&srsearch=${NintendoEu.enc(q)}&srlimit=500&srnamespace=0&srprop=&sroffset=$offset")
        val titles = ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }
        val next = ((o["continue"] as? JsonObject)?.get("sroffset") as? JsonPrimitive)?.intOrNull
        return titles to next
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
    /**
     * Mappe interattive della wiki: quelle di Fandom (spazio dei nomi "Map") e quelle fatte con l'estensione
     * DataMaps (usata su wiki.gg e altre wiki). Si escludono i "mixin" e le pagine di servizio delle mappe.
     */
    fun maps(): List<String> {
        val out = LinkedHashSet<String>()
        runCatching {
            val nsO = call("action=query&meta=siteinfo&siprop=namespaces")
            val nss = ((nsO["query"] as? JsonObject)?.get("namespaces") as? JsonObject)
            val ns = nss?.values?.mapNotNull { it as? JsonObject }?.firstOrNull { n ->
                n.s("canonical").equals("Map", true) || n.s("name").equals("Map", true) || n.s("name").equals("Mappa", true)
            }?.get("id")?.let { (it as? JsonPrimitive)?.intOrNull }
            if (ns != null) {
                val o = call("action=query&list=allpages&apnamespace=$ns&aplimit=200&apfilterredir=nonredirects")
                ((o["query"] as? JsonObject)?.get("allpages") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }.forEach { out += it }
            }
        }
        // DataMaps può stare in altri spazi dei nomi: la ricerca per modello di contenuto le trova tutte
        runCatching {
            val o = call("action=query&list=search&srsearch=${NintendoEu.enc("contentmodel:datamap")}&srnamespace=*&srlimit=100&srprop=")
            ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.s("title") }.forEach { out += it }
        }
        return out.filter { !isServicePage(it) }
    }

    private fun content(title: String): String {
        val o = call("action=query&prop=revisions&rvprop=content&rvslots=main&redirects=1&titles=${NintendoEu.enc(title)}")
        val page = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: throw NetError(-1, "mappa non trovata")
        val rev = (page["revisions"] as? JsonArray)?.firstOrNull() as? JsonObject ?: throw NetError(-1, "mappa vuota")
        return ((rev["slots"] as? JsonObject)?.get("main") as? JsonObject)?.s("content") ?: rev.s("content")
    }

    fun map(title: String): InteractiveMap {
        val raw = content(title)
        val m = if (InteractiveMap.isDataMap(raw)) {
            // i "mixin" sono pagine con definizioni condivise (gruppi, sfondi) che la mappa richiama
            val mixins = InteractiveMap.mixins(raw).take(6).mapNotNull { mx -> runCatching { content(mx) }.getOrNull() }
            InteractiveMap.parseDataMap(title, raw, mixins)
        } else InteractiveMap.parse(title, raw)
        return m.copy(imageUrl = fileUrl(m.imageName, 3000) ?: throw NetError(-1, "immagine della mappa non trovata"))
    }

    companion object {
        val HEADERS = mapOf("Api-User-Agent" to "IlMioBacklog/0.1 (app Android)")

        fun isServicePage(t: String) = Regex("(?i)mixin|/doc$|legend|template|sandbox|/test").containsMatchIn(t)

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
            val tried = HashSet<String>()
            for (a in apiCandidates(url)) {
                tried += a
                val w = MediaWiki(net, a)
                if (runCatching { w.site() }.isSuccess) return w
            }
            // ogni pagina MediaWiki dice dove sta la sua API (link "EditURI" o configurazione wgScriptPath)
            val page = runCatching { net.get(url.trim().let { if (it.startsWith("http")) it else "https://$it" }) }.getOrNull() ?: return null
            for (a in apiFromHtml(page, url)) {
                if (!tried.add(a)) continue
                val w = MediaWiki(net, a)
                if (runCatching { w.site() }.isSuccess) return w
            }
            return null
        }

        /** Indirizzi dell'API scritti nell'HTML di una pagina MediaWiki. */
        fun apiFromHtml(html: String, pageUrl: String): List<String> {
            val origin = runCatching { java.net.URI(pageUrl.trim().let { if (it.startsWith("http")) it else "https://$it" }).let { "${it.scheme}://${it.host}" } }.getOrDefault("")
            val out = ArrayList<String>()
            Regex("<link[^>]+rel=\"EditURI\"[^>]*href=\"([^\"]+)\"").find(html)?.groupValues?.get(1)?.let { h ->
                val clean = h.replace("&amp;", "&").substringBefore('?')
                out += when { clean.startsWith("//") -> "https:$clean"; clean.startsWith("/") -> origin + clean; else -> clean }
            }
            Regex("\"wgScriptPath\":\"([^\"]*)\"").find(html)?.groupValues?.get(1)?.let { sp -> out += origin + sp.replace("\\/", "/") + "/api.php" }
            if (html.contains("content=\"MediaWiki", ignoreCase = true)) { out += "$origin/w/api.php"; out += "$origin/api.php" }
            return out.filter { it.startsWith("http") }.distinct()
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

        fun isDataMap(json: String): Boolean = runCatching {
            val o: JsonObject = JSON.parseToJsonElement(json).let { it as JsonObject }
            val fandom = o.containsKey("mapImage")
            !fandom && (o["markers"] is JsonObject || o.containsKey("groups") || o.containsKey("crs") || o.containsKey("backgrounds") || o.containsKey("mixins"))
        }.getOrDefault(false)

        fun mixins(json: String): List<String> = runCatching {
            ((JSON.parseToJsonElement(json) as JsonObject)["mixins"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }
        }.getOrDefault(emptyList())

        /**
         * Formato DataMaps (wiki.gg e altre): "crs" = [[y0, x0], [y1, x1]] (angolo in alto a sinistra e in basso a destra,
         * anche invertiti), sfondo in "image" o "backgrounds", gruppi in "groups" e segnaposti in "markers",
         * raggruppati per chiave "gruppo categoria…", con coordinate "y"/"x" (o "lat"/"lon").
         */
        fun parseDataMap(title: String, json: String, mixins: List<String> = emptyList()): InteractiveMap {
            val parts = mixins.mapNotNull { runCatching { JSON.parseToJsonElement(it) as JsonObject }.getOrNull() } + (JSON.parseToJsonElement(json) as JsonObject)
            fun last(k: String): JsonElement? = parts.asReversed().firstNotNullOfOrNull { it[k]?.takeIf { v -> v !is JsonNull } }
            // sfondo
            val bg = last("image").s().ifEmpty {
                ((last("backgrounds") as? JsonArray)?.firstOrNull() as? JsonObject)?.get("image").s()
            }
            // sistema di coordinate (predefinito 0..100)
            val crs = (last("crs") as? JsonArray)?.mapNotNull { p -> (p as? JsonArray)?.let { it.getOrNull(0).d() to it.getOrNull(1).d() } }
            val y0 = crs?.getOrNull(0)?.first ?: 0.0; val x0 = crs?.getOrNull(0)?.second ?: 0.0
            val y1 = crs?.getOrNull(1)?.first ?: 100.0; val x1 = crs?.getOrNull(1)?.second ?: 100.0
            // gruppi (= categorie dei segnaposti)
            val cats = LinkedHashMap<String, Category>()
            for (p in parts) (p["groups"] as? JsonObject)?.forEach { (id, g) ->
                val o = g as? JsonObject ?: return@forEach
                cats[id] = Category(id, o["name"].s().ifEmpty { id }, o["fillColor"].s().ifEmpty { o["pinColor"].s() }.ifEmpty { o["borderColor"].s() }.ifEmpty { "#e3a008" })
            }
            val markers = ArrayList<Marker>()
            for (p in parts) (p["markers"] as? JsonObject)?.forEach { (key, list) ->
                val group = key.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                (list as? JsonArray)?.forEachIndexed { i, el ->
                    val m = el as? JsonObject ?: return@forEachIndexed
                    val y = m["y"].d() ?: m["lat"].d() ?: (m["pos"] as? JsonArray)?.getOrNull(0).d() ?: return@forEachIndexed
                    val x = m["x"].d() ?: m["lon"].d() ?: (m["pos"] as? JsonArray)?.getOrNull(1).d() ?: return@forEachIndexed
                    if (group !in cats) cats[group] = Category(group, group, "#e3a008")
                    val desc = when (val d = m["description"]) { is JsonArray -> d.joinToString("\n") { it.s() }; else -> d.s() }
                    markers += Marker(
                        id = m["id"].s().ifEmpty { "$group-$i" }, category = group, x = x, y = y,
                        title = m["name"].s().ifEmpty { m["label"].s() }.ifEmpty { cats[group]?.name ?: "Segnaposto" },
                        description = org.jsoup.Jsoup.parse(desc.replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)]]"), "$1")).text(),
                        link = m["article"].s().ifEmpty { m["link"].s() }, image = m["image"].s(),
                    )
                }
            }
            if (bg.isEmpty()) throw NetError(-1, "mappa senza immagine di sfondo")
            return InteractiveMap(title.substringAfterLast(':').substringAfterLast('/'), bg, "", listOf(x0, y0, x1, y1), cats.values.toList(), markers)
        }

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
