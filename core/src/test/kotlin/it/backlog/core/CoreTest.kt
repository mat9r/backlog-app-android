package it.backlog.core

import java.io.File
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoreTest {
    private val assets = File("../app/src/main/assets")

    @Test fun textHelpers() {
        assertEquals("pokemon leggende z a", fold("Pokémon Leggende: Z-A"))
        assertEquals("mario kart world", titleKey("Mario Kart™ World – Nintendo Switch 2 Edition").replace(Regex(" +$"), ""))
        assertEquals("elden ring", baseTitle("ELDEN RING Tarnished Edition"))
    }

    @Test fun importWebBackup() {
        val text = """{"app":"Il mio Backlog","versione":1,"obiettivo":"12","giochi":[
          {"id":"a1","titolo":"Hades","stato":"giocato","piattaforma":"PC","anno":"2020","ore":"31,5","voto":5,
           "copertina":"abc","copertinaUrl":"/_blob/abc","hltb":{"id":62941,"nome":"Hades","storia":22.5,"extra":48,"completo":95,"voto":93},
           "wl":false,"aggiunto":1731000000000,"bloccati":["titolo"]},
          {"id":"a1","titolo":"Hades II","piattaforma":"Switch 2","copertinaUrl":"https://img-eshop.cdn.nintendo.net/i/x.jpg","wl":true,"wlPrezzo":30},
          {"titolo":""}, 5
        ]}"""
        val r = parseBackup(text)
        assertEquals(12, r.obiettivo)
        assertEquals(2, r.giochi.size)
        assertEquals(2, r.scartati)
        val h = r.giochi[0]
        assertEquals(2020, h.anno); assertEquals(31.5, h.ore); assertNull(h.copertinaUrl); assertEquals(22.5, h.hltb?.storia)
        assertTrue(h.daCompletare)
        assertTrue(r.giochi[1].id != "a1")
        assertEquals("da-giocare", r.giochi[1].stato)
        val back = parseBackup(exportBackup(r.giochi, 12, "2026-11-26"))
        assertEquals(r.giochi.map { it.copy(daCompletare = false) }, back.giochi.map { it.copy(daCompletare = false) })
        assertEquals(r.giochi[1], gameFromJson(r.giochi[1].toJson()))
    }

    @Test fun catalogsLoadAndSearch() {
        val nin = Catalog.parseNintendo(File(assets, "catalogo.json").readText())
        val st = Catalog.parseSteam(File(assets, "steam.json").readText())
        val rt = Catalog.parseRetro(File(assets, "retro.json").readText())
        assertTrue(nin.size > 15000 && st.size > 100000 && rt.size > 30000)
        val cat = Catalog.of(nin, st, rt)
        val t0 = System.currentTimeMillis()
        val hits = cat.search("zelda tears", "Switch")
        println("ricerca: ${System.currentTimeMillis() - t0} ms -> ${hits.take(3).map { it.titolo + " / " + it.piattaforma }}")
        assertTrue(hits.isNotEmpty())
        val hades = cat.exact("Hades", "PC"); assertNotNull(hades); assertEquals("1145360", hades.steamId)
        val mario = cat.search("super mario bros 3", "Retro").first { it.piattaforma == "Retro" }
        assertTrue(mario.img.startsWith("https://raw.githubusercontent.com/libretro-thumbnails/"), mario.img)
        assertTrue(cat.exact("Super Mario Odyssey", "Switch")!!.img.startsWith("https://"))
    }

    @Test fun steamDates() {
        assertEquals(Period(LocalDate.of(2026, 12, 12), LocalDate.of(2026, 12, 12), "g"), Steam.parseDate("12 Dec, 2026"))
        assertEquals(LocalDate.of(2027, 3, 4), Steam.parseDate("Mar 4, 2027").start)
        assertEquals("m", Steam.parseDate("February 2027").prec)
        assertEquals(LocalDate.of(2027, 6, 30), Steam.parseDate("Q2 2027").end)
        assertEquals("a", Steam.parseDate("2027").prec)
        assertEquals("tba", Steam.parseDate("Coming soon").prec)
        val html = """<a href="x" class="search_result_row ds_collapse_flag" data-ds-appid="2622380"><div class="search_name"><span class="title">ELDEN RING NIGHTREIGN™</span></div><div class="search_released responsive_secondrow">30 May, 2025</div></a>"""
        val u = Steam.parseResultsHtml(html).single()
        assertEquals("ELDEN RING NIGHTREIGN", u.titolo); assertEquals("2622380", u.appid); assertEquals("30 May, 2025", u.dateText)
    }

    @Test fun releasesMerge() {
        val today = LocalDate.of(2026, 11, 26)
        val web = Releases.parseWeb(File(assets, "uscite.json").readText())
        assertTrue(web.uscite.size > 1000)
        val fresh = listOf(Uscita("Nuovo Gioco", "2026-12-10", "2026-12-10", "g", "", listOf("Switch 2"), listOf("Nintendo")))
        val merged = Releases.merge(web.uscite, fresh, setOf("Nintendo"), today)
        assertTrue(merged.none { "eShop" in it.fonti && it.fonti.size == 1 })
        assertTrue(merged.any { it.titolo == "Nuovo Gioco" })
        assertTrue(merged.any { "Levvvel" in it.fonti })
    }

    @Test fun hltbScoring() {
        val x = kotlinx.serialization.json.buildJsonObject { put("game_name", kotlinx.serialization.json.JsonPrimitive("Hades")) }
        assertEquals(3.0, HowLongToBeat.score("Hades", x))
        assertEquals(22.5, HowLongToBeat.ore(81000.0))
        assertTrue(HowLongToBeat.body("hades ii").contains("\"searchTerms\":[\"hades\",\"ii\"]"))
    }

    @Test fun nintendoDoc() {
        val d = NintendoEu.parseDoc(JSON.parseToJsonElement("""{"title":"Mario Kart™ World","dates_released_dts":["2025-06-05T00:00:00Z"],
          "publisher":"Nintendo","pretty_game_categories_txt":["Corse"],"image_url_sq_s":"//fs-prod-cdn.nintendo-europe.com/media/a.jpg",
          "system_names_txt":["Nintendo Switch 2"]}""") as kotlinx.serialization.json.JsonObject)!!
        assertEquals("Mario Kart World", d.titolo); assertTrue(d.switch2); assertTrue(!d.switch1)
        assertEquals("https://fs-prod-cdn.nintendo-europe.com/media/a.jpg", d.img); assertEquals("Corse", d.genere)
    }
}
