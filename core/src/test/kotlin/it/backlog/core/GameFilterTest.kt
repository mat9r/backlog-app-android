package it.backlog.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Pagine e categorie vere, prese dalle wiki: ogni caso era un risultato del gioco sbagliato. */
class GameFilterTest {
    /** Wiki finta: pagina -> categorie; "A>B" è un redirect. */
    private fun wiki(pages: Map<String, List<String>>, hits: List<String> = emptyList(), asked: MutableList<String> = ArrayList()): MediaWiki {
        val redirects = pages.keys.filter { '>' in it }.associate { it.substringBefore('>') to it.substringAfter('>') }
        val real = pages.mapKeys { it.key.substringAfter('>') }
        fun q(s: String) = "\"" + s.replace("\"", "\\\"") + "\""
        val client = OkHttpClient.Builder().addInterceptor { c ->
            val u = c.request().url
            val body = if (u.queryParameter("list") == "search") {
                asked += u.queryParameter("srsearch").orEmpty()
                "{\"query\":{\"search\":[" + hits.joinToString(",") { "{\"title\":${q(it)},\"snippet\":\"\"}" } + "]}}"
            } else {
                val t = u.queryParameter("titles").orEmpty().split("|")
                "{\"query\":{\"redirects\":[" + t.filter { it in redirects }.joinToString(",") { "{\"from\":${q(it)},\"to\":${q(redirects.getValue(it))}}" } + "],\"pages\":[" +
                    t.map { redirects[it] ?: it }.distinct().joinToString(",") { p ->
                        real[p]?.let { cs -> "{\"title\":${q(p)},\"categories\":[" + cs.joinToString(",") { "{\"title\":${q("Category:$it")}}" } + "]}" } ?: "{\"title\":${q(p)},\"missing\":true}"
                    } + "]}}"
            }
            Response.Builder().request(c.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return MediaWiki(Net(client), "https://x.fandom.com/api.php")
    }

    private fun check(title: String, site: String, own: Boolean, pages: Map<String, List<String>>, mine: List<String>, general: List<String>, others: List<String>) {
        val r = GameFilter(wiki(pages), listOf(title), own, site).split(mine + general + others) { it }
        assertEquals(others, r.others, "$title: altri"); assertEquals(general, r.general, "$title: comuni"); assertEquals(mine, r.mine, "$title: suoi")
    }

    @Test fun zelda() = check(
        "The Legend of Zelda: Tears of the Kingdom", "Zeldapedia", false,
        mapOf(
            "Majora's Mask>The Legend of Zelda: Majora's Mask" to listOf("3D Games", "Games"), "The Faces of Evil>Link: The Faces of Evil" to listOf("Spin-Offs"),
            "Breath of the Wild>The Legend of Zelda: Breath of the Wild" to listOf("Games"), "Goron City" to listOf("Cities"),
            "Boss Bokoblin" to listOf("Enemies", "Enemies in Tears of the Kingdom"), "Master Sword" to listOf("Items in Breath of the Wild", "Items in Tears of the Kingdom"),
            "Final Boss" to emptyList(), "Goron Tip" to listOf("Locations in Goron City"),
            "Boss Room" to listOf("Mechanics", "Mechanics in Majora's Mask"), "Lupay (Boss)" to listOf("Bosses in The Faces of Evil"),
        ),
        listOf("Boss Bokoblin", "Master Sword"), listOf("Final Boss", "Goron Tip"), listOf("Boss Room", "Lupay (Boss)"),
    )

    @Test fun monsterHunter() = check(
        "Monster Hunter Stories 3: Twisted Reflection", "Monster Hunter Wiki", false,
        mapOf(
            "Monster Hunter World>Monster Hunter: World" to listOf("Games"), "Rathalos" to listOf("Flying Wyverns", "MH4U Monsters", "MHST3 Monsters"),
            "Guardian Rathalos" to listOf("Constructs", "MHWilds Monsters"), "Apex Rathalos" to listOf("MHRise Monsters", "Apex Monsters (MHRise)"),
            "MH4U: Weapons" to listOf("MH4U Database"), "MHST3: Weapons" to listOf("MHST3 Database"), "Rathalos/Monster Hunter World" to emptyList(),
            "Chapter 5" to emptyList(), "Rathalos Ecology" to listOf("Monster Ecology"),
        ),
        listOf("Rathalos", "MHST3: Weapons"), listOf("Chapter 5", "Rathalos Ecology"), listOf("Guardian Rathalos", "Apex Rathalos", "MH4U: Weapons", "Rathalos/Monster Hunter World"),
    )

    @Test fun mario() = check(
        "Super Mario Odyssey", "Super Mario Wiki", false,
        mapOf(
            "Paper Mario: The Origami King" to listOf("2020 games", "Games"), "Yoshi's Woolly World" to listOf("Wii U games"), "Fire" to listOf("Elements"),
            "Power Moon" to listOf("Collectibles", "Super Mario Odyssey items"), "List of bosses" to listOf("Bosses", "Lists"), "Fire Thing" to listOf("Fire creatures"),
            "Boss Sumo Bro" to listOf("Paper Mario: The Origami King bosses"), "Boss Tent" to listOf("Yoshi's Woolly World locations"), "Boss BGM" to listOf("Super Mario Bros. 3 music"),
            "Luigi's Mansion: Dark Moon" to listOf("Games", "Nintendo 3DS games"),
        ),
        listOf("Power Moon"), listOf("List of bosses", "Fire Thing"), listOf("Boss Sumo Bro", "Boss Tent", "Boss BGM", "Luigi's Mansion: Dark Moon"),
    )

    @Test fun capostipiteESeguito() {
        val hades = mapOf("Hades (game)" to listOf("Games"), "Hades II" to listOf("Games"), "Hades" to listOf("Characters"), "Zeus/Boons (Hades)" to emptyList(), "Zeus/Boons (Hades II)" to emptyList(), "Pom of Power" to emptyList())
        check("Hades II", "Hades Wiki", false, hades, listOf("Zeus/Boons (Hades II)"), listOf("Pom of Power"), listOf("Zeus/Boons (Hades)"))
        check("Hades", "Hades Wiki", true, hades, listOf("Zeus/Boons (Hades)", "Pom of Power"), emptyList(), listOf("Zeus/Boons (Hades II)"))
        val hk = mapOf("Silksong>Hollow Knight: Silksong" to listOf("Games"), "Hollow Knight" to listOf("Games"), "Mosslands" to listOf("Areas (Silksong)"), "Map" to emptyList(), "The Hive" to listOf("Areas (Hollow Knight)"))
        check("Hollow Knight", "Hollow Knight Wiki", true, hk, listOf("Map", "The Hive"), emptyList(), listOf("Mosslands"))
        check("Hollow Knight: Silksong", "Hollow Knight Wiki", false, hk, listOf("Mosslands"), listOf("Map"), listOf("The Hive"))
    }

    @Test fun nemiciRiusatiEdEspansioni() {
        check(
            "Elden Ring", "Elden Ring Wiki", true,
            mapOf(
                "Nightreign>Elden Ring Nightreign" to listOf("Content", "Elden Ring Nightreign"), "Shadow of the Erdtree>Elden Ring: Shadow of the Erdtree" to listOf("Elden Ring", "Shadow of the Erdtree"),
                "Runebear" to listOf("Enemies", "Nightreign Bosses"), "Bosses (Shadow of the Erdtree)" to emptyList(), "Nightreign Bosses" to listOf("Articles with verified bugs", "Nightreign Bosses"),
            ),
            listOf("Runebear", "Bosses (Shadow of the Erdtree)"), emptyList(), listOf("Nightreign Bosses"),
        )
        check(
            "Xenoblade Chronicles 2", "Xenoblade Wiki", false,
            mapOf("TTGC>Xenoblade Chronicles 2: Torna ~ The Golden Country" to listOf("Games", "Xenoblade Chronicles 2"), "Golden Headband (TTGC)" to listOf("TTGC Accessories"), "Rex Helm" to listOf("XC Heavy Head Armour", "XC Armour")),
            listOf("Golden Headband (TTGC)"), emptyList(), listOf("Rex Helm"),
        )
        // "Game mechanics": la pagina "Game" porta al gioco, ma non vuol dire niente
        check("Terraria", "Terraria Wiki", true, mapOf("Game>Terraria" to listOf("Games"), "Music" to listOf("Game mechanics", "3DS content")), listOf("Music"), emptyList(), emptyList())
    }

    @Test fun ricercaConIlNomeDelGioco() {
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val w = wiki(mapOf("Boss (XC2)" to listOf("XC2 Bosses"), "Boss (XC1)" to listOf("XC Bosses"), "Superboss" to listOf("XC2 Bosses")), listOf("Superboss", "Boss (XC1)", "Boss (XC2)"), asked)
        val r = GameFilter(w, listOf("Xenoblade Chronicles 2"), false, "Xenoblade Wiki").search("boss")
        assertEquals(setOf("boss", "boss Xenoblade Chronicles 2"), asked.toSet())
        assertEquals(listOf("Boss (XC2)", "Superboss"), r.mine.map { it.title }); assertEquals(listOf("Boss (XC1)"), r.others.map { it.title })
        val f = GameFilter(w, listOf("Xenoblade Chronicles 2"), false, "Xenoblade Wiki")
        assertTrue(f.isMine("XC2 Bosses")); assertEquals(listOf("XC3 Bosses"), f.names(listOf("XC2 Bosses", "XC3 Bosses", "Bosses")).others)
    }
}
