package it.backlog.core

import org.jsoup.Jsoup
import java.time.LocalDate
import java.time.YearMonth

/**
 * Calendari delle uscite dei siti di notizie (Nintendo Life per Switch 2, Levvvel per PC).
 * Le pagine non hanno un formato fisso: il lettore cerca righe di tabella e voci di elenco che contengono
 * un titolo e una data ("November 12th", "January 7th 2027", "Q2 2027", "TBA"…), tenendo conto delle intestazioni
 * dei mesi e degli anni. Se trova troppo poco, l'aggiornamento tiene le uscite precedenti.
 */
object Editorial {

    const val NINTENDO_LIFE = "https://www.nintendolife.com/guides/nintendo-switch-2-all-confirmed-games-and-release-dates"
    const val LEVVVEL = "https://levvvel.com/game-release-calendar/pc/"

    private val MON = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )
    private val SEASON = mapOf("winter" to 1, "spring" to 2, "summer" to 3, "fall" to 4, "autumn" to 4, "holiday" to 4)

    private fun mon(w0: String): Int? {
        val w = w0.lowercase().trimEnd('.')
        return if (w.length >= 3 && (w == "sept" || FULL.any { it.startsWith(w) })) MON[w.take(3)] else null
    }
    private val FULL = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")

    data class Ctx(var year: Int?, var month: Int?)

    /** Data in inglese -> periodo; null se il testo non è una data. */
    fun parseDate(raw: String, ctx: Ctx): Period? {
        var t = raw.replace(Regex("(?<=\\d)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE), "").replace(",", " ")
            .replace(Regex("(?i)^(release date|released|launch(es)?|out)[:\\s]+"), "").replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return null
        if (Regex("(?i)tba|tbd|tbc|to be (announced|confirmed)|coming soon|unknown").matches(t)) return Period.TBA
        Regex("(?i)(early|mid|late) (\\d{4})").matchEntire(t)?.let { m ->
            val y = m.groupValues[2].toInt(); val (a, b) = when (m.groupValues[1].lowercase()) { "early" -> 1 to 4; "mid" -> 5 to 8; else -> 9 to 12 }
            return Period(LocalDate.of(y, a, 1), YearMonth.of(y, b).atEndOfMonth(), "q", "${m.groupValues[1].replaceFirstChar { it.uppercase() }} $y")
        }
        Regex("(?i)(winter|spring|summer|fall|autumn|holiday) (\\d{4})").matchEntire(t)?.let { m ->
            t = "Q${SEASON[m.groupValues[1].lowercase()]} ${m.groupValues[2]}"
        }
        Regex("(?i)q([1-4]) (\\d{4})").matchEntire(t)?.let { m ->
            val q = m.groupValues[1].toInt(); val y = m.groupValues[2].toInt()
            return Period(LocalDate.of(y, q * 3 - 2, 1), YearMonth.of(y, q * 3).atEndOfMonth(), "q", "Q$q $y")
        }
        Regex("(?i)h([12]) (\\d{4})").matchEntire(t)?.let { m ->
            val h = m.groupValues[1].toInt(); val y = m.groupValues[2].toInt()
            return Period(LocalDate.of(y, if (h == 1) 1 else 7, 1), YearMonth.of(y, if (h == 1) 6 else 12).atEndOfMonth(), "q", if (h == 1) "Prima metà $y" else "Seconda metà $y")
        }
        Regex("(\\d{4})").matchEntire(t)?.let { m ->
            val y = m.groupValues[1].toInt().takeIf { it in 2000..2099 } ?: return null
            return Period(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "a", "$y")
        }
        fun day(y: Int?, mo: Int, d: Int): Period? {
            val yy = y ?: ctx.year ?: return null
            return runCatching { LocalDate.of(yy, mo, d) }.getOrNull()?.let { Period(it, it, "g") }
        }
        Regex("([A-Za-z.]+) (\\d{1,2})(?: (\\d{4}))?").matchEntire(t)?.let { m ->
            val mo = mon(m.groupValues[1]) ?: return@let
            return day(m.groupValues[3].toIntOrNull(), mo, m.groupValues[2].toInt())
        }
        Regex("(\\d{1,2}) ([A-Za-z.]+)(?: (\\d{4}))?").matchEntire(t)?.let { m ->
            val mo = mon(m.groupValues[2]) ?: return@let
            return day(m.groupValues[3].toIntOrNull(), mo, m.groupValues[1].toInt())
        }
        Regex("([A-Za-z.]+) (\\d{4})").matchEntire(t)?.let { m ->
            val mo = mon(m.groupValues[1]) ?: return@let
            val ym = YearMonth.of(m.groupValues[2].toInt(), mo)
            return Period(ym.atDay(1), ym.atEndOfMonth(), "m")
        }
        Regex("\\d{1,2}").matchEntire(t)?.let {
            val mo = ctx.month ?: return null
            return day(null, mo, t.toInt())
        }
        if (mon(t) != null && ctx.year != null && !t.contains(' ')) {
            val ym = YearMonth.of(ctx.year!!, mon(t)!!)
            return Period(ym.atDay(1), ym.atEndOfMonth(), "m")
        }
        return null
    }

    /** Aggiorna il contesto da un'intestazione: "November 2026", "2027", "December". */
    private fun heading(text: String, ctx: Ctx, today: LocalDate) {
        val t = text.replace(Regex("(?i)release dates?|games|confirmed|nintendo switch 2|pc|upcoming"), " ").replace(Regex("\\s+"), " ").trim()
        Regex("([A-Za-z]+) (\\d{4})").find(t)?.let { m -> mon(m.groupValues[1])?.let { mo -> ctx.month = mo; ctx.year = m.groupValues[2].toInt(); return } }
        Regex("\\b(20\\d\\d)\\b").find(t)?.let { m -> ctx.year = m.groupValues[1].toInt(); ctx.month = null; return }
        val w = t.split(" ").firstOrNull().orEmpty()
        mon(w)?.takeIf { FULL.any { f -> f.equals(w, true) } }?.let { mo ->
            if (ctx.year == null) ctx.year = today.year
            if (ctx.month != null && mo < ctx.month!!) ctx.year = ctx.year!! + 1
            ctx.month = mo
        }
    }

    private val DASH = Regex("^(.+?)\\s+[–—-]\\s+(.+)$")
    private val PAREN = Regex("^(.+?)\\s*\\(([^)]+)\\)\\s*$")

    fun parse(html: String, plat: String, fonte: String, today: LocalDate): List<Uscita> {
        val doc = Jsoup.parse(html)
        val body = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
        val ctx = Ctx(null, null)
        val out = ArrayList<Uscita>()
        val seen = HashSet<String>()
        var lastMonth = 0
        fun add(title0: String, p: Period) {
            val title = cleanTitle(title0.replace(Regex("\\[[^]]*]|\\*+"), "")).trim(' ', ':', '–', '-')
            if (title.length < 2 || title.length > 120 || parseDate(title, Ctx(ctx.year, ctx.month)) != null) return
            if (!seen.add(titleKey(title) + "|" + p.start)) return
            // Nintendo Life mette le date senza anno in ordine: un mese "che torna indietro" vuol dire anno nuovo
            out += Uscita(title, p.start?.toString().orEmpty(), p.end?.toString().orEmpty(), p.prec, p.label, listOf(plat), listOf(fonte))
        }
        for (el in body.select("h1, h2, h3, h4, tr, li, p")) {
            when (el.tagName()) {
                "h1", "h2", "h3", "h4" -> heading(el.text(), ctx, today)
                "tr" -> {
                    val cells = el.select("td").map { it.text().trim() }.filter { it.isNotEmpty() }
                    if (cells.size < 2) continue
                    var date: Period? = null; var title: String? = null
                    for (c in cells) {
                        val d = if (date == null) dateWithYearGuess(c, ctx, today, lastMonth) else null
                        if (d != null) date = d else if (title == null && !Regex("(?i)^(pc|switch( 2)?|nintendo switch( 2)?|ps5|xbox.*|tba)$").matches(c)) title = c
                    }
                    if (date != null && title != null) { date.start?.let { lastMonth = it.monthValue }; add(title, date) }
                }
                else -> {
                    if (el.tagName() == "p" && el.parents().any { it.tagName() == "li" }) continue
                    if (el.select("li").size > (if (el.tagName() == "li") 1 else 0)) continue // elenchi annidati: si leggono le voci interne
                    val txt = el.text().trim()
                    if (txt.length > 160) continue
                    val m = DASH.matchEntire(txt) ?: PAREN.matchEntire(txt) ?: continue
                    val (a, b) = m.destructured
                    val d2 = dateWithYearGuess(b, ctx, today, lastMonth)
                    val d1 = if (d2 == null) dateWithYearGuess(a, ctx, today, lastMonth) else null
                    when {
                        d2 != null -> { d2.start?.let { lastMonth = it.monthValue }; add(a, d2) }
                        d1 != null -> { d1.start?.let { lastMonth = it.monthValue }; add(b, d1) }
                    }
                }
            }
        }
        return out
    }

    /** Come [parseDate], ma per "November 12" senza anno né intestazione deduce l'anno (quest'anno o il prossimo). */
    private fun dateWithYearGuess(t: String, ctx: Ctx, today: LocalDate, lastMonth: Int): Period? {
        parseDate(t, ctx)?.let { return it }
        if (ctx.year != null) return null
        val guess = Ctx(today.year, null)
        val p = parseDate(t, guess) ?: return null
        val s = p.start ?: return p
        return if (s.monthValue < lastMonth - 1 || s.isBefore(today.minusMonths(2))) parseDate(t, Ctx(today.year + 1, null)) else p
    }

}
