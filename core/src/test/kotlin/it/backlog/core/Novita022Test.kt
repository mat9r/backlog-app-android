package it.backlog.core

import it.backlog.core.Eshop.Companion.upgrade
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Novita022Test {
    private fun g(id: String, t: String, stato: Stato = Stato.DA_GIOCARE, pr: Int = 0, ore: Double? = null, stima: Double? = 10.0, wl: Boolean = false, pl: String = "Switch", formato: String = "") =
        Game(id, t, stato.key, pl, priorita = pr, ore = ore, stima = stima, wl = wl, formato = formato)
    private fun map(id: String, vararg mk: InteractiveMap.Marker, fonte: String = "galleria") = PersonalMap(id, "Mappa", "file:///x.jpg", fonte, listOf(InteractiveMap.Category("c", "Boss", "#fff")), mk.toList())
    private fun mk(id: String, t: String, link: String = "") = InteractiveMap.Marker(id, "c", 0.5, 0.5, t, link = link)

    // ---------- percorso
    @Test fun percorsoCatenaInOrdine() {
        val p = listOf("Alfa", "Beta", "Coda", "Diramazione", "Fine")
        val o = Percorsi.catena(p, mapOf("Alfa" to (null to "Beta"), "Beta" to ("Alfa" to "Coda"), "Coda" to ("Beta" to "Fine"), "Diramazione" to (null to "Fine"), "Fine" to ("Coda" to null)))
        assertEquals(listOf("Alfa", "Beta", "Coda", "Diramazione", "Fine"), o)
        assertNull(Percorsi.catena(p, mapOf("Alfa" to (null to "Beta"))))
        // un giro chiuso non blocca e non inventa un ordine
        assertNull(Percorsi.catena(listOf("A", "B", "C", "D"), mapOf("A" to (null to "B"), "B" to (null to "C"), "C" to (null to "D"), "D" to (null to "A"))))
    }
    @Test fun percorsoDaCapitoliETabelle() {
        val root = WikiHtml.root("""<div class="mw-parser-output"><h2><span class="mw-headline">Main Missions</span></h2><table><tr><th>N</th><th>Nome</th></tr>
            <tr><td>1</td><td><a href="/wiki/Primo" title="Primo">Primo</a></td></tr><tr><td>2</td><td><a href="/wiki/Secondo">Secondo</a></td></tr>
            <tr><td>3</td><td><a href="/wiki/Terzo">Terzo</a></td></tr><tr><td>4</td><td><a href="/wiki/Quarto">Quarto</a></td></tr></table>
            <h2><span class="mw-headline">Side Missions</span></h2><ul><li><a href="/wiki/Extra">Extra</a></li></ul></div>""", "https://x.wiki.gg", "/wiki/$1")
        assertEquals(listOf("Primo", "Secondo", "Terzo", "Quarto"), Percorsi.estrai(root, "Missions").map { it.titolo })
        val steps = WikiHtml.root((1..5).joinToString("", "<div class=\"mw-parser-output\">", "</div>") { "<h2><span class=\"mw-headline\" id=\"s$it\">Step $it: Zona $it</span></h2><p>testo</p>" }, "https://x.wiki.gg", "/wiki/$1")
        val l = Percorsi.estrai(steps, "Guide")
        assertEquals(listOf("Zona 1", "Zona 2", "Zona 3", "Zona 4", "Zona 5"), l.map { it.titolo }); assertEquals("Guide#Step 2: Zona 2", l[1].pagina)
    }
    @Test fun percorsoElenchiSiMissioniSingoleNo() {
        assertTrue(Percorsi.elenco("Main Quests in Tears of the Kingdom", listOf("The Legend of Zelda: Tears of the Kingdom")))
        assertTrue(Percorsi.elenco("MHW: Assigned Quests", listOf("Monster Hunter: World")))
        assertFalse(Percorsi.elenco("Grimm Troupe (Quest)", listOf("Hollow Knight")))
        assertFalse(Percorsi.elenco("Delicate Flower (Quest)", listOf("Hollow Knight")))
    }
    @Test fun percorsoCopreGliSpoilerERicordaLeTappe() {
        val p = Percorso("x", listOf(Tappa("a", "A", "A", fatto = true), Tappa("b", "B", "B"), Tappa("c", "C", "C"), Tappa("d", "D", "D"), Tappa("e", "Mia")))
        assertEquals("b", p.attuale?.id)
        assertEquals(listOf(true, true, true, false, true), p.tappe.map { p.visibile(it) })
        assertTrue(p.copy(spoiler = true).visibile(p.tappe[3]))
        val again = p.aggiornato(Percorso("x", listOf(Tappa("a2", "A", "A"), Tappa("z", "Z", "Z"))))
        assertEquals(listOf("A" to true, "Z" to false, "Mia" to false), again.tappe.map { it.titolo to it.fatto })
    }
    @Test fun unaSpuntaValeOvunque() {
        val d = GuideData(checklist = listOf(CheckItem("1", "Margit", pagina = "Margit, the Fell Omen")), mappe = listOf(map("m", mk("k1", "Margit, the Fell Omen"), mk("k2", "Seme"), mk("k3", "Seme"))),
            percorso = Percorso("p", listOf(Tappa("t", "Margit", "Margit, the Fell Omen"), Tappa("u", "Seme", "Seme"))))
        val x = d.segna("Margit, the Fell Omen", true)
        assertTrue(x.checklist[0].fatto); assertTrue(x.percorso!!.tappe[0].fatto); assertEquals(listOf("k1"), x.trovati["personale:m"])
        // due segnaposti con lo stesso nome: non si sa quale, quindi nessuno
        assertEquals(listOf("k1"), x.segna("Seme", true).trovati["personale:m"])
        val back = x.segna("Margit, the Fell Omen", false)
        assertFalse(back.checklist[0].fatto); assertEquals(emptyList(), back.trovati["personale:m"])
    }

    // ---------- eshop
    private val prices = """{"prices":[{"title_id":70010000003207,"sales_status":"onsale","regular_price":{"raw_value":"14.99"},"discount_price":{"raw_value":"7.49","start_datetime":"2027-01-01T14:00:00Z","end_datetime":"2027-01-15T22:59:59Z"}},{"title_id":70050000069198,"sales_status":"onsale","regular_price":{"raw_value":"0"}},{"title_id":70010000000001,"sales_status":"not_found"}]}"""
    @Test fun prezziEshop() {
        val l = Eshop.parsePrezzi(prices, "2027-01-02")
        assertEquals(7.49, l[0].prezzo); assertEquals(50, l[0].percento); assertEquals("2027-01-15", l[0].fineSconto)
        assertEquals(0.0, l[1].prezzo); assertFalse(l[2].inVendita); assertNull(l[2].prezzo)
        val old = PrezzoEshop("70010000003207", "HK", "l", 14.99, aggiornato = "2026-12-20", storico = listOf(PrezzoGiorno("2026-12-20", 14.99)))
        val n = old.con(l[0])
        assertEquals("HK", n.titolo); assertEquals(2, n.storico.size); assertTrue(n.minimoStorico); assertEquals(2, n.con(l[0]).storico.size)
        assertFalse(l[0].minimoStorico)
    }
    private fun v(t: String, vararg ids: String, s2: Boolean = false) = Eshop.Voce(t, ids.toList(), s2, !s2, "", "")
    @Test fun eshopSceglieIlGiocoGiusto() {
        val l = listOf(v("Splatoon 2", "70010000000001"), v("Splatoon 3", "70010000000002"), v("Splatoon 3: pass di espansione", "70050000000003"), v("Hades II – Nintendo Switch 2 Edition", "70010000000004", "70050000000005", s2 = true), v("Hades II", "70010000000006"))
        assertEquals("70010000000002", Eshop.scegli(l, "Splatoon 3", "Switch")?.nsuid?.first())
        assertEquals("70010000000004", Eshop.scegli(l, "Hades II", "Switch 2")?.nsuid?.first())
        assertEquals("70010000000006", Eshop.scegli(l, "Hades II", "Switch")?.nsuid?.first())
        assertNull(Eshop.scegli(l, "Splatoon", "Switch"))
    }
    @Test fun upgradeDeiGiochiPosseduti() {
        val e = listOf(v("Kirby e la terra perduta – Nintendo Switch 2 Edition + Il mondo astrale", "70010000096830", "70050000056804", s2 = true), v("Hades II – Nintendo Switch 2 Edition", "70010000000004", "70050000000005", s2 = true))
        assertEquals("70050000056804", Eshop.upgradeDi(g("1", "Kirby e la terra perduta"), e)?.upgrade)
        assertNull(Eshop.upgradeDi(g("1", "Hades"), e)); assertNull(Eshop.upgradeDi(g("1", "Hades II", wl = true), e)); assertNull(Eshop.upgradeDi(g("1", "Hades II", pl = "Switch 2"), e))
    }
    @Test fun doveConviene() {
        fun us(n: Double?, u: Double?) = UsatoResult("x", "t", "Switch", n?.let { Nuovo(it, "Amazon", "l") }, emptyList(), u, false, "", emptyMap())
        fun es(p: Double) = PrezzoEshop("1", "t", pieno = p)
        assertEquals(Conviene.Dove.USATO, Conviene.dove(es(59.99), us(49.9, 30.0))?.dove)
        assertEquals(Conviene.Dove.NUOVO, Conviene.dove(es(59.99), us(32.0, 30.0))?.dove)
        assertTrue("rivendere" in Conviene.dove(es(20.0), us(22.0, null))!!.testo)
        assertNull(Conviene.dove(es(20.0), null))
    }

    // ---------- game pass e valore
    @Test fun gamePass() {
        val c = CatalogoGamePass("x", mapOf("1" to "Hades II (Game Preview)", "2" to "Gears 5", "3" to "Ori and the Will of the Wisps", "4" to "Persona 3 Reload"), setOf("3"))
        assertNotNull(c.cerca("Hades II")); assertNull(c.cerca("Hades")); assertTrue(c.cerca("Ori and the Will of the Wisps")!!.staPerUscire); assertNull(c.cerca("Persona 5"))
    }
    @Test fun valoreDaAnnunci() {
        fun r(s: String, p: Double, t: String = "Metroid Dread switch", cash: Double? = null) = UsatoSearch.Raw(s, t, p, null, "", "l$p$s", contanti = cash)
        val m = g("1", "Metroid Dread", formato = "Fisico")
        val x = Valore.stima(m, listOf(r("Subito", 30.0), r("Subito", 25.0), r("Subito", 35.0), r("Subito", 60.0), r("CEX", 38.0, cash = 18.0), r("Subito", 5.0, "Metroid Dread solo custodia")), "2027-01-01")!!
        assertEquals(25.0, x.stima); assertEquals(4, x.annunci); assertEquals(18.0, x.cexContanti)
        assertNull(Valore.stima(m, listOf(r("Subito", 30.0)), "x"))
        val down = Valore("a", 40.0, 5, storico = listOf(PrezzoGiorno("a", 40.0))).con(Valore("b", 30.0, 5)); assertEquals(25, down.calo())
        assertTrue(Valore.rivendibile(m)); assertFalse(Valore.rivendibile(m.copy(formato = "Digitale")))
    }

    // ---------- regista
    private val oggi = LocalDate.of(2027, 1, 1)
    @Test fun registaPrimaGliIniziatiPoiPriorita() {
        val p = Regista.piano(listOf(g("a", "A", pr = 1), g("b", "B", pr = 3), g("c", "C", Stato.IN_CORSO, ore = 4.0), g("d", "D", Stato.GIOCATO)), 7.0, oggi)
        assertEquals(listOf("C", "B", "A"), p.turni.map { it.gioco.titolo })
        assertEquals(6.0, p.turni[0].ore); assertEquals(LocalDate.of(2027, 1, 6), p.turni[0].giocaFino); assertEquals(LocalDate.of(2027, 1, 7), p.turni[1].dal)
        assertEquals(p.turni.last().giocaFino, p.finito)
        // le ore registrate con le sessioni accorciano da sole il programma
        assertEquals(2.0, Regista.piano(listOf(g("c", "C", Stato.IN_CORSO, ore = 4.0)), 7.0, oggi, mapOf("c" to 8.0)).turni[0].ore)
    }
    @Test fun registaPreparaLUscita() {
        val games = listOf(g("a", "Lungo", pr = 3, stima = 60.0), g("b", "Corto", pr = 2, stima = 8.0), g("c", "Iniziato", Stato.IN_CORSO, stima = 10.0), g("w", "Atteso", wl = true, stima = 20.0), g("z", "Altro", wl = true))
        val p = Regista.piano(games, 7.0, oggi, uscite = mapOf("w" to (LocalDate.of(2027, 1, 22) to true)))
        assertEquals(listOf("Iniziato", "Corto", "Atteso", "Lungo"), p.turni.map { it.gioco.titolo }); assertTrue(p.turni[2].attesa)
        assertEquals("Esce il 22 gennaio: chiudi prima Iniziato e avrai tempo anche per Corto.", p.attese[0].testo)
        assertTrue(p.acquisti.single { it.gioco.id == "z" }.aspetta); assertTrue("Non ora" in p.acquisti[0].testo)
        val late = Regista.piano(listOf(g("c", "Iniziato", Stato.IN_CORSO, stima = 50.0), games[3]), 7.0, oggi, uscite = mapOf("w" to (LocalDate.of(2027, 1, 22) to true)))
        assertFalse(late.attese[0].inTempo); assertTrue("servirebbero 17 ore" in late.attese[0].testo, late.attese[0].testo)
    }
    @Test fun registaNonSiBloccaSenzaDati() {
        assertEquals(0, Regista.piano(emptyList(), 0.0, oggi).turni.size)
        val p = Regista.piano((1..200).map { g("$it", "G$it", stima = null) }, 5.0, oggi); assertTrue(p.turni.size in 10..60); assertTrue(p.fuori > 100); assertNull(p.finito)
    }

    // ---------- foto
    private fun cerca(all: List<String>): (String) -> List<CatalogHit> = { q -> all.filter { Foto.somiglia(q, it) > 0.5 }.map { CatalogHit(it, "Switch", fonte = "x") } }
    @Test fun scaffaleFotografato() {
        val cat = cerca(listOf("Splatoon 2", "Splatoon 3", "The Legend of Zelda: Breath of the Wild", "Metroid Dread", "Inside", "Super Mario Odyssey"))
        val r = Foto.giochi(listOf("NINTENDO SWITCH", "SPLAT00N 3", "The Legend of Zelda", "Breath of the Wild", "METROlD DREAD", "Inslde out", "PEGI", "12").map { RigaFoto(it) }, cat).map { it.hit.titolo }
        assertEquals(listOf("Splatoon 3", "The Legend of Zelda: Breath of the Wild", "Metroid Dread"), r)
    }
    @Test fun fotoDorsi() {
        val cat = cerca(listOf("Splatoon 2", "Splatoon 3", "Pikmin 3", "Pikmin 4", "Metroid Dread", "Mario Kart World", "Nintendo Switch Sports", "Kirby e la terra perduta"))
        val r = Foto.giochi(listOf("NINTENDO SWITCH SPLAT0ON 3", "Pikmin4", "NINTENDO SWITCH METROID DREAD", "NINTENDO SWITCH 2 Mario Kart World", "Nintendo Switch Sports", "Kirby e la terra perduta NINTENDO SWITCH").map { RigaFoto(it) }, cat).map { it.hit.titolo }
        assertEquals(setOf("Splatoon 3", "Pikmin 4", "Metroid Dread", "Mario Kart World", "Nintendo Switch Sports", "Kirby e la terra perduta"), r.toSet())
        assertEquals("Margit", Foto.nomeProprio("Margit, Presagio Caduto")); assertEquals("Godrick", Foto.nomeProprio("Godrick l'Innestato")); assertEquals("Margit", Foto.nomeProprio("Margit il Presagio implacabile"))
        assertEquals(null, Foto.nomeProprio("Spada Suprema"))
    }

    @Test fun schermoInquadrato() {
        val names = listOf("Malenia, Blade of Miquella", "Limgrave", "Margit, the Fell Omen", "Club", "Torrent (Horse)")
        val l = listOf(RigaFoto("Malenia, Blade of Miquel1a", 40f), RigaFoto("Benvenuto a Limgrave, viandante.", 12f), RigaFoto("HP 120", 9f))
        assertEquals(listOf("Malenia, Blade of Miquella", "Limgrave"), Foto.conosciuti(l, names).map { it.nome })
        assertEquals("Malenia, Blade of Miquel1a", Foto.frasi(l).first())
    }

    // ---------- mappe della comunità
    @Test fun mappaCondivisa() {
        val m = map("a", mk("k", "Boss"), fonte = "https://static.wikia.nocookie.net/x.png").copy(wiki = "https://x.fandom.com/api.php", origine = "X Wiki: Mappa")
        assertNull(MappaComune.vietata(m)); assertNotNull(MappaComune.vietata(m.copy(fonte = "pagina:mapgenie.io"))); assertNotNull(MappaComune.vietata(m.copy(fonte = "https://cdn.mapgenie.io/x.png"))); assertNotNull(MappaComune.vietata(m.copy(segnaposti = emptyList())))
        val c = MappaComune.da(m, "Elden Ring", "Mat", "", ""); assertEquals("elden-ring~mappa.json", c.nomeFile)
        val back = MappaComune.leggi(JSON.encodeToString(MappaComune.serializer(), c))!!
        val p = back.personale("z", "file:///y"); assertEquals(m.segnaposti, p.segnaposti); assertEquals("X Wiki: Mappa", p.origine); assertEquals(m.fonte, p.fonte)
        assertNull(MappaComune.leggi("{}")); assertNull(MappaComune.leggi("ciao"))
        assertNull(MappaComune.leggi(JSON.encodeToString(MappaComune.serializer(), c.copy(immagineUrl = "http://x/y.png"))))
    }
    @Test fun elencoDellaComunita() {
        val l = MappeComuni.parseElenco("""[{"name":"elden-ring~limgrave.json","size":1200,"download_url":"https://raw.githubusercontent.com/a/b/mappe/mappe/elden-ring~limgrave.json"},{"name":"README.md","download_url":"x"},{"name":"a~b.json","download_url":"https://evil.example/a"}]""")
        assertEquals(1, l.size); assertEquals("Limgrave", l[0].nome); assertEquals(1, MappeComuni.per(l, listOf("ELDEN RING")).size); assertEquals(0, MappeComuni.per(l, listOf("Hades")).size)
    }
}
