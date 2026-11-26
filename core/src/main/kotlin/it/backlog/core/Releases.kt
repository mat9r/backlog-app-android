package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.time.LocalDate

/**
 * Calendario delle uscite di PC, Switch e Switch 2.
 * Fonti online, lette dal telefono: sito Nintendo Europa (Switch e Switch 2) e pagina "In arrivo" di Steam (PC).
 * L'app parte con l'ultimo calendario della versione web (che includeva anche Nintendo Life e Levvvel); a ogni
 * aggiornamento le uscite delle fonti online sostituiscono quelle vecchie, e del vecchio calendario restano solo
 * le uscite future che le fonti online non hanno.
 */
object Releases {

    private val BIG = Regex(
        "(?i)nintendo|square enix|capcom|sega|bandai|konami|ubisoft|electronic arts|take-two|2k|warner|microsoft|xbox|bethesda|" +
            "devolver|annapurna|team17|koei|tecmo|atlus|marvelous|nis america|nippon ichi|thq|plaion|deep silver|focus|nacon|" +
            "bigben|kalypso|paradox|raw fury|humble|curve|xseed|aksys|spike chunsoft|level-5|hamster|limited run|gearbox|" +
            "cd projekt|embracer|playism|dotemu|hi-rez|fellow traveller|wired productions|private division|505 games|" +
            "kadokawa|arc system|idea factory|pqube|skybound|mojang|activision|square",
    )

    /** uscite.json della versione web: {aggiornato, uscite: [[titolo, inizio, fine, prec, etichetta, "PC|Switch", "fonti", minore]]} */
    fun parseWeb(text: String): UsciteData {
        val o = JSON.parseToJsonElement(text) as JsonObject
        val list = (o["uscite"] as JsonArray).mapNotNull { el ->
            val r = el as? JsonArray ?: return@mapNotNull null
            fun s(i: Int) = (r.getOrNull(i) as? JsonPrimitive)?.content.orEmpty()
            Uscita(
                titolo = s(0), inizio = s(1), fine = s(2), precisione = s(3).ifEmpty { "tba" }, etichetta = s(4),
                piattaforme = s(5).split('|').filter { it.isNotEmpty() },
                fonti = s(6).split('|').filter { it.isNotEmpty() },
                minore = (r.getOrNull(7) as? JsonPrimitive)?.intOrNull == 1,
            )
        }
        return UsciteData((o["aggiornato"] as? JsonPrimitive)?.content.orEmpty(), list)
    }

    fun fromNintendo(docs: List<NintendoEu.Doc>, today: LocalDate): List<Uscita> = docs.mapNotNull { d ->
        val date = d.data ?: return@mapNotNull null
        val plats = buildList { if (d.switch1 || !d.switch2) add("Switch"); if (d.switch2) add("Switch 2") }
        // Date molto lontane sul sito Nintendo indicano "da annunciare"
        if (date.year >= 2090) {
            Uscita(d.titolo, "", "", "tba", "Da annunciare", plats, listOf("Nintendo"), minore = !BIG.containsMatchIn(d.editore), img = d.img)
        } else {
            val minor = !date.isAfter(today) && !BIG.containsMatchIn(d.editore)
            Uscita(d.titolo, date.toString(), date.toString(), "g", "", plats, listOf("Nintendo"), minor, d.img)
        }
    }

    fun fromSteam(items: List<Steam.Upcoming>): List<Uscita> = items.map { u ->
        val p = Steam.parseDate(u.dateText)
        Uscita(u.titolo, p.start?.toString().orEmpty(), p.end?.toString().orEmpty(), p.prec, p.label, listOf("PC"), listOf("Steam"), false, u.img)
    }

    /**
     * Unisce le uscite: [fresh] (dalle fonti online appena lette) ha la precedenza; da [old] si tengono le uscite
     * delle fonti che non sono state rilette ([refreshedSources]) e solo se non sono ancora passate da più di 200 giorni.
     */
    fun merge(old: List<Uscita>, fresh: List<Uscita>, refreshedSources: Set<String>, today: LocalDate): List<Uscita> {
        val byKey = LinkedHashMap<String, Uscita>()
        fun k(u: Uscita, p: String) = titleKey(u.titolo) + "|" + p
        for (u in fresh) for (p in u.piattaforme) {
            val prev = byKey[k(u, p)]
            if (prev == null) byKey[k(u, p)] = u.copy(piattaforme = listOf(p))
        }
        val limit = today.minusDays(200)
        for (u in old) {
            // "eShop" (vecchio calendario) e "Nintendo" (sito Nintendo) sono la stessa fonte ufficiale
            val covered = u.fonti.isNotEmpty() && u.fonti.all { (if (it == "eShop") "Nintendo" else it) in refreshedSources }
            if (covered) continue
            val end = u.fine.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (end != null && end.isBefore(limit)) continue
            for (p in u.piattaforme) if (k(u, p) !in byKey) byKey[k(u, p)] = u.copy(piattaforme = listOf(p))
        }
        // stesso gioco, stessa data su più piattaforme -> una sola riga
        val rows = LinkedHashMap<String, Uscita>()
        for (u in byKey.values) {
            val rk = titleKey(u.titolo) + "|" + u.inizio + "|" + u.precisione
            val r = rows[rk]
            rows[rk] = if (r == null) u else r.copy(
                piattaforme = (r.piattaforme + u.piattaforme).distinct().sortedBy { PIATTAFORME.indexOf(it) },
                fonti = (r.fonti + u.fonti).distinct(),
                minore = r.minore && u.minore,
                img = r.img.ifEmpty { u.img },
            )
        }
        return rows.values.sortedWith(compareBy<Uscita>({ it.fine.ifEmpty { "9999" } }, { it.inizio.ifEmpty { "9999" } }, { it.titolo.lowercase() }))
    }
}
