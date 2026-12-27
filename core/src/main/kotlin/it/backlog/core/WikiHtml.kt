package it.backlog.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.net.URLDecoder

/** Testo con stili: grassetto, corsivo e link (interni alla wiki o esterni). */
@kotlinx.serialization.Serializable
data class Rich(val text: String, val spans: List<Span> = emptyList()) {
    @kotlinx.serialization.Serializable
    data class Span(val start: Int, val end: Int, val kind: Kind, val target: String = "")
    enum class Kind { BOLD, ITALIC, WIKI_LINK, WEB_LINK }
    val isBlank get() = text.isBlank()
}

/** Una pagina della wiki convertita in blocchi che l'app disegna in modo nativo (niente webview). */
@kotlinx.serialization.Serializable
sealed interface Block {
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("heading")
    data class Heading(val level: Int, val text: String) : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("para")
    data class Para(val rich: Rich) : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("bullet")
    data class Bullet(val rich: Rich, val depth: Int, val ordered: Boolean = false, val n: Int = 0) : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("image")
    data class Image(val url: String, val caption: String = "") : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("infobox")
    data class Infobox(val title: String, val image: String?, val rows: List<Pair<String, Rich>>) : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("table")
    data class Table(val rows: List<List<Rich>>, val header: Boolean) : Block
    @kotlinx.serialization.Serializable @kotlinx.serialization.SerialName("quote")
    data class Quote(val rich: Rich) : Block
}

/**
 * Converte l'HTML di una pagina MediaWiki (Fandom, Wikipedia e altre) in [Block].
 * Toglie quello che non serve sul telefono: modifica, note, indici, riquadri di navigazione, script.
 */
/** Indirizzi di tutte le immagini di una pagina (per salvarla offline). */
fun List<Block>.imageUrls(): List<String> = flatMap { b ->
    when (b) { is Block.Image -> listOf(b.url); is Block.Infobox -> listOfNotNull(b.image); else -> emptyList() }
}.distinct()

/** La stessa pagina con le immagini sostituite (es. con i file salvati sul telefono). */
fun List<Block>.replaceImages(map: Map<String, String>): List<Block> = map { b ->
    when (b) {
        is Block.Image -> map[b.url]?.let { b.copy(url = it) } ?: b
        is Block.Infobox -> b.image?.let { map[it] }?.let { b.copy(image = it) } ?: b
        else -> b
    }
}

object WikiHtml {
    private val DROP = listOf(
        "script", "style", "noscript", "link", "meta", ".mw-editsection", ".reference", "sup.reference", ".reflist", ".references",
        ".toc", "#toc", ".navbox", "table.navbox", ".noprint", ".mw-empty-elt", ".mw-references-wrap", ".printfooter",
        ".wds-tabber .wds-tabs__wrapper", ".hatnote", ".ambox", ".metadata", ".mbox-small", "[style*=display:none]", "[style*=display: none]",
        ".navigation-not-searchable", ".mw-collapsible-toggle", "audio", "video", ".audio-button", "#catlinks", ".catlinks",
    ).joinToString(", ")

    /** Contenuto della pagina, con i link interni sempre nella forma "/wiki/Titolo" (alcune wiki usano "/w/…" o "/…"). */
    fun root(html: String, baseUrl: String = "", articlePath: String = "/wiki/\$1"): Element {
        val doc = Jsoup.parseBodyFragment(html, baseUrl)
        val root = doc.selectFirst(".mw-parser-output") ?: doc.body()
        val prefix = articlePath.substringBefore("\$1").let { if ("://" in it) "/" + it.substringAfter("://").substringAfter('/', "") else it }
        if (prefix.startsWith("/") && "/wiki/" !in prefix) root.select("a[href]").forEach { a ->
            val h = a.attr("href")
            if (h.startsWith(prefix) && !h.startsWith("//") && !Regex("^/(index|api)\\.php|^/(images|media|resources|skins)/").containsMatchIn(h)) a.attr("href", "/wiki/" + h.removePrefix(prefix))
        }
        return root
    }

    fun parse(html: String, baseUrl: String = "", articlePath: String = "/wiki/\$1"): List<Block> {
        val root = root(html, baseUrl, articlePath)
        root.select(DROP).remove()
        val out = ArrayList<Block>()
        blocks(root, out, 0)
        // via i paragrafi vuoti e le intestazioni senza niente sotto (sezioni svuotate dai filtri)
        val clean = out.filterNot { it is Block.Para && it.rich.isBlank }
        return clean.filterIndexed { i, b -> !(b is Block.Heading && (i == clean.lastIndex || (clean[i + 1] as? Block.Heading)?.let { it.level <= b.level } == true)) }
    }

    private fun blocks(el: Element, out: MutableList<Block>, listDepth: Int) {
        for (child in el.children()) {
            val tag = child.tagName()
            when {
                tag.matches(Regex("h[1-6]")) -> {
                    val t = (child.selectFirst(".mw-headline") ?: child).text().trim()
                    if (t.isNotEmpty()) out += Block.Heading(tag[1].digitToInt(), t)
                }
                child.hasClass("mw-heading") -> blocks(child, out, listDepth)
                tag == "p" -> {
                    val r = rich(child)
                    if (!r.isBlank) out += Block.Para(r)
                    child.select("img").forEach { img -> image(img)?.let { out += Block.Image(it) } }
                }
                tag == "ul" || tag == "ol" -> list(child, out, listDepth, tag == "ol")
                tag == "dl" -> child.children().forEach { d ->
                    val r = rich(d)
                    if (!r.isBlank) out += if (d.tagName() == "dt") Block.Para(Rich(r.text, r.spans + Rich.Span(0, r.text.length, Rich.Kind.BOLD))) else Block.Bullet(r, 0)
                }
                tag == "aside" && child.hasClass("portable-infobox") -> out += portableInfobox(child)
                tag == "table" && (child.hasClass("infobox") || child.classNames().any { it.startsWith("infobox") }) -> infoboxTable(child)?.let { out += it }
                tag == "table" -> table(child)?.let { out += it }
                tag == "figure" || child.hasClass("thumb") || child.hasClass("floatright") || child.hasClass("floatleft") -> figure(child)?.let { out += it }
                child.hasClass("gallery") || child.hasClass("wikia-gallery") -> child.select("img").forEach { img ->
                    image(img)?.let { out += Block.Image(it, img.attr("alt")) }
                }
                tag == "blockquote" -> rich(child).takeIf { !it.isBlank }?.let { out += Block.Quote(it) }
                tag == "img" -> image(child)?.let { out += Block.Image(it) }
                tag == "div" || tag == "section" || tag == "center" || tag == "span" -> {
                    if (child.children().isEmpty()) rich(child).takeIf { !it.isBlank }?.let { out += Block.Para(it) } else blocks(child, out, listDepth)
                }
                else -> rich(child).takeIf { !it.isBlank }?.let { out += Block.Para(it) }
            }
        }
    }

    private fun list(ul: Element, out: MutableList<Block>, depth: Int, ordered: Boolean) {
        var n = 0
        for (li in ul.children()) {
            if (li.tagName() != "li") continue
            n++
            val nested = li.children().filter { it.tagName() == "ul" || it.tagName() == "ol" }
            val copy = li.clone(); copy.children().filter { it.tagName() == "ul" || it.tagName() == "ol" }.forEach { it.remove() }
            val r = rich(copy)
            if (!r.isBlank) out += Block.Bullet(r, depth, ordered, n)
            nested.forEach { list(it, out, depth + 1, it.tagName() == "ol") }
        }
    }

    private fun portableInfobox(a: Element): Block.Infobox {
        val title = a.selectFirst(".pi-title")?.text()?.trim().orEmpty()
        val img = a.selectFirst("figure.pi-image img, .pi-image img, img")?.let { image(it) }
        val rows = ArrayList<Pair<String, Rich>>()
        for (e in a.select(".pi-header, .pi-data")) {
            if (e.hasClass("pi-header")) { rows += e.text().trim() to Rich(""); continue }
            val label = e.selectFirst(".pi-data-label")?.text()?.trim().orEmpty()
            val value = e.selectFirst(".pi-data-value")?.let { rich(it) } ?: continue
            if (!value.isBlank || label.isNotEmpty()) rows += label to value
        }
        return Block.Infobox(title, img, rows)
    }

    private fun infoboxTable(t: Element): Block.Infobox? {
        val rows = ArrayList<Pair<String, Rich>>()
        var title = t.selectFirst("caption")?.text()?.trim().orEmpty()
        var img: String? = null
        for (tr in t.select("tr")) {
            val th = tr.selectFirst("th"); val td = tr.selectFirst("td")
            if (img == null) {
                val found = tr.selectFirst("img")?.let { image(it) }
                if (found != null) { img = found; if (th == null && td != null && td.text().isBlank()) continue }
            }
            when {
                th != null && td != null -> rows += th.text().trim() to rich(td)
                th != null && title.isEmpty() -> title = th.text().trim()
                th != null -> rows += th.text().trim() to Rich("")
            }
        }
        return if (rows.isEmpty() && img == null) null else Block.Infobox(title, img, rows)
    }

    private fun table(t: Element): Block.Table? {
        val trs = t.select("tr").take(80)
        if (trs.isEmpty()) return null
        val rows = trs.map { tr -> tr.children().filter { it.tagName() == "td" || it.tagName() == "th" }.take(8).map { rich(it) } }
            .filter { r -> r.any { !it.isBlank } }
        if (rows.isEmpty()) return null
        // tabelle di una sola cella: sono riquadri, si leggono come paragrafi
        if (rows.size == 1 && rows[0].size == 1) return null
        val header = trs.first().children().isNotEmpty() && trs.first().children().all { it.tagName() == "th" }
        return Block.Table(rows, header)
    }

    private fun figure(f: Element): Block.Image? {
        val img = f.selectFirst("img") ?: return null
        val url = image(img) ?: return null
        val cap = (f.selectFirst("figcaption") ?: f.selectFirst(".thumbcaption") ?: f.selectFirst(".lightbox-caption"))?.text()?.trim().orEmpty()
        return Block.Image(url, cap)
    }

    /** Indirizzo dell'immagine: Fandom carica le immagini "pigre" con data-src. Le icone piccole si saltano. */
    fun image(img: Element): String? {
        val w = img.attr("width").toIntOrNull() ?: img.attr("data-width").toIntOrNull()
        if (w != null && w < 48) return null
        var src = img.attr("data-src").ifEmpty { img.attr("src") }
        if (src.isEmpty() || src.startsWith("data:")) return null
        if (src.startsWith("//")) src = "https:$src"
        if (!src.startsWith("http")) src = img.absUrl("src").ifEmpty { return null }
        return src
    }

    /** Testo inline con stili e link. */
    fun rich(el: Element): Rich {
        val sb = StringBuilder()
        val spans = ArrayList<Rich.Span>()
        fun walk(n: Node) {
            when (n) {
                is TextNode -> {
                    var t = n.wholeText.replace(Regex("\\s+"), " ")
                    if (sb.isEmpty() || sb.last() == ' ' || sb.last() == '\n') t = t.trimStart()
                    sb.append(t)
                }
                is Element -> {
                    val tag = n.tagName()
                    if (tag == "br") { sb.append('\n'); return }
                    if (tag == "img" || tag == "sup" && n.hasClass("reference")) return
                    if (tag == "ul" || tag == "ol") {
                        n.children().forEach { li -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n'); sb.append("• "); walk(li) }
                        return
                    }
                    val start = sb.length
                    n.childNodes().forEach { walk(it) }
                    val end = sb.length
                    if (end <= start) return
                    when (tag) {
                        "b", "strong" -> spans += Rich.Span(start, end, Rich.Kind.BOLD)
                        "i", "em" -> spans += Rich.Span(start, end, Rich.Kind.ITALIC)
                        "a" -> link(n.attr("href"))?.let { (k, t) -> spans += Rich.Span(start, end, k, t) }
                        "p", "div", "li", "tr" -> if (sb.isNotEmpty() && sb.last() != '\n') sb.append('\n')
                        "td", "th" -> if (sb.isNotEmpty() && sb.last() != ' ') sb.append(' ')
                    }
                }
            }
        }
        el.childNodes().forEach { walk(it) }
        // via spazi e a capo in fondo, tenendo validi gli intervalli
        var text = sb.toString()
        val trimmed = text.trimEnd()
        text = trimmed
        return Rich(text, spans.mapNotNull { s -> if (s.start >= text.length) null else s.copy(end = minOf(s.end, text.length)) })
    }

    /** "/wiki/Hornet" -> pagina interna "Hornet"; "https://…" -> link esterno; ancore e file -> niente. */
    fun link(href: String): Pair<Rich.Kind, String>? {
        if (href.isEmpty() || href.startsWith("#") || "redlink=1" in href) return null
        val wiki = Regex("(?:^|/)wiki/([^?#]+)").find(href)
        if (wiki != null && (href.startsWith("/") || href.contains(".fandom.com/") || href.contains("wikipedia.org/"))) {
            val t = runCatching { URLDecoder.decode(wiki.groupValues[1], "UTF-8") }.getOrDefault(wiki.groupValues[1]).replace('_', ' ')
            if (Regex("^(File|Image|Immagine|Category|Categoria|Special|Speciale|Template|Help|User|Utente|Talk|Discussione|Media)( talk)?:", RegexOption.IGNORE_CASE).containsMatchIn(t)) return null
            return Rich.Kind.WIKI_LINK to t
        }
        if (href.startsWith("/index.php?title=") || href.contains("action=edit")) return null
        if (href.startsWith("http") || href.startsWith("//")) return Rich.Kind.WEB_LINK to (if (href.startsWith("//")) "https:$href" else href)
        return null
    }
}
