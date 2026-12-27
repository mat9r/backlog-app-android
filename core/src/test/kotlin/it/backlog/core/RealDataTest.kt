package it.backlog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Casi presi da wiki vere (dicembre 2026), ridotti all'essenziale. */
class RealDataTest {
    // eldenring.wiki.gg: "crs" come oggetto, ordine xy, origine in basso a sinistra, più sfondi legati ai segnaposti con "bg:"
    private val erWikiGg = """
        {"crs":{"order":"xy","topLeft":[9645,9119],"bottomRight":[0,0]},
         "backgrounds":[{"name":"The Lands Between","image":"A.webp","associatedLayer":"Layer_TLB"},
                        {"name":"Great Underground Rivers","image":"B.webp","associatedLayer":"Layer_GUGR"}],
         "groups":{"PlaceNameLimgrave":{"name":"Limgrave","fillColor":"#fff"}},
         "markers":{"PlaceNameLimgrave bg:Layer_TLB":[{"x":2550,"y":2188,"name":"Limgrave"}],
                    "Cave bg:Layer_GUGR":[{"x":3000,"y":5000,"name":"Siofra"}]}}
    """.trimIndent()

    @Test fun dataMapsCrsObject() {
        val m = InteractiveMap.parseDataMap("Map:ELDEN RING", erWikiGg)
        assertEquals(2, m.backgrounds.size)
        val surface = m.withBackground(0, m.markers)
        assertEquals(listOf("Limgrave"), surface.markers.map { it.title })
        val mk = surface.markers[0]
        // Limgrave sta in basso a sinistra della mappa: x ≈ 0.26, y dall'alto ≈ 0.76
        assertEquals(0.264, surface.fx(mk), 0.01)
        assertEquals(0.76, surface.fy(mk), 0.01)
        assertTrue(surface.inside(mk))
        assertEquals(listOf("Siofra"), m.withBackground(1, m.markers).markers.map { it.title })
    }

    // ark.wiki.gg: nessun "crs" (vale 0–100), secondo sfondo con "at" diverso
    @Test fun dataMapsDefaultCrsAndAt() {
        val json = """{"backgrounds":[{"name":"Drawn","image":"A.jpg"},{"name":"Topo","image":"B.jpg","at":[[7.2,7.2],[92.8,92.8]]}],
            "markers":{"crate":[{"lat":50,"lon":50,"name":"c"}]}}"""
        val m = InteractiveMap.parseDataMap("Data:Maps/X", json)
        val a = m.withBackground(0, m.markers); val b = m.withBackground(1, m.markers)
        assertEquals(listOf(0.0, 0.0, 100.0, 100.0), a.bounds)
        assertEquals(0.5, a.fx(a.markers[0]), 1e-9)
        assertEquals(0.5, b.fx(b.markers[0]), 1e-9)
        assertEquals(listOf(7.2, 7.2, 92.8, 92.8), b.bounds)
    }

    // Fandom: i segnaposti usano "id" della categoria (non "listId"), origine in basso a sinistra
    @Test fun fandomCategoryIdsAndOrigin() {
        val json = """{"mapImage":"M.jpg","coordinateOrder":"xy","origin":"bottom-left","mapBounds":[[0,0],[1000,500]],
            "categories":[{"id":"37","listId":4,"name":"Boss","color":"#f00"}],
            "markers":[{"categoryId":"37","position":[250,100],"popup":{"title":"T","link":{"url":"[[Pagina]]"}}}]}"""
        val m = InteractiveMap.parse("Map:X", json)
        assertEquals("37", m.categories[0].id)
        assertEquals(0.25, m.fx(m.markers[0]), 1e-9)
        assertEquals(0.8, m.fy(m.markers[0]), 1e-9)
        assertEquals("Pagina", m.markers[0].link)
    }

    @Test fun markersOutsideAreNotShown() {
        val json = """{"mapImage":"M.jpg","coordinateOrder":"xy","mapBounds":[[0,0],[100,100]],"categories":[],
            "markers":[{"categoryId":"1","position":[50,50]},{"categoryId":"1","position":[50,50]},{"categoryId":"1","position":[50,50]},
                       {"categoryId":"1","position":[50,50]},{"categoryId":"1","position":[5000,50]}]}"""
        val m = InteractiveMap.parse("Map:X", json)
        assertEquals(4, m.shown.size)
    }

    @Test fun acronyms() {
        assertTrue(GuideTopics.acronymMatches("MHST3", listOf("Monster Hunter Stories 3: Twisted Reflection")))
        assertTrue(GuideTopics.acronymMatches("XC3", listOf("Xenoblade Chronicles 3")))
        assertTrue(!GuideTopics.acronymMatches("XC2", listOf("Xenoblade Chronicles 3")))
        assertTrue(!GuideTopics.acronymMatches("MHGU", listOf("Monster Hunter Wilds")))
        assertTrue(GuideTopics.acronymMatches("MHWilds", listOf("Monster Hunter Wilds")))
    }

    @Test fun topicsOnSeriesWikis() {
        val cats = listOf("Bosses" to 277, "Bosses in Tears of the Kingdom" to 21, "Bosses in Breath of the Wild" to 15, "Quest Items" to 76,
            "Quests in Tears of the Kingdom" to 13, "Side Quests in Tears of the Kingdom" to 29)
        val f = GuideTopics.find(cats, listOf("The Legend of Zelda: Tears of the Kingdom")).associateBy { it.topic.key }
        assertEquals("Bosses in Tears of the Kingdom", f["boss"]?.category)
        assertTrue(f["missioni"]?.category?.contains("Tears of the Kingdom") == true)
        val mh = listOf("MHST2 Monsters" to 144, "MHST3 Monsters" to 106, "Monsters" to 574, "MHWilds Monsters" to 59, "MHW Monsters" to 75, "MHW NPCs" to 17)
        assertEquals("MHST3 Monsters", GuideTopics.find(mh, listOf("Monster Hunter Stories 3: Twisted Reflection")).first { it.topic.key == "mostri" }.category)
        val wilds = GuideTopics.find(mh, listOf("Monster Hunter Wilds")).associateBy { it.topic.key }
        assertEquals("MHWilds Monsters", wilds["mostri"]?.category)
        assertTrue(wilds["personaggi"] == null)   // "MHW NPCs" è di World
        val hk = listOf("Quests (Hollow Knight)" to 7, "Bosses (Silksong)" to 49, "Enemy NPCs" to 150)
        val s = GuideTopics.find(hk, listOf("Hollow Knight: Silksong")).associateBy { it.topic.key }
        assertEquals("Bosses (Silksong)", s["boss"]?.category)
        assertTrue(s["missioni"] == null)
        assertEquals("Enemy NPCs", GuideTopics.find(listOf("Enemy NPCs" to 150, "NPCs" to 20), listOf("Terraria")).first { it.topic.key == "mostri" }.category)
    }

    @Test fun similarity() {
        assertEquals(1.0, titleSimilarity("Leggende Pokémon: Z-A", "Pokémon Leggende: Z-A"), 1e-9)
        assertEquals(0.0, titleSimilarity("Hades", "Hades II"), 1e-9)
        assertTrue(titleSimilarity("Hollow Knight: Silksong", "Hollow Knight Silksong") > 0.99)
    }
}
