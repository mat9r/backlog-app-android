package it.backlog.core

import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuideTest {
    private fun obj(s: String) = JSON.parseToJsonElement(s) as JsonObject

    @Test fun fandomHtml() {
        val html = """<div class="mw-parser-output">
          <aside class="portable-infobox"><h2 class="pi-title">Hornet</h2>
            <figure class="pi-image"><a><img src="data:image/gif;base64,x" data-src="https://static.wikia.nocookie.net/hollowknight/images/a/a1/Hornet.png/revision/latest?cb=1" width="270"></a></figure>
            <div class="pi-data"><h3 class="pi-data-label">Posizione</h3><div class="pi-data-value"><a href="/wiki/Greenpath">Greenpath</a></div></div>
            <div class="pi-data"><h3 class="pi-data-label">Salute</h3><div class="pi-data-value">225</div></div></aside>
          <p><b>Hornet</b> is a <a href="/wiki/Boss" title="Boss">boss</a> in <i>Hollow Knight</i>.<sup class="reference">[1]</sup></p>
          <div class="mw-heading mw-heading2"><h2 id="Strategy">Strategy</h2><span class="mw-editsection">[edit]</span></div>
          <ul><li>Dodge the <a href="/wiki/Needle_(attack)">needle</a><ul><li>Jump over it</li></ul></li><li>See <a href="https://example.com/x">video</a></li></ul>
          <h2><span class="mw-headline" id="Empty">Empty</span></h2>
          <figure typeof="mw:File/Thumb"><a><img src="//static.wikia.nocookie.net/hk/images/b.png" width="300"></a><figcaption>Arena</figcaption></figure>
          <table class="wikitable"><tr><th>Attack</th><th>Damage</th></tr><tr><td>Lunge</td><td>1</td></tr></table>
          <table class="navbox"><tr><td>nav</td></tr></table>
          <h2>Trivia</h2><p>Text</p>
        </div>"""
        val b = WikiHtml.parse(html)
        val ib = b[0] as Block.Infobox
        assertEquals("Hornet", ib.title); assertTrue(ib.image!!.startsWith("https://static.wikia.nocookie.net/"))
        assertEquals("Posizione", ib.rows[0].first); assertEquals(Rich.Kind.WIKI_LINK, ib.rows[0].second.spans[0].kind)
        val p = b[1] as Block.Para
        assertEquals("Hornet is a boss in Hollow Knight.", p.rich.text)
        assertTrue(p.rich.spans.any { it.kind == Rich.Kind.WIKI_LINK && it.target == "Boss" })
        assertEquals(Block.Heading(2, "Strategy"), b[2])
        val bullets = b.filterIsInstance<Block.Bullet>()
        assertEquals(listOf(0, 1, 0), bullets.map { it.depth })
        assertEquals("Needle (attack)", bullets[0].rich.spans.first { it.kind == Rich.Kind.WIKI_LINK }.target)
        assertEquals(Rich.Kind.WEB_LINK, bullets[2].rich.spans[0].kind)
        // "Empty" ha sotto un'immagine: resta; la navbox sparisce
        assertTrue(b.any { it is Block.Image && it.caption == "Arena" && it.url.startsWith("https://") })
        assertEquals(2, (b.first { it is Block.Table } as Block.Table).rows.size)
        assertTrue(b.none { it is Block.Para && it.rich.text == "nav" })
        assertTrue(b.none { it is Block.Para && it.rich.text.contains("[edit]") })
    }

    @Test fun links() {
        assertEquals(Rich.Kind.WIKI_LINK to "Città delle Lacrime", WikiHtml.link("/wiki/Citt%C3%A0_delle_Lacrime"))
        assertNull(WikiHtml.link("/wiki/File:Map.png")); assertNull(WikiHtml.link("#cite"))
        assertEquals("https://hollowknight.fandom.com/api.php", MediaWiki.fandom("hollowknight"))
        assertEquals("https://zelda.fandom.com/it/api.php", MediaWiki.fandom("zelda/it"))
        assertEquals("https://zelda.fandom.com/it/api.php", MediaWiki.apiCandidates("https://zelda.fandom.com/it/wiki/Link")[0])
        assertEquals(listOf("https://stardewvalleywiki.com/api.php", "https://stardewvalleywiki.com/w/api.php"), MediaWiki.apiCandidates("stardewvalleywiki.com/Fishing"))
    }

    @Test fun interactiveMap() {
        val json = """{"mapImage":"Hallownest Map.png","coordinateOrder":"xy","origin":"top-left","mapBounds":[[0,0],[2000,1000]],
          "categories":[{"listId":1,"name":"Bosses","color":"#ff0000"},{"listId":2,"name":"Charms","color":"#00ff00"}],
          "markers":[{"categoryId":"1","position":[500,250],"id":"hornet","popup":{"title":"Hornet","description":"<b>Boss</b> fight","link":{"url":"Hornet","label":"Wiki"}}},
                     {"categoryId":"2","position":[2000,1000],"popup":{"title":"Charm"}}]}"""
        val m = InteractiveMap.parse("Map:Hallownest", json)
        assertEquals("Hallownest", m.title); assertEquals(2, m.categories.size); assertEquals("1", m.categories[0].id)
        assertEquals(0.25, m.fx(m.markers[0])); assertEquals(0.25, m.fy(m.markers[0]))
        assertEquals("Boss fight", m.markers[0].description); assertEquals("Hornet", m.markers[0].link); assertEquals("m1", m.markers[1].id)
        val yx = InteractiveMap.parse("Map:B", """{"mapImage":"b.png","origin":"bottom-left","mapBounds":[[0,0],[100,200]],"categories":[],
          "markers":[{"categoryId":"1","position":[25,50],"popup":{"title":"X"}}]}""")
        // ordine "yx" (predefinito): position = [y, x]; origine in basso: la y si ribalta
        assertEquals(0.25, yx.fx(yx.markers[0])); assertEquals(0.75, yx.fy(yx.markers[0]))
    }

    @Test fun wikidataPick() {
        val ents = obj("""{"entities":{
          "Q1":{"labels":{"en":{"value":"Hollow Knight: Silksong"}},"claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q7889"}}}}]}},
          "Q2":{"labels":{"en":{"value":"Hollow Knight"}},"sitelinks":{"itwiki":{"title":"Hollow Knight"},"enwiki":{"title":"Hollow Knight"}},
            "claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q7889"}}}}],"P4073":[{"mainsnak":{"datavalue":{"value":"hollowknight"}}}],
              "P6262":[{"mainsnak":{"datavalue":{"value":"hollowknight:Hollow_Knight"}}}],"P1733":[{"mainsnak":{"datavalue":{"value":"367520"}}}]}},
          "Q3":{"labels":{"en":{"value":"Hollow Knight"}},"claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q5"}}}}]}}}}""")
        val l = GameLinks.pick(Game(id = "a", titolo = "Hollow Knight"), ents, listOf("Q1", "Q3", "Q2"))
        assertNotNull(l); assertEquals("Q2", l.wikidata); assertEquals("https://hollowknight.fandom.com/api.php", l.fandomApi)
        assertEquals("Hollow Knight", l.fandomTitle); assertEquals("Hollow Knight", l.wikipediaIt)
        assertNull(GameLinks.pick(Game(id = "b", titolo = "Celeste"), ents, listOf("Q1", "Q2", "Q3")))
    }

    @Test fun wikipediaSections() {
        val s = Wikipedia.sections("Intro testo.\n\n== Trama ==\nStoria.\n=== Personaggi ===\nKnight.\n== Note ==\nx\n== Collegamenti esterni ==\ny", "Introduzione")
        assertEquals(listOf("Introduzione", "Trama", "Trama › Personaggi"), s.map { it.first })
    }

    @Test fun achievements() {
        val schema = obj("""{"game":{"availableGameStats":{"achievements":[
          {"name":"A1","displayName":"Primo","description":"Inizia","icon":"https://i/1.jpg","icongray":"https://i/1g.jpg","hidden":0},
          {"name":"A2","displayName":"Segreto","hidden":1,"icon":"x","icongray":"y"}]}}}""")
        val player = obj("""{"playerstats":{"achievements":[{"apiname":"A1","achieved":1,"unlocktime":1700000000},{"apiname":"A2","achieved":0,"unlocktime":0}],"success":true}}""")
        val global = obj("""{"achievementpercentages":{"achievements":[{"name":"A2","percent":"3.5"},{"name":"A1","percent":80.1}]}}""")
        val a = SteamAchievements.merge(schema, player, global)
        assertEquals(listOf("A1", "A2"), a.map { it.id }); assertTrue(a[0].unlocked); assertTrue(a[1].hidden); assertEquals(3.5, a[1].globalPct)
    }

    @Test fun backupWithGuide() {
        val g = listOf(Game(id = "x", titolo = "Hades"))
        val guide = mapOf("x" to GuideData(checklist = listOf(CheckItem("1", "Battere Ade", true)), trovati = mapOf("Map:A" to listOf("m1"))))
        val r = parseBackup(exportBackup(g, 0, "t", guide))
        assertEquals(guide, r.guide)
    }
}

class PersonalMapTest {
    /** Copiare una mappa della wiki: posizioni in frazioni, categorie unite per nome, nessun doppione, fuori dall'immagine scartati. */
    @Test fun copyFromWiki() {
        fun mk(id: String, c: String, x: Double, y: Double) = InteractiveMap.Marker(id, c, x, y, "s$id", "nota", "Pagina", "i.png", listOf("a"))
        val w = InteractiveMap("Map:World", "w.png", "https://a/w.png/revision/latest?cb=1", listOf(0.0, 0.0, 1000.0, 500.0),
            listOf(InteractiveMap.Category("1", "Boss", "#f00"), InteractiveMap.Category("2", "Casse", "#0f0"), InteractiveMap.Category("3", "Vuota", "#00f")),
            listOf(mk("a", "1", 250.0, 250.0), mk("b", "2", 1000.0, 500.0), mk("c", "2", 4000.0, 10.0)))
        val pm = PersonalMap("p", "Mia", "file:///m.png", fonte = w.imageUrl, categorie = PersonalMap.NOTES).plus(w)
        assertEquals(listOf(0.25 to 0.5, 1.0 to 1.0), pm.segnaposti.map { it.x to it.y })
        assertEquals(listOf("Note", "Boss", "Casse"), pm.categorie.map { it.name })
        assertEquals("Pagina", pm.segnaposti[0].link)
        assertTrue(pm.segnaposti.all { s -> pm.categorie.any { it.id == s.category } })
        assertEquals(pm, pm.plus(w))
        // una seconda mappa sulla stessa immagine si aggiunge, e "BOSS" finisce nella categoria che c'è già
        val more = pm.plus(w.copy(title = "Map:Boss", categories = listOf(InteractiveMap.Category("9", "BOSS", "#fff")), markers = listOf(mk("a", "9", 500.0, 250.0))))
        assertEquals(3, more.segnaposti.size); assertEquals(3, more.categorie.size); assertEquals(pm.segnaposti[0].category, more.segnaposti[2].category)
        assertEquals(1, PersonalMap("p", "", "", categorie = PersonalMap.NOTES).plus(w) { it.category != "1" }.segnaposti.size)
        assertTrue(PersonalMap.sameImage(w.imageUrl, "https://a/w.png/revision/latest?cb=2")); assertTrue(!PersonalMap.sameImage(w.imageUrl, "https://a/z.png"))
        assertEquals(more, JSON.decodeFromString(PersonalMap.serializer(), JSON.encodeToString(PersonalMap.serializer(), more)))
    }

    @Test fun imagesAndPersonal() {
        val o = JSON.parseToJsonElement("""{"query":{"pages":[
          {"title":"File:Icon.png","index":1,"imageinfo":[{"url":"https://x/i.png","width":32,"height":32,"mime":"image/png"}]},
          {"title":"File:Greenpath map.png","index":3,"imageinfo":[{"thumburl":"https://x/t.png","url":"https://x/g.png","width":2400,"height":1600,"mime":"image/png"}]},
          {"title":"File:World Map.jpg","index":2,"imageinfo":[{"url":"https://x/w.jpg","width":4000,"height":3000,"mime":"image/jpeg"}]},
          {"title":"File:Anim.gif","index":4,"imageinfo":[{"url":"https://x/a.gif","width":900,"height":900,"mime":"image/gif"}]}]}}""") as JsonObject
        val imgs = MediaWiki.parseImages(o)
        assertEquals(listOf("World Map.jpg", "Greenpath map.png"), imgs.map { it.title })
        assertEquals("https://x/w.jpg", imgs[0].thumb)
        val pm = PersonalMap("a", "Mia", "file:///m.jpg", segnaposti = listOf(InteractiveMap.Marker("1", "boss", 0.25, 0.5, "Hornet")))
        val im = pm.toInteractive()
        assertEquals(0.25, im.fx(im.markers[0])); assertEquals(0.5, im.fy(im.markers[0])); assertEquals(6, im.categories.size)
        val d = GuideData(mappe = listOf(pm), mapGenie = "https://mapgenie.io/hollow-knight")
        assertEquals(d, JSON.decodeFromString(GuideData.serializer(), JSON.encodeToString(GuideData.serializer(), d)))
    }
}

class DataMapsTest {
    @Test fun dataMap() {
        val mixin = """{"groups":{"boss":{"name":"Boss","fillColor":"#ff0000","size":8},"chest":{"name":"Chests","pinColor":"#00ff00"}}}"""
        val map = """{"mixins":["Map:Mixin/Groups"],"crs":[[0,0],[1000,2000]],"backgrounds":[{"image":"World.png"}],
          "markers":{"boss":[{"y":250,"x":500,"name":"False Knight","description":["Primo boss","[[Crossroads|Crocevia]]"],"article":"False Knight"}],
                     "chest category1":[{"lat":1000,"lon":2000,"id":"c1"}],"unknown":[{"y":0,"x":0}]}}"""
        assertTrue(InteractiveMap.isDataMap(map)); assertEquals(listOf("Map:Mixin/Groups"), InteractiveMap.mixins(map))
        val m = InteractiveMap.parseDataMap("Map:Hallownest", map, listOf(mixin))
        assertEquals("World.png", m.imageName); assertEquals("Hallownest", m.title)
        val fk = m.markers.first { it.title == "False Knight" }
        assertEquals(0.25, m.fx(fk)); assertEquals(0.25, m.fy(fk)); assertEquals("Primo boss Crocevia", fk.description); assertEquals("False Knight", fk.link)
        val c = m.markers.first { it.id == "c1" }
        assertEquals("chest", c.category); assertEquals(1.0, m.fx(c)); assertEquals("Chests", c.title)
        assertEquals(listOf("boss", "chest", "unknown"), m.categories.map { it.id }); assertEquals("#00ff00", m.categories[1].color)
        // crs invertito (origine in basso): y=1000 è in alto
        val inv = InteractiveMap.parseDataMap("Map:B", """{"image":"b.png","crs":[[100,0],[0,100]],"markers":{"g":[{"y":75,"x":10}]}}""")
        assertEquals(0.25, inv.fy(inv.markers[0]))
        assertTrue(!InteractiveMap.isDataMap("""{"mapImage":"x.png","markers":[]}"""))
        assertTrue(MediaWiki.isServicePage("Map:Mixin/Groups")); assertTrue(!MediaWiki.isServicePage("Map:The Island"))
    }

    @Test fun finder() {
        val s = WikiFinder.slugs("Hollow Knight: Silksong")
        assertTrue("hollowknightsilksong" in s && "hollowknight" in s && "silksong" in s, s.toString())
        assertTrue("zelda-tears-of-the-kingdom" in WikiFinder.slugs("The Legend of Zelda: Tears of the Kingdom"))
        assertTrue(WikiFinder.candidates("Terraria").containsAll(listOf("https://terraria.wiki.gg/api.php", "https://terraria.fandom.com/api.php")))
        assertTrue(WikiFinder.relevant("Hollow Knight Wiki", "Hollow Knight: Silksong"))
        assertTrue(WikiFinder.relevant("Official Terraria Wiki", "Terraria"))
        assertTrue(!WikiFinder.relevant("Mario Wiki", "Hollow Knight"))
    }
}

class MapSitesTest {
    @Test fun slugs() {
        val s = MapSites.slugs(listOf("Monster Hunter Stories 3: Twisted Reflection"))
        assertEquals("monster-hunter-stories-3-twisted-reflection", s[0]); assertTrue("monster-hunter-stories-3" in s)
        assertTrue("zelda-tears-of-the-kingdom" in MapSites.slugs(listOf("The Legend of Zelda: Tears of the Kingdom")))
        assertEquals("https://wand.com/maps/elden-ring", MapSites.SITES[1].url("elden-ring"))
    }

    @Test fun indexMatching() {
        val mg = MapSites.SITES[0]
        val html = """<a href="https://mapgenie.io/elden-ring">Elden Ring</a><a href="/zelda-tears-of-the-kingdom/maps/hyrule">TOTK</a>
          <a href="/login">Login</a><a href="/hollow-knight">HK</a><script>{"url":"https:\/\/mapgenie.io\/monster-hunter-wilds"}</script>"""
        val idx = MapSites.parseIndex(mg, html)
        assertTrue(idx.containsAll(listOf("elden-ring", "zelda-tears-of-the-kingdom", "hollow-knight", "monster-hunter-wilds")), idx.toString())
        assertTrue("login" !in idx)
        assertEquals("zelda-tears-of-the-kingdom", MapSites.bestMatch(idx, listOf("The Legend of Zelda: Tears of the Kingdom")))
        assertEquals("hollow-knight", MapSites.bestMatch(idx, listOf("Hollow Knight")))
        assertEquals(null, MapSites.bestMatch(idx, listOf("Hollow Knight: Silksong")))
        assertEquals("elden-ring", MapSites.bestMatch(idx, listOf("Elden Ring", "ELDEN RING Tarnished Edition")))
        val wand = MapSites.parseIndex(MapSites.SITES[1], """<a href="/maps/monster-hunter-stories-3-twisted-reflection">x</a><a href="/es/maps/elden-ring">y</a>""")
        assertEquals("monster-hunter-stories-3-twisted-reflection", MapSites.bestMatch(wand, listOf("Monster Hunter Stories 3: Twisted Reflection")))
        assertEquals("monster-hunter-stories-3-twisted-reflection", MapSites.bestMatch(wand, listOf("Monster Hunter Stories 3 – Twisted Reflection – Nintendo Switch 2 Edition")))
        assertEquals(null, MapSites.bestMatch(wand, listOf("Monster Hunter Wilds")))
    }

    private fun site(name: String) = MapSites.SITES.first { it.name == name }
    private fun page(name: String, html: String, vararg titles: String) = MapSites.best(MapSites.entries(site(name), html), titles.toList())?.url

    /** Capitoli e giochi diversi non si confondono: aprire la mappa sbagliata è peggio di non trovarla. */
    @Test fun chapters() {
        fun m(title: String, vararg slugs: String) = MapSites.bestMatch(slugs.toList(), listOf(title))
        assertEquals(null, m("Hades II", "hades"))
        assertEquals("hades-2", m("Hades II", "hades", "hades-2"))
        assertEquals("hades", m("Hades", "hades", "hades-2"))
        assertEquals(null, m("Minecraft Dungeons 2", "minecraft", "minecraft-dungeons"))
        assertEquals(null, m("The Forest", "sons-of-the-forest"))
        assertEquals(null, m("Elden Ring", "elden-ring-nightreign"))
        assertEquals(null, m("Final Fantasy VII", "final-fantasy-vii-rebirth", "final-fantasy-vii-remake-intergrade"))
        assertEquals("final-fantasy-vii-rebirth", m("Final Fantasy VII Rebirth", "final-fantasy-vii", "final-fantasy-vii-rebirth"))
        assertEquals("baldurs-gate-iii", m("Baldur's Gate 3", "baldurs-gate", "baldurs-gate-iii"))
        assertEquals("assassin-s-creed-shadows", m("Assassin's Creed Shadows", "assassin-s-creed-shadows", "assassins-creed-mirage"))
        assertEquals("the_witcher_3", m("The Witcher 3: Wild Hunt", "the_witcher_3"))
        assertEquals("oblivion-remastered", m("The Elder Scrolls IV: Oblivion", "oblivion-remastered", "skyrim"))
        assertEquals("grand-theft-auto-v", m("Grand Theft Auto V", "grand-theft-auto-v-enhanced", "grand-theft-auto-v", "grand-theft-auto-iv"))
        assertEquals("gta-6", m("Grand Theft Auto VI", "gta-6"))
        assertEquals("stalker-2-heart-of-chornobyl", m("S.T.A.L.K.E.R. 2: Heart of Chornobyl", "stalker-2-heart-of-chornobyl"))
        assertEquals("pokemon-scarlet-violet", m("Pokémon Violet", "pokemon-scarlet-violet", "pokemon-legends-arceus"))
        assertEquals("resident-evil-4-remake", m("Resident Evil 4", "resident-evil-4-remake", "resident-evil-village"))
        assertEquals(null, m("Subnautica: Below Zero", "subnautica"))
    }

    @Test fun siteLists() {
        assertEquals("https://mapmaster.io/games/silent-hill-f", page("Mapmaster", "<loc>https://mapmaster.io/sitemaps/games/sitemap-game-silent-hill-f.xml</loc>", "Silent Hill f"))
        assertEquals("https://www.gamemaps.net/game/staker2", page("GameMaps", """<a href="/game/staker2" class="c"><img src="x.jpg" alt="S.T.A.L.K.E.R. 2"></a>""", "S.T.A.L.K.E.R. 2: Heart of Chornobyl"))
        assertEquals("https://pindrop.gg/hollow-knight-silksong/map", MapSites.pindrop(listOf("Hollow Knight: Silksong")).link?.url)
        assertEquals(null, MapSites.pindrop(listOf("Hades II")).link)
        assertTrue(MapSites.SITES.none { "pindrop" in it.index }) // vieta le letture automatiche
        val gp = """<a href="/elden-ring/interactive-dlc-map/z511487" class="link-abs" title="Shadow of the Erdtree: Interactive map">x</a>
            <a href="/elden-ring/interactive-map/z9112a4" class="link-abs" title="Elden Ring: Interactive map">y</a>
            <a href="/resident-evil-4-1/interactive-map/z310981" class="link-abs" title="Resident Evil 4 Remake: Interactive map">z</a>"""
        assertEquals("https://www.gamepressure.com/elden-ring/interactive-map/z9112a4", page("Gamepressure", gp, "Elden Ring"))
        assertEquals("https://www.gamepressure.com/resident-evil-4-1/interactive-map/z310981", page("Gamepressure", gp, "Resident Evil 4"))
        assertEquals("https://diablo4.th.gl", page("TH.GL", """<li><a href="https://diablo4.th.gl" tabindex="-1">Diablo IV</a></li><li><a href="https://www.th.gl">Diablo IV</a>""", "Diablo IV"))
        val gm = """<a href="https://game-maps.com/bg3/bg3-map">Baldur's Gate 3 - Maps</a><a href="https://game-maps.com/BL4/Borderlands-4-Maps.asp">BL4 Maps</a>
            <a href="https://game-maps.com/hl/quests-main">Main Quests</a>"""
        assertEquals("https://game-maps.com/bg3/bg3-map", page("Game-Maps", gm, "Baldur's Gate 3"))
        assertEquals("https://game-maps.com/BL4/Borderlands-4-Maps.asp", page("Game-Maps", gm, "Borderlands 4"))
        assertEquals(null, page("Game-Maps", gm, "Baldur's Gate"))
    }

    @Test fun dedicatedMaps() {
        fun d(vararg t: String) = MapSites.dedicated(t.toList()).map { it.url.removePrefix("https://") }
        assertEquals(listOf("www.zeldadungeon.net/tears-of-the-kingdom-interactive-map", "objmap-totk.zeldamods.org/"), d("The Legend of Zelda: Tears of the Kingdom"))
        assertEquals(listOf("www.zeldadungeon.net/links-awakening-interactive-map"), d("The Legend of Zelda: Link's Awakening"))
        assertEquals(listOf("www.serebii.net/pokearth/paldea/"), d("Pokémon Scarlatto"))
        assertEquals(listOf("www.serebii.net/pokearth/lumiosecity/"), d("Leggende Pokémon: Z-A", "Pokémon Legends: Z-A"))
        assertEquals(listOf("www.serebii.net/pokearth/kalos/"), d("Pokémon X"))
        assertTrue(d("Pokémon Mystery Dungeon: Red Rescue Team", "Pokémon Snap").isEmpty())
        assertEquals(1, d("Minecraft").size); assertTrue(d("Minecraft Dungeons 2", "Minecraft Legends").isEmpty())
        assertEquals(1, d("The Elder Scrolls V: Skyrim – Anniversary Edition").size); assertTrue(d("The Elder Scrolls Online", "Hades").isEmpty())
    }
}

class GuideHubTest {
    @Test fun wikiImagesWithRealName() {
        for (u in listOf("https://static.wikia.nocookie.net/a/b.png", "https://eldenring.wiki.gg/images/x.webp", "https://mario.wiki.gallery/i.png", "https://upload.wikimedia.org/i.jpg")) assertEquals(WIKI_UA, imageUa(u))
        assertEquals(BROWSER_UA, imageUa("https://cdn.cloudflare.steamstatic.com/steam/wiki.jpg"))
    }

    private val pm = PersonalMap("p1", "Limgrave", "file:///a.jpg", segnaposti = listOf("a", "b", "c").map { InteractiveMap.Marker(it, "", 0.0, 0.0, it, "", "", "", emptyList()) })

    @Test fun recentMaps() {
        val w = MappaRecente(MappaRecente.WIKI, "Map:World", "World", "https://a/api.php", totale = 10)
        val mine = MappaRecente(MappaRecente.MIA, "p1", "vecchio nome"); val gone = MappaRecente(MappaRecente.MIA, "p9", "eliminata")
        var d = GuideData(mappe = listOf(pm), trovati = mapOf("Map:World" to listOf("1", "2"), "personale:p1" to listOf("a")))
        for (m in listOf(w, gone, mine, w)) d = d.withRecentMap(m)
        assertEquals(listOf("Map:World", "p1", "p9"), d.mappeRecenti.map { it.id })
        assertEquals(listOf("World", "Limgrave"), d.recentMaps().map { it.nome })
        assertEquals(listOf(2, 1), d.recentMaps().map { d.foundOn(it) })
        assertEquals(3, d.recentMaps()[1].totale)
        assertEquals(12, (1..30).fold(d) { a, i -> a.withRecentMap(MappaRecente(MappaRecente.SITO, "https://x/$i", "$i")) }.mappeRecenti.size)
        assertEquals(d, JSON.decodeFromString(GuideData.serializer(), JSON.encodeToString(GuideData.serializer(), d)))
    }

    @Test fun foundNames() {
        val d = GuideData(mappe = listOf(pm), trovati = mapOf("personale:p1" to listOf("a", "b", "tolto"), "personale:p9" to listOf("x"), "Map:Elden Ring/Caelid" to listOf("1"), "Map:Vuota" to emptyList()))
        assertEquals(listOf(GuideData.Found("Limgrave", 2, 3), GuideData.Found("Caelid", 1, 0)), d.foundByMap())
    }

    @Test fun oneListOfSubjects() {
        fun f(id: String, cat: String, n: Int, series: Boolean = false) = GuideTopics.Found(GuideTopics.TOPICS.first { it.key == id }, cat, n, emptyList(), series)
        fun c(t: String, vararg e: String, cat: Boolean = false, series: Boolean = false) = WikiIndex.Card(t, e.map { WikiIndex.Entry(it, it, cat) }, series, WikiIndex.topicOf(t))
        val s = WikiIndex.subjects(
            listOf(c("Bosses", "Radahn", "Godrick"), c("Weapons", "Weapons", cat = true), c("Classes", "Hero", "Vagabond"), c("Armor", "X", "Y"), c("Enemies", "Dog", series = true)),
            listOf(f("boss", "Bosses", 120), f("armi", "Weapons", 300)),
        )
        // un Boss solo; le armi della wiki sono la stessa categoria e non si ripetono; gli argomenti senza icona dopo gli altri
        assertEquals(listOf("Bosses", "Weapons", "Armor", "Classes"), s.main.map { it.title })
        assertEquals(120, s.main[0].size)
        assertEquals(listOf(2, 1), s.more.map { it.entries.size }) // l'elenco dei boss della wiki e quello della serie restano raggiungibili
        assertEquals(listOf("Enemies"), WikiIndex.subjects(listOf(c("Enemies", "Dog", series = true)), emptyList()).main.map { it.title })
    }
}

class SavedWebTest {
    @Test fun mapsAndPages() {
        val l = listOf("https://mapgenie.io/elden-ring")
        assertTrue(SavedWeb.isMap(p("$mg/maps/limgrave"), l)); assertTrue(SavedWeb.isMap(p("https://y.org/a", map = true), l))
        assertTrue(!SavedWeb.isMap(p("https://eldenring.wiki.fextralife.com/Radahn"), l))
    }

    private val mg = "https://mapgenie.io/elden-ring"
    private fun p(url: String, from: String? = null, game: String? = null, img: List<String> = emptyList(), map: Boolean = false, file: String = "/a.mht", t: Long = 1) = SavedWeb("t", url, file, t, from, game, img, map)

    @Test fun findsTheGame() {
        val inner = p("$mg/maps/lands-between"); val other = p("https://mapgenie.io/elden-ring-nightreign"); val viaGoogle = p("https://x.org/a", game = "g1")
        val all = listOf(inner, other, viaGoogle, p("https://y.org/z", from = "https://y.org/link"), p("$mg/maps/b", game = "g2"))
        assertEquals(listOf(inner, viaGoogle), SavedWeb.ofGame(all, "g1", listOf(mg)))
        assertEquals("https://y.org/z", SavedWeb.ofGame(all, "g3", listOf("https://y.org/link")).single().url)
        // la pagina che non si carica: stesso indirizzo, collegamento di partenza o pagina più interna
        assertEquals(inner, SavedWeb.forUrl(all, "https://www.mapgenie.io/elden-ring/"))
        assertEquals("https://y.org/z", SavedWeb.forUrl(all, "https://y.org/link")?.url)
        assertEquals(null, SavedWeb.forUrl(all, "https://mapgenie.io/hades"))
    }

    @Test fun picturesOfMaps() {
        assertEquals("/1.jpg", p(mg, img = listOf("/1.jpg"), map = true).main)
        assertEquals("/a.mht", p(mg, img = listOf("/1.jpg")).main)
        assertEquals("/1.jpg", p(mg, img = listOf("/1.jpg"), file = "").main)
        // salvare di nuovo aggiunge un'altra zona, senza perdere la prima
        val l = SavedWeb.add(listOf(p(mg, img = listOf("/1.jpg"), map = true, game = "g")), p(mg, img = listOf("/2.jpg"), file = "", t = 2))
        assertEquals(listOf("/2.jpg", "/1.jpg"), l.single().images); assertEquals("/a.mht", l[0].file); assertEquals("g", l[0].game)
        // le pagine salvate con le versioni precedenti si leggono ancora
        assertEquals(p(mg), JSON.decodeFromString(SavedWeb.serializer(), """{"title":"t","url":"$mg","file":"/a.mht","saved":1}"""))
    }
}

class WebWikiTest {
    @Test fun discoveryAndLabels() {
        val html = """<html><head><meta name="generator" content="MediaWiki 1.41.1"/>
          <link rel="EditURI" type="application/rsd+xml" href="https://zeldawiki.wiki/w/api.php?action=rsd"/>
          <script>RLCONF={"wgScriptPath":"/w"}</script></head></html>"""
        val a = MediaWiki.apiFromHtml(html, "https://zeldawiki.wiki/wiki/Link")
        assertEquals("https://zeldawiki.wiki/w/api.php", a[0])
        assertEquals(listOf("https://bulbapedia.bulbagarden.net/w/api.php"), MediaWiki.apiFromHtml("""<link rel="EditURI" href="/w/api.php?action=rsd&amp;x=1">""", "bulbapedia.bulbagarden.net/wiki/Pikachu"))
        assertTrue(MediaWiki.apiFromHtml("<html>Fextralife</html>", "https://eldenring.wiki.fextralife.com/").isEmpty())
        assertEquals("Fextralife (eldenring)", WebWikis.label("https://eldenring.wiki.fextralife.com/Bosses"))
        assertEquals("Game8", WebWikis.label("https://game8.co/games/Monster-Hunter-Stories-3"))
        assertEquals("example.org", WebWikis.label("www.example.org/x"))
        assertEquals(listOf("https://monsterhunterwiki.org/wiki/Main_Page"), WebWikis.seriesWikis("Monster Hunter Stories 3: Twisted Reflection"))
        assertEquals("https://monsterbuddy.app/3/monsters", WebWikis.seriesWeb("Monster Hunter Stories 3: Twisted Reflection").single().url)
        assertTrue(WebWikis.seriesWeb("Monster Hunter Wilds").isEmpty())
        assertEquals(1, WebWikis.seriesWikis("Pokémon Leggende: Z-A").size)
    }
}

class OfflineTest {
    @Test fun pageRoundTrip() {
        val blocks = WikiHtml.parse("""<div class="mw-parser-output"><aside class="portable-infobox"><h2 class="pi-title">X</h2><figure class="pi-image"><img src="https://a/i.png" width="200"></figure></aside>
            <p><b>X</b> è <a href="/wiki/Y">Y</a></p><figure><img src="https://a/f.png" width="300"><figcaption>F</figcaption></figure>
            <table class="wikitable"><tr><th>a</th><th>b</th></tr><tr><td>1</td><td>2</td></tr></table></div>""")
        val p = MediaWiki.Page("X", blocks, "https://w/wiki/X", listOf("S"))
        val back = JSON.decodeFromString(MediaWiki.Page.serializer(), JSON.encodeToString(MediaWiki.Page.serializer(), p))
        assertEquals(p, back)
        assertEquals(listOf("https://a/i.png", "https://a/f.png"), blocks.imageUrls())
        val local = blocks.replaceImages(mapOf("https://a/f.png" to "file:///f.png"))
        assertEquals(listOf("https://a/i.png", "file:///f.png"), local.imageUrls())
    }
}

class SessionTest {
    @Test fun sessionAndWeeks() {
        var a = SessioneAttiva("g", "Hades", 0, ripresaIl = 1_000)
        assertEquals(60_000, a.elapsedMs(61_000))
        a = a.pause(61_000); assertTrue(a.inPausa); assertEquals(60_000, a.elapsedMs(999_999))
        a = a.resume(100_000); assertEquals(70_000, a.elapsedMs(110_000))
        val z = java.time.ZoneOffset.UTC
        fun at(d: String) = java.time.LocalDate.parse(d).atStartOfDay(z).toInstant().toEpochMilli() + 3_600_000
        val s = listOf(Sessione(at("2026-12-21"), 0, 90), Sessione(at("2026-12-27"), 0, 30), Sessione(at("2026-12-14"), 0, 45))
        val w = PlayTime.perWeek(s, java.time.LocalDate.parse("2026-12-27"), 3, z)
        assertEquals(listOf(0, 45, 120), w.map { it.second }); assertEquals(java.time.LocalDate.parse("2026-12-21"), w.last().first)
        assertEquals("1 h 30 min", PlayTime.fmt(90)); assertEquals("1:01:05", PlayTime.clock(3_665_000))
    }
}

class TopicsTest {
    @Test fun topics() {
        val generic = listOf("Bosses" to 40, "Weapons" to 120, "Pages with broken file links" to 300, "Items" to 500, "Boss images" to 30,
            "Quests" to 80, "Locations" to 60, "Characters" to 90, "Achievements" to 50, "Collectibles" to 12, "Templates" to 99)
        val f = GuideTopics.find(generic, listOf("Hollow Knight")).associateBy { it.topic.key }
        assertEquals("Bosses", f["boss"]?.category); assertEquals("Weapons", f["armi"]?.category); assertEquals("Items", f["oggetti"]?.category)
        assertEquals("Achievements", f["trofei"]?.category); assertTrue("mostri" !in f)
        val series = listOf("Monsters" to 900, "MHS3 Monsters" to 80, "Monster Hunter Stories 3 Monsties" to 70, "MHWilds Monsters" to 60, "Weapons" to 400, "Stories 3 Weapons" to 40)
        val s = GuideTopics.find(series, listOf("Monster Hunter Stories 3: Twisted Reflection")).associateBy { it.topic.key }
        assertTrue(s["mostri"]!!.category in listOf("MHS3 Monsters", "Monster Hunter Stories 3 Monsties"), s["mostri"].toString())
        assertEquals("Stories 3 Weapons", s["armi"]?.category)
        assertTrue("mhs3" in GuideTopics.gameTokens(listOf("Monster Hunter Stories 3: Twisted Reflection")))
    }
}
