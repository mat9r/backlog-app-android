package it.backlog.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Guide già presenti nell'app: gli errori delle versioni vecchie non devono confermarsi da soli. */
class GuidaEsistenteTest {
    private fun ent(id: String, name: String) = """"$id":{"labels":{"en":{"value":"$name"}},"sitelinks":{"enwiki":{"title":"$name"}},"claims":{"P31":[{"mainsnak":{"datavalue":{"value":{"id":"Q7889"}}}}],"P4073":[{"mainsnak":{"datavalue":{"value":"minecraft"}}}]}}"""
    private fun ents(vararg e: String) = Json.parseToJsonElement("""{"entities":{${e.joinToString(",")}}}""") as JsonObject
    private val one = ent("Q1", "Minecraft Dungeons"); private val two = ent("Q2", "Minecraft Dungeons II")
    private val g = Game(id = "a", titolo = "Minecraft Dungeons 2")

    @Test fun ilTitoloSalvatoSbagliatoNonDecide() {
        assertEquals("Q2", GameLinks.pick(g, ents(one, two), listOf("Q1", "Q2"), listOf("Minecraft Dungeons"))?.wikidata)
    }
    @Test fun unSoloCandidatoDiversoNonBasta() {
        assertNull(GameLinks.pick(g, ents(one), listOf("Q1")))
    }
    @Test fun laPaginaSbagliataVieneCorretta() {
        val api = "https://minecraft.wiki/api.php"
        val w = SourceFinder.Checked(api, "Minecraft Wiki", false, "Minecraft Dungeons II", 18000, 139, 8)
        val d = GuideData(wikiApi = api, wikiTitle = "Minecraft Dungeons", titoloEn = "Minecraft Dungeons", salvate = listOf("Creeper"), fontiCercate = true, fontiVersione = 3)
            .withSources(SourceFinder.Sources(null, listOf("Minecraft Dungeons 2"), null, null, listOf(w), true), emptyList(), 4)
        assertEquals("Minecraft Dungeons II", d.wikiTitle)
    }
}
