package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Il prezzo di un gioco in un certo giorno (per lo storico, che parte da quando l'app ha cominciato a guardare). */
@Serializable
data class PrezzoGiorno(val giorno: String, val prezzo: Double)

/** Prezzo sull'eShop italiano. [prezzo] è quello che si paga oggi. */
@Serializable
data class PrezzoEshop(
    val nsuid: String, val titolo: String, val link: String = "",
    val pieno: Double? = null, val scontato: Double? = null, val fineSconto: String? = null,
    val inVendita: Boolean = true, val aggiornato: String = "", val storico: List<PrezzoGiorno> = emptyList(),
) {
    val prezzo: Double? get() = scontato ?: pieno
    val percento: Int get() = if (scontato != null && pieno != null && pieno > 0) Math.round((1 - scontato / pieno) * 100).toInt() else 0
    val minimo: PrezzoGiorno? get() = storico.minByOrNull { it.prezzo }
    /** È il prezzo più basso mai visto? Solo se nello storico c'è stato almeno un altro prezzo. */
    val minimoStorico: Boolean get() = prezzo != null && storico.map { it.prezzo }.distinct().size > 1 && prezzo!! <= (minimo?.prezzo ?: 0.0)

    /** Aggiunge una lettura nuova; nello storico entra solo quando il prezzo cambia. */
    fun con(n: PrezzoEshop): PrezzoEshop {
        val p = n.prezzo
        val h = if (p != null && storico.lastOrNull()?.prezzo != p) (storico + PrezzoGiorno(n.aggiornato, p)).takeLast(60) else storico
        return n.copy(titolo = n.titolo.ifEmpty { titolo }, link = n.link.ifEmpty { link }, storico = h)
    }
}

/** La versione migliorata per Switch 2 di un gioco Switch. */
@Serializable
data class Upgrade(val titolo: String, val nsuid: String, val prezzo: Double? = null, val link: String = "", val uscita: String = "", val visto: String = "")

/** Prezzi ufficiali dell'eShop italiano: le stesse richieste che fa nintendo.it, senza chiavi e senza accesso. */
class Eshop(private val net: Net) {
    data class Voce(val titolo: String, val nsuid: List<String>, val switch2: Boolean, val switch1: Boolean, val link: String, val data: String)

    private fun select(q: String, fq: String, rows: Int): List<Voce> {
        val url = "https://searching.nintendo-europe.com/it/select?q=$q&fq=${NintendoEu.enc(fq)}&fl=title,nsuid_txt,url,system_names_txt,dates_released_dts&rows=$rows&wt=json"
        return parseVoci(net.get(url))
    }

    /** Il gioco sul sito Nintendo, per la console giusta. null se non c'è con certezza. */
    fun trova(titolo: String, piattaforma: String): Voce? = scegli(select(NintendoEu.enc(titolo.replace(Regex("[™®©\":()\\[\\]{}^~*?\\\\/!+-]"), " ")), "type:GAME", 24), titolo, piattaforma)

    /** I prezzi di oggi: una sola richiesta ogni 50 giochi. */
    fun prezzi(ids: List<String>, oggi: String): Map<String, PrezzoEshop> = ids.distinct().chunked(50).flatMap { c ->
        parsePrezzi(net.get("https://api.ec.nintendo.com/v1/price?country=IT&lang=it&ids=" + c.joinToString(",")), oggi)
    }.associateBy { it.nsuid }

    /** Tutte le "Nintendo Switch 2 Edition" con il loro pacchetto di upgrade. */
    fun edizioni(): List<Voce> = select("*", "type:GAME AND system_names_txt:\"Nintendo Switch 2\"", 3000).filter { EDIZIONE.containsMatchIn(it.titolo) && it.upgrade != null }

    companion object {
        private val EDIZIONE = Regex("(?i)switch\\s*2\\s+edition")
        private val ZONA: ZoneId = ZoneId.of("Europe/Rome")
        val Voce.gioco: String? get() = nsuid.firstOrNull { it.startsWith("7001") }
        /** I pacchetti di upgrade hanno un codice che comincia per 7005. */
        val Voce.upgrade: String? get() = nsuid.firstOrNull { it.startsWith("7005") }

        fun parseVoci(text: String): List<Voce> {
            val docs = ((JSON.parseToJsonElement(text) as? JsonObject)?.get("response") as? JsonObject)?.get("docs") as? JsonArray ?: return emptyList()
            return docs.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                fun list(k: String) = (o[k] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                val t = cleanTitle((o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()).ifEmpty { return@mapNotNull null }
                val sys = list("system_names_txt")
                val url = (o["url"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                Voce(t, list("nsuid_txt").filter { n -> n.length == 14 && n.all(Char::isDigit) }, sys.any { "Switch 2" in it }, sys.any { "Switch" in it && "Switch 2" !in it },
                    if (url.startsWith("/")) "https://www.nintendo.com$url" else "", list("dates_released_dts").firstOrNull()?.take(10).orEmpty())
            }
        }

        fun scegli(l: List<Voce>, titolo: String, piattaforma: String): Voce? {
            val k = titleKey(titolo); val s2 = piattaforma == "Switch 2"
            val ok = l.filter { v ->
                v.gioco != null && (if (s2) v.switch2 else v.switch1) && sameNumbers(v.titolo, titolo) &&
                    (titleKey(v.titolo) == k || titleSimilarity(v.titolo, titolo) >= 0.85) && !(Regex("(?i)\\bdemo\\b|bundle|upgrade|season pass").containsMatchIn(v.titolo) && !fold(titolo).contains("bundle"))
            }
            // tra un gioco normale e la sua "Deluxe Edition" vince quello scritto uguale
            return ok.maxByOrNull { (if (titleKey(it.titolo) == k) 10.0 else 0.0) + titleSimilarity(it.titolo, titolo) }
        }

        fun parsePrezzi(text: String, oggi: String): List<PrezzoEshop> {
            val l = (JSON.parseToJsonElement(text) as? JsonObject)?.get("prices") as? JsonArray ?: return emptyList()
            return l.mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = (o["title_id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                fun raw(k: String, f: String) = ((o[k] as? JsonObject)?.get(f) as? JsonPrimitive)?.contentOrNull
                val status = (o["sales_status"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val full = raw("regular_price", "raw_value")?.toDoubleOrNull()
                val end = raw("discount_price", "end_datetime")?.let { t -> runCatching { Instant.parse(t).atZone(ZONA).toLocalDate().toString() }.getOrNull() }
                val off = raw("discount_price", "raw_value")?.toDoubleOrNull()?.takeIf { full == null || it < full }
                val p = PrezzoEshop(id, "", "", full, off, end.takeIf { off != null }, full != null && (status == "onsale" || status == "preorder"), oggi)
                p.copy(storico = listOfNotNull(p.prezzo?.let { PrezzoGiorno(oggi, it) }))
            }
        }

        /** Upgrade per Switch 2 dei giochi posseduti: [prezzi] sono quelli dei pacchetti. */
        fun upgradeDi(g: Game, edizioni: List<Voce>): Voce? {
            if (g.wl || "Switch" !in g.tuttePiattaforme || g.formato == "Da comprare") return null
            val k = titleKey(g.titolo)
            return edizioni.filter { sameNumbers(base(it.titolo), g.titolo) }.let { l -> l.firstOrNull { titleKey(base(it.titolo)) == k } ?: l.filter { titleSimilarity(base(it.titolo), g.titolo) >= 0.9 }.maxByOrNull { titleSimilarity(base(it.titolo), g.titolo) } }
        }
        /** "Kirby e la terra perduta – Nintendo Switch 2 Edition + Il mondo astrale" -> "Kirby e la terra perduta" */
        internal fun base(t: String) = t.replace(Regex("(?i)\\s*[-–—:]?\\s*(pacchetto upgrade alla\\s+)?nintendo switch\\s*™?\\s*2 edition.*$"), "").trim()
    }
}

/** Il confronto tra eShop, nuovo in negozio e usato. */
object Conviene {
    enum class Dove(val label: String) { DIGITALE("sull'eShop"), NUOVO("nuovo"), USATO("usato") }
    data class Esito(val dove: Dove, val prezzo: Double, val testo: String)

    fun dove(eshop: PrezzoEshop?, usato: UsatoResult?): Esito? {
        val d = eshop?.takeIf { it.inVendita }?.prezzo
        val n = usato?.nuovo?.prezzo
        val u = usato?.migliore
        val all = listOfNotNull(d?.let { Dove.DIGITALE to it }, n?.let { Dove.NUOVO to it }, u?.let { Dove.USATO to it })
        if (all.size < 2) return null
        var (w, p) = all.minBy { it.second }
        // l'usato deve far risparmiare davvero rispetto al nuovo in scatola
        if (w == Dove.USATO && n != null && n - p < maxOf(4.0, n * 0.1)) { w = Dove.NUOVO; p = n }
        val others = all.filter { it.first != w }.joinToString(", ") { "${it.first.label} ${UsatoSearch.fmt(it.second)}" }
        val extra = when {
            // un gioco in scatola si può rivendere: a prezzi vicini conviene quello
            w == Dove.DIGITALE && listOfNotNull(n, u).any { it - p <= maxOf(3.0, it * 0.1) } -> " Ma il fisico costa quasi uguale e si può rivendere."
            eshop?.fineSconto != null && w == Dove.DIGITALE -> " Lo sconto finisce il ${giornoIt(eshop.fineSconto)}."
            else -> ""
        }
        return Esito(w, p, "Conviene ${w.label} a ${UsatoSearch.fmt(p)} ($others).$extra")
    }
    fun giornoIt(iso: String): String = runCatching { val d = LocalDate.parse(iso); "${d.dayOfMonth}/${d.monthValue}" }.getOrDefault(iso)
}
