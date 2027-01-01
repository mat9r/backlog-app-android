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
        return Page(t, WikiHtml.parse(html, site().base, site().articlePath), pageUrl(t), secs)
    }

    /** Titolo vero e HTML di una pagina. */
    fun html(title: String): Pair<String, String> {
        val p = call("action=parse&page=${NintendoEu.enc(title)}&prop=text&redirects=1&disableeditsection=1&disabletoc=1")["parse"] as? JsonObject ?: throw NetError(-1, "pagina non trovata")
        return p.s("title") to p["text"].let { if (it is JsonObject) it.s("*") else (it as? JsonPrimitive)?.content.orEmpty() }
    }

    /** I menu del sito, scritti dagli autori della wiki. */
    fun menus(): List<String> = contents(listOf("MediaWiki:Wiki-navigation", "MediaWiki:Sidebar")).toSortedMap(reverseOrder()).values.toList()

    /** Le voci di un elenco con le miniature, nell'ordine dato; quelle che non esistono si saltano. */
    fun members(entries: List<WikiIndex.Entry>): List<Member> {
        val out = LinkedHashMap<String, Member>()
        for (chunk in entries.map { if (it.category) "Category:" + it.target else it.target.substringBefore('#').trim() }.filter { it.isNotEmpty() && '|' !in it }.distinct().chunked(50)) {
            val q = call("action=query&redirects=1&prop=pageimages&piprop=thumbnail&pithumbsize=200&pilimit=50&titles=" + NintendoEu.enc(chunk.joinToString("|")))["query"] as? JsonObject ?: continue
            val to = HashMap<String, String>()
            for (k in listOf("normalized", "redirects")) (q[k] as? JsonArray)?.forEach { e -> (e as? JsonObject)?.let { to[it.s("from")] = it.s("to") } }
            val pages = (q["pages"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.filter { !it.containsKey("missing") && !it.containsKey("invalid") }.associateBy { it.s("title") }
            for (t in chunk) {
                val real = to[t]?.let { to[it] ?: it } ?: t
                val p = pages[real] ?: continue
                val cat = (p["ns"] as? JsonPrimitive)?.intOrNull == 14
                out.putIfAbsent(real, Member(if (cat) real.substringAfter(':') else real, (p["thumbnail"] as? JsonObject)?.s("source")?.ifEmpty { null }, cat))
            }
        }
        return out.values.toList()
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
                val size = (c["size"] as? JsonPrimitive)?.intOrNull ?: (c["pages"] as? JsonPrimitive)?.intOrNull ?: 0
                if (name.isNotEmpty()) out += name to size
            }
            cont = ((o["continue"] as? JsonObject)?.get("accontinue") as? JsonPrimitive)?.content
            n++
        } while (cont != null && n < pages)
        return out
    }

    /** Categorie che iniziano con [prefix] (es. "MH" per "MHST3 Monsters"). */
    fun categoriesWithPrefix(prefix: String, pages: Int = 4): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var cont: String? = null; var n = 0
        do {
            val o = call("action=query&list=allcategories&acprop=size&aclimit=500&acmin=1&acprefix=${NintendoEu.enc(prefix)}" + (cont?.let { "&accontinue=" + NintendoEu.enc(it) } ?: ""))
            ((o["query"] as? JsonObject)?.get("allcategories") as? JsonArray).orEmpty().forEach { el ->
                val c = el as? JsonObject ?: return@forEach
                val name = c.s("category").ifEmpty { c.s("*") }
                // "size" conta anche le sottocategorie (alcune categorie contengono solo quelle)
                if (name.isNotEmpty()) out += name to ((c["size"] as? JsonPrimitive)?.intOrNull ?: (c["pages"] as? JsonPrimitive)?.intOrNull ?: 0)
            }
            cont = ((o["continue"] as? JsonObject)?.get("accontinue") as? JsonPrimitive)?.content
            n++
        } while (cont != null && n < pages)
        return out
    }

    /**
     * Categorie che nominano il gioco ("Bosses in Tears of the Kingdom", "MHST3 Monsters"): sulle wiki di serie
     * sono tantissime e l'elenco completo spesso non arriva fin lì, quindi si cercano per nome.
     */
    fun searchCategories(query: String, limit: Int = 100): List<Pair<String, Int>> {
        val q = query.trim().ifEmpty { return emptyList() }
        val o = call("action=query&generator=search&gsrnamespace=14&gsrlimit=$limit&gsrsearch=${NintendoEu.enc(q)}&prop=categoryinfo")
        val pages = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return pages.mapNotNull { p ->
            val name = p.s("title").substringAfter(':').ifEmpty { return@mapNotNull null }
            val ci = p["categoryinfo"] as? JsonObject
            name to ((ci?.get("size") as? JsonPrimitive)?.intOrNull ?: (ci?.get("pages") as? JsonPrimitive)?.intOrNull ?: 0)
        }
    }

    /** Quante pagine hanno le categorie con questi nomi (al massimo 50); quelle inesistenti o vuote non tornano. */
    fun categorySizes(names: List<String>): List<Pair<String, Int>> {
        val o = call("action=query&prop=categoryinfo&titles=" + NintendoEu.enc(names.take(50).joinToString("|") { "Category:$it" }))
        return ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { el ->
            val p = el as? JsonObject ?: return@mapNotNull null
            val size = ((p["categoryinfo"] as? JsonObject)?.get("size") as? JsonPrimitive)?.intOrNull ?: 0
            if (size == 0) null else p.s("title").substringAfter(':') to size
        }
    }

    /** Categorie di più pagine insieme: titolo chiesto -> nomi delle categorie (solo per le pagine esistenti). */
    /** [resolved], se c'è, riceve anche il titolo vero di ogni pagina (dopo i redirect). */
    fun categoriesOf(titles: List<String>, visibleOnly: Boolean = false, resolved: MutableMap<String, String>? = null): Map<String, List<String>> {
        val out = HashMap<String, MutableList<String>>()
        for (chunk in titles.map { it.replace('_', ' ').trim() }.filter { it.isNotEmpty() && '|' !in it }.distinct().chunked(50)) {
            var cont = ""
            var n = 0
            do {
                val o = call("action=query&redirects=1&prop=categories&cllimit=500${if (visibleOnly) "&clshow=!hidden" else ""}&titles=" + NintendoEu.enc(chunk.joinToString("|")) + cont)
                val q = o["query"] as? JsonObject
                val back = HashMap<String, MutableList<String>>()
                for (k in listOf("normalized", "redirects")) (q?.get(k) as? JsonArray)?.forEach { e -> (e as? JsonObject)?.let { back.getOrPut(it.s("to")) { ArrayList() } += it.s("from") } }
                (q?.get("pages") as? JsonArray).orEmpty().forEach { el ->
                    val p = el as? JsonObject ?: return@forEach
                    if (p.containsKey("missing")) return@forEach
                    val cats = (p["categories"] as? JsonArray).orEmpty().mapNotNull { c -> (c as? JsonObject)?.s("title")?.substringAfter(':') }
                    val t = p.s("title"); val froms = back[t].orEmpty()
                    for (k in listOf(t) + froms + froms.flatMap { back[it].orEmpty() }) { out.getOrPut(k) { ArrayList() } += cats; resolved?.put(k, t) }
                }
                cont = ((o["continue"] as? JsonObject)?.get("clcontinue") as? JsonPrimitive)?.content?.let { "&clcontinue=" + NintendoEu.enc(it) }.orEmpty()
                n++
            } while (cont.isNotEmpty() && n < 4)
        }
        return out
    }

    /** Come si chiama questa pagina nella wiki di un'altra lingua ("en"); null se non c'è il collegamento. */
    fun altraLingua(title: String, lang: String): String? {
        val o = call("action=query&redirects=1&prop=langlinks&lllang=$lang&lllimit=1&titles=" + NintendoEu.enc(title))
        val p = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val l = (p["langlinks"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return l.s("title").ifEmpty { l.s("*") }.ifEmpty { null }
    }

    /** Testo di più pagine insieme: titolo -> contenuto. Quelle troppo grandi arrivano nelle risposte successive. */
    fun contents(titles: List<String>): Map<String, String> {
        val out = HashMap<String, String>()
        for (chunk in titles.chunked(25)) {
            var cont = ""
            var n = 0
            do {
                val o = call("action=query&prop=revisions&rvprop=content&rvslots=main&titles=" + NintendoEu.enc(chunk.joinToString("|")) + cont)
                ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().forEach { el ->
                    val p = el as? JsonObject ?: return@forEach
                    val rev = (p["revisions"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@forEach
                    out[p.s("title")] = ((rev["slots"] as? JsonObject)?.get("main") as? JsonObject)?.s("content") ?: rev.s("content")
                }
                cont = ((o["continue"] as? JsonObject)?.get("rvcontinue") as? JsonPrimitive)?.content?.let { "&rvcontinue=" + NintendoEu.enc(it) }.orEmpty()
                n++
            } while (cont.isNotEmpty() && n < 8)
        }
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
        val blocks = WikiHtml.parse(html, site().base, site().articlePath)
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

    /**
     * La pagina del gioco su questa wiki, se c'è: titolo identico (anche tramite redirect) oppure molto simile
     * tra i risultati della ricerca. È la prova che la wiki parla davvero del gioco.
     */
    fun gamePage(titles: List<String>): String? {
        val asked = titles.flatMap { t -> listOf(t, "$t (game)", "$t (video game)") }.map { it.replace(Regex("[|\\[\\]{}<>#]"), " ").trim() }.filter { it.isNotEmpty() }.distinct().take(20)
        if (asked.isEmpty()) return null
        val o = call("action=query&redirects=1&titles=${NintendoEu.enc(asked.joinToString("|"))}")
        ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            .firstOrNull { !it.containsKey("missing") && !it.containsKey("invalid") && (it["ns"] as? JsonPrimitive)?.intOrNull == 0 }?.let { return it.s("title") }
        for (t in titles.take(3)) {
            runCatching { search(t, 8) }.getOrDefault(emptyList())
                .firstOrNull { h -> titleSimilarity(h.title.substringBefore(" ("), t) >= 0.85 }?.let { return it.title }
        }
        return null
    }

    /** Quali di questi titoli (al massimo 50) sono pagine della wiki, scritti come nella richiesta. Le maiuscole non contano. */
    fun existing(titles: List<String>): List<String> {
        // le mappe a volte scrivono il titolo tutto maiuscolo: si prova anche con le sole iniziali
        val forms = titles.flatMap { t -> listOf(t, t.split(" ").joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }).distinct().map { f -> f to t } }
        return forms.chunked(50).flatMap { part ->
            val o = call("action=query&titles=${NintendoEu.enc(part.joinToString("|") { it.first.replace(Regex("[|\\[\\]{}<>#]"), " ") })}")
            val found = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                .filter { !it.containsKey("missing") && !it.containsKey("invalid") }.mapNotNull { it.s("title") }.map { fold(it) }.toSet()
            part.filter { fold(it.first) in found }.map { it.second }
        }.distinct()
    }

    /**
     * Una pagina che nomina il gioco nel titolo, anche fuori dallo spazio principale: alcune wiki tengono il seguito in
     * una sezione a parte ("Slay the Spire 2:Cards"). Si preferisce il titolo più corto.
     */
    fun pageNaming(title: String): String? {
        val q = title.replace(Regex("[|\\[\\]{}<>#\":]"), " ").trim()
        val o = call("action=query&list=search&srnamespace=*&srlimit=50&srprop=&srsearch=" + NintendoEu.enc("intitle:\"$q\""))
        return ((o["query"] as? JsonObject)?.get("search") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            // solo contenuti: niente file, modelli, utenti e discussioni
            .filter { (it["ns"] as? JsonPrimitive)?.intOrNull.let { ns -> ns == 0 || ns != null && ns >= 100 && ns % 2 == 0 } }
            .mapNotNull { it.s("title") }.filter { fold(it).startsWith(fold(q)) && !isServicePage(it) && !it.startsWith("Map:") && !it.contains('/') }
            .minByOrNull { it.length }
    }

    /** Titolo vero di una pagina (seguendo i redirect) oppure null se non esiste. */
    fun resolve(title: String): String? {
        val o = call("action=query&redirects=1&titles=${NintendoEu.enc(title.replace(Regex("[|\\[\\]{}<>#]"), " "))}")
        val p = ((o["query"] as? JsonObject)?.get("pages") as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        return if (p.containsKey("missing") || p.containsKey("invalid")) null else p.s("title")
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
            // i "mixin"/"include" sono pagine con definizioni condivise (gruppi, sfondi, segnaposti) che la mappa richiama
            val mixins = InteractiveMap.mixins(raw).take(12).mapNotNull { mx -> runCatching { content(mx) }.getOrNull() }
            InteractiveMap.parseDataMap(title, raw, mixins)
        } else InteractiveMap.parse(title, raw)
        // le immagini di tutti gli sfondi in una sola richiesta (2560 px è il massimo che Fandom e wiki.gg rimpiccioliscono)
        val names = (listOf(m.imageName) + m.backgrounds.map { it.imageName }).distinct()
        val urls = fileUrls(names, 2560)
        val main = urls[m.imageName] ?: throw NetError(-1, "immagine della mappa non trovata")
        return m.copy(imageUrl = main, backgrounds = m.backgrounds.map { it.copy(imageUrl = urls[it.imageName].orEmpty()) }.filter { it.imageUrl.isNotEmpty() })
    }

    /** Indirizzi di più immagini insieme: nome del file -> indirizzo (ridotto a [width] se più grande). */
    fun fileUrls(names: List<String>, width: Int): Map<String, String> {
        val out = HashMap<String, String>()
        for (chunk in names.chunked(40)) {
            val titles = chunk.map { if (it.contains(':')) it else "File:$it" }
            val o = call("action=query&titles=${NintendoEu.enc(titles.joinToString("|"))}&prop=imageinfo&iiprop=url|size&iiurlwidth=$width")
            val q = o["query"] as? JsonObject ?: continue
            // MediaWiki riscrive i titoli ("_" -> spazio, maiuscola iniziale): si risale al nome chiesto
            val back = HashMap<String, String>()
            (q["normalized"] as? JsonArray)?.forEach { n -> (n as? JsonObject)?.let { back[it.s("to")] = it.s("from") } }
            ((q["pages"] as? JsonArray)).orEmpty().forEach { pg ->
                val page = pg as? JsonObject ?: return@forEach
                val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@forEach
                val asked = back[page.s("title")] ?: page.s("title")
                val name = chunk.firstOrNull { c -> asked == c || asked == "File:$c" || asked.substringAfter(':') == c } ?: asked.substringAfter(':')
                out[name] = info.s("thumburl").ifEmpty { info.s("url") }
            }
        }
        return out
    }

    companion object {
        val HEADERS = mapOf("Api-User-Agent" to WIKI_UA, "User-Agent" to WIKI_UA)

        fun isServicePage(t: String) = Regex("(?i)mixin|(^|:)(my|test|meu|new|example) ?(map|mapa)$|\\btest map$|(^|:)test ?\\d+$|/doc$|legend|template|sandbox|/test|(^|[:/])fragments?/|preset|/include").containsMatchIn(t)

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
                val r = runCatching { w.site() }
                if (r.isSuccess) return w
                // il sito non risponde proprio: inutile provare gli altri indirizzi
                (r.exceptionOrNull() as? NetError)?.let { if (it.code == 0 || it.code >= 520) return null }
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

/**
 * Mappa interattiva (Fandom o DataMaps di wiki.gg): immagine di sfondo, categorie e segnaposti.
 * Le coordinate sono già "normalizzate": la y cresce verso il basso e [bounds] = [x0, y0, x1, y1] è il riquadro
 * coperto dall'immagine di sfondo attuale.
 */
@Serializable
data class InteractiveMap(
    val title: String,
    val imageName: String,
    val imageUrl: String = "",
    /** riquadro dell'immagine nelle coordinate dei segnaposti: [x0, y0, x1, y1] */
    val bounds: List<Double>,
    val categories: List<Category>,
    val markers: List<Marker>,
    /** sfondi alternativi (es. superficie / sotterranei), ognuno con i suoi segnaposti */
    val backgrounds: List<Background> = emptyList(),
    val bgIndex: Int = 0,
) {
    @Serializable data class Category(val id: String, val name: String, val color: String)
    @Serializable data class Marker(
        val id: String, val category: String, val x: Double, val y: Double, val title: String,
        val description: String = "", val link: String = "", val image: String = "",
        val layers: List<String> = emptyList(),
    )
    @Serializable data class Background(
        val name: String, val imageName: String, val imageUrl: String = "",
        val bounds: List<Double>? = null, val layer: String? = null,
    )

    /** Posizione del segnaposto da 0 a 1 sull'immagine (0,0 = in alto a sinistra); fuori da 0..1 = fuori dall'immagine. */
    fun fx(m: Marker) = (m.x - bounds[0]) / (bounds[2] - bounds[0])
    fun fy(m: Marker) = (m.y - bounds[1]) / (bounds[3] - bounds[1])
    /** Il segnaposto cade dentro l'immagine (con un piccolo margine): gli altri non si disegnano, invece di schiacciarli sui bordi. */
    fun inside(m: Marker) = fx(m) in -0.01..1.01 && fy(m) in -0.01..1.01

    /** Segnaposti dello sfondo attuale e dentro l'immagine. */
    val shown: List<Marker> get() = markers.filter { inside(it) }

    /** Troppi segnaposti fuori dall'immagine o schiacciati sul bordo: le coordinate non valgono per questa immagine. */
    val misplaced: Boolean get() {
        if (markers.isEmpty()) return false
        val edge = markers.count { m -> !inside(m) || fx(m) < 0.004 || fx(m) > 0.996 || fy(m) < 0.004 || fy(m) > 0.996 }
        return edge * 5 > markers.size
    }

    /** La stessa mappa con un altro sfondo: cambiano immagine, riquadro e segnaposti legati a quello sfondo. */
    fun withBackground(i: Int, all: List<Marker>): InteractiveMap {
        val bg = backgrounds.getOrNull(i) ?: return this
        val bgLayers = backgrounds.mapNotNull { it.layer }.toSet()
        val mine = all.filter { m -> m.layers.none { it in bgLayers } || bg.layer != null && bg.layer in m.layers }
        return copy(imageName = bg.imageName, imageUrl = bg.imageUrl, bounds = bg.bounds ?: bounds, markers = mine, bgIndex = i)
    }

    companion object {
        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()
        private fun JsonElement?.d(): Double? = (this as? JsonPrimitive)?.doubleOrNull

        fun isDataMap(json: String): Boolean = runCatching {
            val o: JsonObject = JSON.parseToJsonElement(json).let { it as JsonObject }
            val fandom = o.containsKey("mapImage")
            !fandom && (o["markers"] is JsonObject || o.containsKey("groups") || o.containsKey("crs") || o.containsKey("coordinates") ||
                o.containsKey("backgrounds") || o.containsKey("background") || o.containsKey("mixins") || o.containsKey("include") || o.containsKey("\$fragment"))
        }.getOrDefault(false)

        /** Pagine richiamate dalla mappa ("mixins" nelle versioni vecchie di DataMaps, "include" in quelle nuove). */
        fun mixins(json: String): List<String> = runCatching {
            val o = JSON.parseToJsonElement(json) as JsonObject
            ((o["mixins"] as? JsonArray).orEmpty() + (o["include"] as? JsonArray).orEmpty()).mapNotNull { (it as? JsonPrimitive)?.content }
        }.getOrDefault(emptyList())

        /**
         * Sceglie il riquadro giusto controllando dove cadono i segnaposti: se con quello dichiarato quasi tutti
         * finiscono fuori, si provano gli assi scambiati e la scala 0–100 (errori comuni nei dati delle wiki).
         */
        internal fun bestBox(box: List<Double>, pts: List<Pair<Double, Double>>): List<Double> {
            if (pts.isEmpty()) return box
            fun share(b: List<Double>): Double {
                if (b[2] == b[0] || b[3] == b[1]) return 0.0
                return pts.count { (x, y) -> (x - b[0]) / (b[2] - b[0]) in -0.01..1.01 && (y - b[1]) / (b[3] - b[1]) in -0.01..1.01 }.toDouble() / pts.size
            }
            val first = share(box)
            if (first >= 0.8) return box
            val cands = listOf(box, listOf(box[1], box[0], box[3], box[2]), listOf(0.0, 0.0, 100.0, 100.0))
            return cands.maxByOrNull { share(it) + if (it === box) 0.05 else 0.0 } ?: box
        }

        private fun sorted(x0: Double, y0: Double, x1: Double, y1: Double) = listOf(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1))

        /**
         * Formato DataMaps (wiki.gg e altre), seguendo le regole dell'estensione:
         * - "crs" come lista [[y,x],[y,x]] (angolo "in alto a sinistra" e "in basso a destra") oppure come oggetto
         *   {topLeft, bottomRight, order}; se il primo punto non è più piccolo del secondo, l'origine è in basso a sinistra
         *   (la y cresce verso l'alto). Predefinito [[0,0],[100,100]].
         * - "coordinates" (versioni nuove): {order, origin: topLeft|bottomLeft, topLeft?, bottomRight?}.
         * - sfondo in "image", "background" o "backgrounds" (ognuno con "at" = riquadro coperto e "associatedLayer").
         * - segnaposti in "markers", raggruppati per chiave "gruppo livello1 livello2…", con "y"/"x" o "lat"/"lon".
         */
        fun parseDataMap(title: String, json: String, mixins: List<String> = emptyList()): InteractiveMap {
            val parts = mixins.mapNotNull { runCatching { JSON.parseToJsonElement(it) as JsonObject }.getOrNull() } + (JSON.parseToJsonElement(json) as JsonObject)
            fun last(k: String): JsonElement? = parts.asReversed().firstNotNullOfOrNull { it[k]?.takeIf { v -> v !is JsonNull } }
            fun pt(a: JsonElement?): Pair<Double, Double>? = (a as? JsonArray)?.let { v -> v.getOrNull(0).d()?.let { p0 -> v.getOrNull(1).d()?.let { p1 -> p0 to p1 } } }

            // sistema di coordinate
            var order = "yx"; var tl: Pair<Double, Double>? = null; var br: Pair<Double, Double>? = null; var originTopLeft: Boolean? = null
            when (val crs = last("crs")) {
                is JsonArray -> { tl = pt(crs.getOrNull(0)); br = pt(crs.getOrNull(1)) }
                is JsonObject -> { order = crs["order"].s().ifEmpty { "yx" }; tl = pt(crs["topLeft"]); br = pt(crs["bottomRight"]) }
                else -> {}
            }
            (last("coordinates") as? JsonObject)?.let { c ->
                order = c["order"].s().ifEmpty { order }
                pt(c["topLeft"])?.let { tl = it }; pt(c["bottomRight"])?.let { br = it }
                originTopLeft = c["origin"].s().let { o -> if (o.equals("bottomLeft", true)) false else true }
            }
            val xy = order.lowercase() == "xy" || order.lowercase() == "lonlat"
            /** punto anonimo -> (x, y) */
            fun norm(p: Pair<Double, Double>) = if (xy) p.first to p.second else p.second to p.first
            // senza "crs" né "coordinates" vale il predefinito 0–100; solo il sistema nuovo può non avere un riquadro
            val hasBox = tl != null && br != null || last("coordinates") == null
            val tlr = tl ?: (0.0 to 0.0); val brr = br ?: (100.0 to 100.0)
            // origine: confronto sui valori grezzi, come fa l'estensione
            val topLeftOrigin = originTopLeft ?: (tlr.first < brr.first && tlr.second < brr.second)
            val (cx0, cy0) = norm(tlr); val (cx1, cy1) = norm(brr)
            var crsBox = sorted(cx0, cy0, cx1, cy1)
            val flipSum = crsBox[1] + crsBox[3]
            fun fy(y: Double) = if (topLeftOrigin) y else flipSum - y

            fun boxOf(a: JsonElement?): List<Double>? {
                val arr = a as? JsonArray ?: return null
                val p0 = pt(arr.getOrNull(0)) ?: return null; val p1 = pt(arr.getOrNull(1)) ?: return null
                val (ax0, ay0) = norm(p0); val (ax1, ay1) = norm(p1)
                return sorted(ax0, fy(ay0), ax1, fy(ay1))
            }

            // sfondi
            val bgs = ArrayList<Background>()
            last("image").s().takeIf { it.isNotEmpty() }?.let { bgs += Background("", it) }
            when (val b = last("background")) {
                is JsonPrimitive -> b.s().takeIf { it.isNotEmpty() }?.let { bgs += Background("", it) }
                is JsonObject -> b["image"].s().takeIf { it.isNotEmpty() }?.let { bgs += Background(b["name"].s(), it, bounds = boxOf(b["at"]), layer = b["associatedLayer"].s().ifEmpty { null }) }
                else -> {}
            }
            (last("backgrounds") as? JsonArray)?.forEachIndexed { i, el ->
                val o = el as? JsonObject ?: return@forEachIndexed
                val img = o["image"].s().ifEmpty { return@forEachIndexed }   // gli sfondi a mattonelle non sono supportati
                bgs += Background(o["name"].s().ifEmpty { "Sfondo ${i + 1}" }, img, bounds = boxOf(o["at"]), layer = o["associatedLayer"].s().ifEmpty { null })
            }
            if (bgs.isEmpty()) throw NetError(-1, if (last("\$fragment") != null) "questa pagina è un pezzo di un'altra mappa" else "mappa senza immagine di sfondo")

            // gruppi (= categorie dei segnaposti)
            val cats = LinkedHashMap<String, Category>()
            for (p in parts) (p["groups"] as? JsonObject)?.forEach { (id, g) ->
                val o = g as? JsonObject ?: return@forEach
                cats[id] = Category(id, o["name"].s().ifEmpty { id }, o["fillColor"].s().ifEmpty { o["pinColor"].s() }.ifEmpty { o["borderColor"].s() }.ifEmpty { "#e3a008" })
            }
            val markers = ArrayList<Marker>()
            for (p in parts) (p["markers"] as? JsonObject)?.forEach { (key, list) ->
                val tokens = key.trim().split(Regex("\\s+"))
                val group = tokens.firstOrNull().orEmpty()
                (list as? JsonArray)?.forEachIndexed { i, el ->
                    val m = el as? JsonObject ?: return@forEachIndexed
                    val y = m["y"].d() ?: m["lat"].d() ?: return@forEachIndexed
                    val x = m["x"].d() ?: m["lon"].d() ?: return@forEachIndexed
                    if (group !in cats) cats[group] = Category(group, group, "#e3a008")
                    val desc = when (val d = m["description"]) { is JsonArray -> d.joinToString("\n") { it.s() }; else -> d.s() }
                    markers += Marker(
                        id = m["id"].s().ifEmpty { "$group-${x.toInt()}-${y.toInt()}-$i" }, category = group, x = x, y = fy(y),
                        title = m["name"].s().ifEmpty { m["label"].s() }.ifEmpty { cats[group]?.name ?: "Segnaposto" }
                            .replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)]]"), "$1").replace(Regex("'{2,}"), ""),
                        description = org.jsoup.Jsoup.parse(desc.replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)]]"), "$1").replace(Regex("'{2,}"), "")).text(),
                        link = m["article"].s().ifEmpty { m["link"].s() }, image = m["image"].s(),
                        // "bg:Livello" lega il segnaposto a uno sfondo; gli altri livelli sono filtri extra
                        layers = tokens.drop(1).map { it.removePrefix("bg:") },
                    )
                }
            }
            // senza riquadro dichiarato: quello del primo sfondo; altrimenti si controlla che i segnaposti ci stiano dentro
            if (!hasBox) bgs.firstNotNullOfOrNull { it.bounds }?.let { crsBox = it }
            crsBox = bestBox(crsBox, markers.map { it.x to it.y })
            val fixedBgs = bgs.map { if (it.bounds == null) it.copy(bounds = crsBox) else it }
            // si restituiscono tutti i segnaposti: chi disegna sceglie lo sfondo con withBackground()
            return InteractiveMap(title.substringAfterLast(':').substringAfterLast('/'), fixedBgs[0].imageName, "", fixedBgs[0].bounds ?: crsBox, cats.values.toList(), markers, fixedBgs, 0)
        }

        /** Formato Fandom: "mapBounds", "coordinateOrder" (predefinito yx), "origin" (top-left o bottom-left). */
        fun parse(title: String, json: String): InteractiveMap {
            val o = JSON.parseToJsonElement(json) as JsonObject
            val order = o["coordinateOrder"].s().ifEmpty { "yx" }.lowercase()
            val bottomLeft = o["origin"].s().lowercase().replace('_', '-') == "bottom-left"
            fun xy(a: JsonArray?): Pair<Double, Double>? {
                if (a == null) return null
                val p0 = a.getOrNull(0).d() ?: return null; val p1 = a.getOrNull(1).d() ?: return null
                return if (order == "xy") p0 to p1 else p1 to p0
            }
            val b = (o["mapBounds"] as? JsonArray)?.mapNotNull { xy(it as? JsonArray) }
            val (bx0, by0) = b?.getOrNull(0) ?: (0.0 to 0.0)
            val (bx1, by1) = b?.getOrNull(1) ?: (100.0 to 100.0)
            val box = sorted(bx0, by0, bx1, by1)
            val cats = (o["categories"] as? JsonArray).orEmpty().mapNotNull { el ->
                val c = el as? JsonObject ?: return@mapNotNull null
                Category(c["id"].s().ifEmpty { c["listId"].s() }, c["name"].s().ifEmpty { "Altro" }, c["color"].s().ifEmpty { "#e3a008" })
            }
            val markers = (o["markers"] as? JsonArray).orEmpty().mapIndexedNotNull { i, el ->
                val m = el as? JsonObject ?: return@mapIndexedNotNull null
                val (x, yRaw) = xy(m["position"] as? JsonArray) ?: return@mapIndexedNotNull null
                // con l'origine in basso a sinistra la y cresce verso l'alto: la si ribalta
                val y = if (bottomLeft) box[1] + box[3] - yRaw else yRaw
                val pop = m["popup"] as? JsonObject
                val link = (pop?.get("link") as? JsonObject)?.get("url").s().removePrefix("[[").removeSuffix("]]").substringBefore('|')
                Marker(
                    id = m["id"].s().ifEmpty { "m$i" }, category = m["categoryId"].s(), x = x, y = y,
                    title = pop?.get("title").s().ifEmpty { m["title"].s() }.ifEmpty { "Segnaposto" },
                    description = org.jsoup.Jsoup.parse(pop?.get("description").s().replace(Regex("\\[\\[(?:[^|\\]]*\\|)?([^\\]]*)]]"), "$1")).text(),
                    link = link, image = pop?.get("image").s(),
                )
            }
            val img = o["mapImage"].s()
            return InteractiveMap(title.substringAfter(':'), img, "", bestBox(box, markers.map { it.x to it.y }), cats, markers)
        }
    }
}
