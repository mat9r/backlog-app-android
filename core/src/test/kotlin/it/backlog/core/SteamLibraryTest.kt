package it.backlog.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SteamLibraryTest {
    private val sample = """{"response":{"game_count":3,"games":[
      {"appid":1145360,"name":"Hades","playtime_forever":1890,"rtime_last_played":1700000000},
      {"appid":620,"name":"Portal 2™","playtime_forever":0},
      {"appid":367520,"name":"Hollow Knight","playtime_forever":45}]}}"""

    @Test fun parseAndPlan() {
        val owned = SteamLibrary.parseOwned(JSON.parseToJsonElement(sample) as kotlinx.serialization.json.JsonObject)
        assertEquals(3, owned.size); assertEquals("Portal 2", owned[1].nome)
        val existing = listOf(
            Game(id = "a", titolo = "Hades", piattaforma = "PC", ore = 10.0),
            Game(id = "b", titolo = "Hollow Knight", piattaforma = "Switch"),
        )
        var n = 0
        val p = SteamLibrary.plan(existing, owned, onlyPlayed = true, newId = { "n${n++}" }, now = 1L)
        assertEquals(1, p.giaPresenti)
        assertEquals(31.5, p.aggiornati.single().ore); assertEquals("1145360", p.aggiornati.single().steamId)
        // Hollow Knight è su Switch (non PC): diventa un gioco PC nuovo; Portal 2 mai avviato: escluso
        assertEquals(listOf("Hollow Knight"), p.nuovi.map { it.titolo })
        assertEquals(0.8, p.nuovi[0].ore); assertTrue(p.nuovi[0].daCompletare)
        val all = SteamLibrary.plan(existing, owned, onlyPlayed = false, newId = { "x${n++}" }, now = 1L)
        assertEquals(2, all.nuovi.size)
    }

    @Test fun privateProfile() {
        assertFailsWith<SteamLibrary.SteamProblem> {
            SteamLibrary.parseOwned(JSON.parseToJsonElement("""{"response":{}}""") as kotlinx.serialization.json.JsonObject)
        }
    }
}
