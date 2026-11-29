package it.backlog.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsatoEditorialTest {
    private val g = Game(id = "z", titolo = "The Legend of Zelda: Tears of the Kingdom", piattaforma = "Switch", wlPrezzo = 35.0)

    @Test fun euro() {
        assertEquals(24.9, UsatoSearch.euro("24,90 €")); assertEquals(1234.5, UsatoSearch.euro("€ 1.234,50"))
        assertEquals(24.9, UsatoSearch.euro("24.9")); assertEquals(1234.0, UsatoSearch.euro("1234")); assertEquals(35.0, UsatoSearch.euro("35"))
    }

    @Test fun parsers() {
        val cex = """{"response":{"ack":"Success","data":{"boxes":[
          {"boxId":"045496590444","boxName":"Legend Of Zelda: Tears Of The Kingdom","categoryFriendlyName":"Switch Giochi","sellPrice":38,"outOfStock":0},
          {"boxId":"x","boxName":"Zelda Tears PS","categoryFriendlyName":"PlayStation 5","sellPrice":10}]}}}"""
        val c = UsatoSearch.parseCex(cex); assertEquals(1, c.size); assertEquals(38.0, c[0].prezzo)
        val subito = """<html><body><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"initialState":{"items":{"list":[
          {"item":{"subject":"Zelda Tears of the Kingdom Switch","urls":{"default":"https://www.subito.it/videogiochi/zelda-1.htm"},
           "features":{"/price":{"values":[{"key":"30","value":"30 €"}]},"/item_condition":{"values":[{"key":"20","value":"Ottime condizioni"}]}}}},
          {"item":{"subject":"Cerco Zelda Tears of the Kingdom","urls":{"default":"https://www.subito.it/videogiochi/cerco-2.htm"},"features":{"/price":{"values":[{"key":"1"}]}}}}
        ]}}}}}</script></body></html>"""
        val s = UsatoSearch.parseSubito(subito); assertEquals(2, s.size); assertEquals("Ottime condizioni", s[0].condizioni)
        val vinted = """{"items":[{"id":9,"title":"Zelda Tears of the Kingdom","price":{"amount":"25.0","currency_code":"EUR"},
          "total_item_price":{"amount":"26.95"},"status":"Ottime","url":"https://www.vinted.it/items/9-zelda"}]}"""
        val v = UsatoSearch.parseVinted(vinted); assertEquals(26.95, v[0].prezzo)
        val amazon = """<html><head><title>Amazon.it : zelda</title></head><body>
          <div data-component-type="s-search-result" data-asin="B0BX7JPJW4"><h2><span>The Legend of Zelda: Tears of the Kingdom - Nintendo Switch</span></h2>
          <span class="a-price"><span class="a-offscreen">49,99 €</span></span></div></body></html>"""
        val a = UsatoSearch.parseAmazon(amazon); assertEquals(49.99, a[0].prezzo); assertEquals("https://www.amazon.it/dp/B0BX7JPJW4", a[0].link)

        val r = UsatoSearch.evaluate(g, c + s + v + a + listOf(
            UsatoSearch.Raw("Vinted", "Zelda Tears of the Kingdom Switch 2 Edition", 40.0, null, "", "https://x/1"),
            UsatoSearch.Raw("Subito", "Amiibo Zelda Tears of the Kingdom", 20.0, null, "", "https://x/2"),
        ), mapOf("CEX" to "ok"), "2026-11-29")
        assertEquals(listOf("Vinted", "Subito", "CEX"), r.offerte.map { it.sito })
        assertEquals(30.45, r.migliore); assertTrue(r.sottoSoglia); assertEquals(49.99, r.nuovo?.prezzo)
        assertTrue(r.consiglio.contains("risparmi"), r.consiglio)
    }

    @Test fun relevance() {
        assertTrue(UsatoSearch.relevant("Super Mario Odyssey", "super mario odyssey nintendo switch come nuovo"))
        assertTrue(!UsatoSearch.relevant("Super Mario Odyssey", "super mario party"))
    }

    @Test fun editorialDates() {
        val c = Editorial.Ctx(2026, null)
        assertEquals(LocalDate.of(2026, 11, 12), Editorial.parseDate("November 12th", c)?.start)
        assertEquals(LocalDate.of(2027, 1, 7), Editorial.parseDate("January 7th, 2027", c)?.start)
        assertEquals("m", Editorial.parseDate("December 2026", c)?.prec)
        assertEquals("q", Editorial.parseDate("Spring 2027", c)?.prec)
        assertEquals("tba", Editorial.parseDate("TBA", c)?.prec)
        assertNull(Editorial.parseDate("Mario Kart World", c))
        assertNull(Editorial.parseDate("Marathon", c))
    }

    @Test fun editorialPages() {
        val today = LocalDate.of(2026, 11, 29)
        val table = """<article><h2>2026</h2><table><tr><th>Game</th><th>Date</th></tr>
          <tr><td>Metroid Prime 4: Beyond</td><td>December 4th</td></tr>
          <tr><td>Pokémon Champions</td><td>TBA</td></tr></table>
          <h2>2027</h2><ul><li>Fire Emblem: Fortune's Weave – February 12th</li><li>Splatoon Raiders (Q2 2027)</li><li>Una frase qualsiasi senza data</li></ul></article>"""
        val u = Editorial.parse(table, "Switch 2", "Nintendo Life", today)
        assertEquals(listOf("Metroid Prime 4: Beyond", "Pokémon Champions", "Fire Emblem: Fortune's Weave", "Splatoon Raiders"), u.map { it.titolo })
        assertEquals("2026-12-04", u[0].inizio); assertEquals("2027-02-12", u[2].inizio); assertEquals("q", u[3].precisione)
        val lv = """<main><h2>December 2026</h2><table><tr><td>Game X</td><td>PC</td><td>3</td></tr></table>
          <h2>January 2027</h2><table><tr><td>Game Y</td><td>15</td></tr></table></main>"""
        val p = Editorial.parse(lv, "PC", "Levvvel", today)
        assertEquals(listOf("2026-12-03", "2027-01-15"), p.map { it.inizio })
    }
}
