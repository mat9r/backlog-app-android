package it.backlog.core

import it.backlog.core.GameIdentity.About.NONE
import it.backlog.core.GameIdentity.About.OTHER
import it.backlog.core.GameIdentity.About.THIS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Casi trovati dal collaudo sulle wiki vere: ognuno era una categoria o una mappa del gioco sbagliato. */
class GameIdentityTest {
    private fun check(title: String, site: String, vararg cases: Pair<String, GameIdentity.About>) {
        val id = GameIdentity(listOf(title), site)
        for ((name, want) in cases) assertEquals(want, id.about(name).first, "$title: $name")
    }

    @Test fun categorieDiAltriGiochi() {
        check("Kingdom Hearts III", "Kingdom Hearts Wiki", "Kingdom Hearts II armor" to OTHER, "Kingdom Hearts III enemies" to THIS, "Bosses" to NONE)
        check("Kirby and the Forgotten Land", "WiKirby", "Items in Kirby Air Ride" to OTHER, "Bosses in Kirby and the Forgotten Land" to THIS, "Dream Land locations" to NONE)
        check("Red Dead Redemption 2", "Red Dead Wiki", "Weapons in Redemption 2" to THIS, "Mythical creatures in Redemption" to OTHER)
        check("Cyberpunk 2077", "Cyberpunk Wiki", "Cyberpunk 2020 Equipment" to OTHER, "Cyberpunk 2077 Weapons" to THIS)
        check("Animal Crossing: New Horizons", "Nookipedia", "New Horizons accessories" to THIS, "Animal Crossing characters" to NONE)
        check("Final Fantasy X/X-2 HD Remaster", "Final Fantasy Wiki", "Enemies in Final Fantasy XIII-2" to OTHER, "Bosses in Final Fantasy X-2" to THIS)
        check("Hollow Knight: Silksong", "Hollow Knight Wiki", "Quests (Hollow Knight)" to OTHER, "Bosses (Silksong)" to THIS)
        check("Diablo IV", "Diablo Wiki", "Act IV Achievements" to NONE, "Diablo IV Items" to THIS, "Weapons (Diablo III)" to OTHER)
    }

    @Test fun sigleENumeri() {
        check("Persona 5 Royal", "Megami Tensei Wiki", "Persona 5 Skills" to THIS, "Persona 3 Reload Items" to OTHER)
        check("Rune Factory 5", "Rune Factory Wiki", "Items (RF5)" to THIS, "Items (RF4)" to OTHER)
        check("Uncharted 4: A Thief's End", "Uncharted Wiki", "Weapons in A Thief's End" to THIS)
        check("Xenoblade Chronicles 3", "Xenoblade Wiki", "XC3 Bosses" to THIS, "XC2 Bosses" to OTHER)
        check("Resident Evil 4", "Resident Evil Wiki", "Resident Evil 4 (2005) weapons" to THIS)
    }

    @Test fun nomeCheDistingue() {
        assertTrue("Odyssey" in GameIdentity(listOf("Super Mario Odyssey"), "Super Mario Wiki").shortNames())
        assertEquals(0.0, GameIdentity(listOf("Split Fiction"), "Logopedia", "https://logos.fandom.com/api.php").overlap())
        assertEquals(1.0, GameIdentity(listOf("Mario Kart 8 Deluxe"), "Mario Kart Racing Wiki").overlap())
    }

    @Test fun argomentiSuWikiDiSerie() {
        val cats = listOf("Kingdom Hearts II armor" to 30, "Weapons" to 60, "9th century weapons" to 319, "Kingdom Hearts III bosses" to 40, "Bosses" to 200, "Inactive rights requests" to 13)
        val f = GuideTopics.find(cats, listOf("Kingdom Hearts III"), "Kingdom Hearts Wiki", own = false).associateBy { it.topic.key }
        assertEquals("Kingdom Hearts III bosses", f["boss"]!!.category); assertTrue(!f["boss"]!!.ofSeries)
        assertEquals("Weapons", f["armi"]!!.category); assertTrue(f["armi"]!!.ofSeries)
        assertEquals(null, f["armature"]); assertEquals(null, f["missioni"])
    }
}

class NomiBreviTest {
    @Test fun sigleENumeri() {
        assertEquals(listOf("GTA V"), GameIdentity.shortForms("Grand Theft Auto V"))
        assertEquals(listOf("The Witcher 3"), GameIdentity.shortForms("The Witcher 3: Wild Hunt"))
        assertEquals(emptyList(), GameIdentity.shortForms("Hollow Knight: Silksong"))
        assertEquals(emptyList(), GameIdentity.shortForms("Elden Ring"))
        val gta = GameIdentity(listOf("Grand Theft Auto V"), "GTA Wiki", "https://gta.fandom.com/api.php")
        assertTrue(gta.isThis("Characters in GTA V")); assertTrue(!gta.isThis("Characters in GTA IV")); assertTrue(gta.overlap() > 0)
        assertTrue(!gta.isThis("Characters in GTA San Andreas"))
        val w = GameIdentity(listOf("The Witcher 3: Wild Hunt"), "Witcher Wiki", "https://witcher.fandom.com/api.php")
        assertTrue(w.isThis("The Witcher 3 locations")); assertTrue(!w.isThis("The Witcher 2 locations"))
    }
    @Test fun sigleDiAltriGiochi() {
        val fft = GameIdentity(listOf("Final Fantasy Tactics"), "Final Fantasy Wiki", "https://finalfantasy.fandom.com/api.php")
        assertTrue(!fft.isThis("Bosses in Final Fantasy Tactics Advance")); assertTrue(fft.isThis("Armor in Final Fantasy Tactics"))
        assertTrue(!GameIdentity(listOf("Metroid Prime Remastered"), "Metroid Wiki").isThis("Locations in Metroid Prime Hunters"))
        assertTrue(GameIdentity(listOf("The Legend of Zelda: Majora's Mask 3D"), "Zelda Wiki").isThis("Bosses in Majora's Mask 3D"))
        assertTrue(!GameIdentity(listOf("The Outer Worlds 2"), "The Outer Worlds Wiki").isThis("The Outer Worlds 2-Handed melee weapons"))
        assertTrue(!mayBeSameGame("Pokémon Super Mystery Dungeon", "Pokemon Mystery Dungeon DX"))
        assertTrue(mayBeSameGame("Pokémon Mystery Dungeon: Rescue Team DX", "Pokemon Mystery Dungeon DX"))
        assertTrue("assassinscreed" in WikiFinder.slugs("Assassin's Creed Odyssey")); assertTrue("ratchetandclank" in WikiFinder.slugs("Ratchet & Clank: Rift Apart"))
        assertTrue(MediaWiki.isServicePage("Map:Test1")); assertTrue(MediaWiki.isServicePage("Map:Nine Sols test map")); assertTrue(!MediaWiki.isServicePage("Map:Hope County"))
        val ow = GameIdentity(listOf("The Outer Worlds 2"), "The Outer Worlds Wiki", "https://theouterworlds.fandom.com/api.php")
        assertTrue(!ow.isThis("2-Handed melee weapons (The Outer Worlds)")); assertTrue(ow.isThis("Locations (The Outer Worlds 2)"))
        assertTrue(!GameIdentity(listOf("Digimon Story: Time Stranger"), "DigimonWiki", "https://digimon.fandom.com/api.php").isThis("Characters in Digimon World DS"))
        assertEquals("Slay the Spire", GameIdentity.seriesName("Slay the Spire 2")); assertEquals(null, GameIdentity.seriesName("Elden Ring"))
        val m = GameIdentity(listOf("Monster Hunter Stories 3: Twisted Reflection"), "Monster Hunter Wiki", "https://monsterhunter.fandom.com/api.php")
        assertTrue(m.isThis("MHST3 Weapons")); assertTrue(!m.isThis("MH3 Armor")); assertTrue(!m.isThis("MHS2 Armor"))
        val b = GameIdentity(listOf("Baldur's Gate 3"), "Baldur's Gate Wiki", "https://baldursgate.fandom.com/api.php")
        assertTrue(b.isThis("Items (BG3)")); assertTrue(!b.isThis("Items (BG2)"))
        assertEquals("BG3", GameIdentity.compact("Baldur's Gate III")); assertEquals(null, GameIdentity.compact("Elden Ring"))
    }
    @Test fun altriGiochiSullaStessaWiki() {
        val c = OtherGames.candidates(listOf("ELDEN RING NIGHTREIGN Limveld", "Elden Ring bosses", "Elden Ring (Game Ver. 1.00)", "Lands Between"), listOf("Elden Ring"))
        assertEquals(setOf("elden ring nightreign", "elden ring nightreign limveld"), c.keys)
        assertTrue("minecraft dungeons" in OtherGames.candidates(listOf("Minecraft Dungeons", "Minecraft Dungeons II quests"), listOf("Minecraft")).keys)
        val o = OtherGames(setOf("elden ring nightreign"))
        assertTrue(o.owns("ELDEN RING NIGHTREIGN Sites of Grace")); assertTrue(!o.owns("Elden Ring bosses"))
    }
}

class TitoloDellaPaginaTest {
    @Test fun pokemonSuBulbapedia() {
        val cats = listOf("Scarlet and Violet locations" to 120, "Scarlet and Violet walkthrough" to 40, "Sword and Shield locations" to 100, "Scarlet ex cards" to 30)
        val f = GuideTopics.find(cats, listOf("Pokémon Scarlet", "Pokémon Scarlatto"), "Bulbapedia", own = false, gamePage = "Pokémon Scarlet and Violet").associateBy { it.topic.key }
        assertEquals("Scarlet and Violet locations", f["luoghi"]!!.category); assertEquals("Scarlet and Violet walkthrough", f["guida"]!!.category)
        assertTrue(f.values.none { it.ofSeries })
    }
}

class WithSourcesTest {
    private val good = SourceFinder.Checked("https://witcher.fandom.com/api.php", "Witcher Wiki", false, "The Witcher 3", 100, 90)
    private fun src(wikis: List<SourceFinder.Checked>, reached: Boolean = true) = SourceFinder.Sources(null, listOf("The Witcher 3"), null, "The Witcher 3", wikis, reached)

    @Test fun sostituisceLaWikiSbagliataTrovataDaSola() {
        val d = GuideData(wikiApi = "https://logos.fandom.com/api.php", wikiTrovate = listOf("https://logos.fandom.com/api.php"), wikipediaIt = "Un altro gioco").withSources(src(listOf(good)), emptyList(), 3)
        assertEquals(good.api, d.wikiApi); assertEquals(listOf(good.api), d.wikiTrovate); assertEquals("The Witcher 3", d.wikiTitle)
        assertEquals(null, d.wikipediaIt); assertEquals(3, d.fontiVersione)
    }

    @Test fun rispettaLaSceltaELeGuideGiaUsate() {
        val mine = "https://mia.wiki/api.php"
        assertEquals(mine, GuideData(wikiApi = mine, wikiScelta = true).withSources(src(listOf(good)), emptyList(), 3).wikiApi)
        assertEquals(mine, GuideData(wikiApi = mine, salvate = listOf("Boss")).withSources(src(listOf(good)), emptyList(), 3).wikiApi)
        val off = GuideData(wikiApi = mine, wikiTrovate = listOf(mine), wikipediaIt = "X").withSources(SourceFinder.Sources(null, emptyList(), null, null, emptyList(), false), emptyList(), 3)
        assertEquals(mine, off.wikiApi); assertEquals("X", off.wikipediaIt); assertEquals(0, off.fontiVersione)
    }
}
