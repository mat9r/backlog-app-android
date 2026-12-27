package it.backlog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Forme prese dai menu veri di Fandom, wiki.gg e hollowknight.wiki. */
class WikiIndexTest {
    private fun scope(title: String, site: String, own: Boolean, others: Set<String> = emptySet()) =
        WikiIndex.Scope(listOf(title), site, "https://x.fandom.com/api.php", own, OtherGames(others.map { fold(it) }.toSet()), others)

    private val xeno = """
*Xenoblade (series)|Series
**Xenoblade Chronicles|Xenoblade
***Category:XC Characters|Characters
**Xenoblade Chronicles 2|Xenoblade 2
***Category:XC2 Characters|Characters
***Category:XC2 Places|Places
**Xenoblade Chronicles 3|Xenoblade 3
***Category:XC3 Characters|Characters
* Community
** recentchanges-url|recentchanges
** https://discord.gg/x|Discord
"""

    @Test fun soloIlRamoDelGioco() {
        val c = WikiIndex.menuCards(WikiIndex.parseMenu(xeno), scope("Xenoblade Chronicles 2", "Xenoblade Wiki", false))
        assertEquals(listOf("XC2 Characters", "XC2 Places"), c.map { it.single!!.target })
        assertTrue(c.all { !it.ofSeries && it.single!!.category }); assertEquals("personaggi", c[0].topic?.key)
    }

    @Test fun ilSeguitoNonEntra() {
        val menu = """
* Silksong
** Hornet (Silksong)|Hornet
*** Needle|Needle
** Areas (Silksong)|Areas
* Hollow Knight
** The Knight|The Knight
*** Nail|Nail
*** Charms|Charms
** Areas (Hollow Knight)|Areas
* Lore
** Hallownest|Hallownest
** Lore#Characters|Characters
"""
        val m = WikiIndex.parseMenu(menu)
        val hk = WikiIndex.menuCards(m, scope("Hollow Knight", "Hollow Knight Wiki", true, setOf("Hollow Knight Silksong")))
        assertEquals(listOf("The Knight", "Areas", "Lore", "Characters"), hk.map { it.title }); assertEquals(listOf("The Knight", "Nail", "Charms"), hk[0].entries.map { it.target })
        val ss = WikiIndex.menuCards(m, scope("Hollow Knight: Silksong", "Hollow Knight Wiki", false))
        assertEquals(listOf("Hornet", "Areas"), ss.filter { !it.ofSeries }.map { it.title })
        assertTrue(ss.flatMap { it.entries }.none { it.target.contains("(Hollow Knight)") })
    }

    @Test fun vociDiServizio() {
        assertNull(WikiIndex.target("Special:RecentChanges")); assertNull(WikiIndex.target("https://discord.gg/x")); assertNull(WikiIndex.target(":w:c:mario"))
        assertNull(WikiIndex.target("ARK_Wiki:Wiki_rules")); assertNull(WikiIndex.target("recentchanges-url"))
        assertEquals("Bosses" to true, WikiIndex.target(":Category:Bosses")); assertEquals("Knight#Health and SOUL" to false, WikiIndex.target("Knight%23Health_and_SOUL"))
        assertEquals("Guide:Walkthrough" to false, WikiIndex.target("Guide:Walkthrough"))
    }

    @Test fun paginaDelGioco() {
        val html = """<div class="mw-parser-output"><div align="center"><p><a href="/w/MHST3:_Weapons">Weapons</a>・ <a href="/w/MHST3:_Monsties">Monsties</a>・ <a href="/w/MHST3:_Monsters">Monsters</a>・ <a href="/w/MHST3:_Medals">Medals</a></p></div>
          <h2>Items</h2><ul><li><a href="/w/Potion">Potion</a>, see <a href="/w/Shop">Shop</a></li><li><a href="/w/Herb">Herb</a></li><li><a href="/w/Honey">Honey</a></li><li><a href="/w/Bomb">Bomb</a></li><li><a class="new" href="/index.php?title=Nope&redlink=1">Nope</a></li></ul>
          <h2>Development</h2><ul><li><a href="/w/A">A</a></li><li><a href="/w/B">B</a></li><li><a href="/w/C">C</a></li><li><a href="/w/D">D</a></li></ul>
          <table class="navbox"><tr><th class="navbox-title" colspan="2">Monster Hunter Stories 3</th></tr><tr><td class="navbox-group">Regions</td><td class="navbox-list"><a href="/w/Azuria">Azuria</a> <a href="/w/Vermeil">Vermeil</a></td></tr></table></div>"""
        val r = WikiHtml.root(html, "https://x.wiki", "/w/\$1"); val s = scope("Monster Hunter Stories 3: Twisted Reflection", "Monster Hunter Wiki", false)
        assertEquals(listOf("MHST3: Weapons", "MHST3: Monsties", "MHST3: Monsters", "MHST3: Medals"), WikiIndex.barCards(r, s).map { it.single!!.target })
        assertEquals(listOf("Potion", "Herb", "Honey", "Bomb"), WikiIndex.sectionCards(r, s).single().entries.map { it.target })
        assertEquals("Regions", WikiIndex.navboxCards(r, s).single().title)
    }

    /** Super Mario Wiki usa "/Goomba", hollowknight.wiki "/w/Hornet": anche lì i link devono aprirsi nell'app. */
    @Test fun linkFuoriStandard() {
        fun t(h: String, path: String) = (WikiHtml.parse("<p>vedi <a href=\"$h\">x</a></p>", "https://a.b", path)[0] as Block.Para).rich.spans.map { it.kind to it.target }
        assertEquals(listOf(Rich.Kind.WIKI_LINK to "Power Moon"), t("/Power_Moon", "/\$1")); assertEquals(listOf(Rich.Kind.WIKI_LINK to "Hornet"), t("/w/Hornet", "/w/\$1"))
        assertTrue(t("/index.php?title=X&action=edit", "/\$1").isEmpty()); assertTrue(t("/wiki/X?redlink=1", "/wiki/\$1").isEmpty())
    }

    @Test fun argomentiAnnidati() {
        val c = WikiIndex.menuCards(WikiIndex.parseMenu("*Elden Ring\n**Characters\n***Bosses\n***NPCs\n**Items\n***Armor\n***Tools"), scope("Elden Ring", "Elden Ring Wiki", true))
        assertEquals(listOf("Characters", "Items", "Bosses", "Armor"), c.map { it.title })
    }

    @Test fun etichetteConHtmlESeguiti() {
        val html = WikiIndex.menuCards(WikiIndex.parseMenu("*<a href=\"\" class=\"disabled\">Gear</a>\n**Weapons\n**Skills"), scope("Dead Cells", "Dead Cells Wiki", true))
        assertEquals("Gear", html[0].title); assertEquals(listOf("Weapons", "Skills"), html[0].entries.map { it.target })
        val spire = WikiIndex.parseMenu("*Slay the Spire 1\n**Acts\n**Cards List\n*Slay the Spire 2\n**StS2:Acts|Acts\n**StS2:Cards|Cards")
        assertEquals(listOf("Acts", "Cards List"), WikiIndex.menuCards(spire, scope("Slay the Spire", "Slay the Spire Wiki", true)).flatMap { it.entries }.map { it.target }.distinct())
        assertTrue(WikiIndex.menuCards(spire, scope("Slay the Spire 2", "Slay the Spire Wiki", true)).flatMap { it.entries }.map { it.target }.let { "StS2:Acts" in it && "Cards List" !in it })
        val mc = WikiIndex.parseMenu("*Useful-pages\n**Trading\n**Brewing\n*Useful-pages-dungeons\n**MCD:Weapon|Weapons\n**MCD:Enchantment|Enchantments\n*Wiki Community\n**MCW:Forum|Forum")
        assertEquals(listOf("Useful pages"), WikiIndex.menuCards(mc, scope("Minecraft", "Minecraft Wiki", true)).map { it.title })
    }

    @Test fun senzaMenuValgonoGliArgomenti() {
        val boss = GuideTopics.TOPICS.first { it.key == "boss" }; val armi = GuideTopics.TOPICS.first { it.key == "armi" }
        val h = WikiIndex.Home("X", "", null, emptyList(), emptyList(), emptyList())
        val c = WikiIndex.withTopics(h, listOf(GuideTopics.Found(boss, "Bosses in X", 9, emptyList()), GuideTopics.Found(armi, "Weapons", 90, emptyList(), true))).cards
        assertEquals(listOf("Bosses in X" to false, "Weapons" to true), c.map { it.title to it.ofSeries }); assertTrue(c.all { it.single!!.category })
        val full = h.copy(cards = listOf("A", "B", "C", "D").map { WikiIndex.Card(it, listOf(WikiIndex.Entry(it, it))) })
        assertEquals(4, WikiIndex.withTopics(full, listOf(GuideTopics.Found(boss, "Bosses", 9, emptyList()))).cards.size)
    }

    @Test fun schedeDoppie() {
        val e = listOf("A", "B", "C").map { WikiIndex.Entry(it, it) }
        val l = WikiIndex.merge(listOf(WikiIndex.Card("Items", e.take(2)), WikiIndex.Card("items", e.drop(2)), WikiIndex.Card("Oggetti vari", e), WikiIndex.Card("Lore", listOf(WikiIndex.Entry("L", "L")), true)))
        assertTrue(WikiIndex.merge(listOf(WikiIndex.Card("Community", listOf(WikiIndex.Entry("Community", "Editing Guidelines"))))).isEmpty())
        assertEquals(listOf("Items", "Lore"), l.map { it.title }); assertEquals(3, l[0].entries.size)
    }
}
