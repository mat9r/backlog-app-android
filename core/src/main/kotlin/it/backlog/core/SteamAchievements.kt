package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Obiettivi Steam di un gioco, con l'API ufficiale (stessa chiave gratuita usata per importare la libreria). */
class SteamAchievements(private val net: Net) {

    data class Ach(
        val id: String, val name: String, val description: String, val icon: String, val iconGray: String,
        val hidden: Boolean, val unlocked: Boolean, val unlockTime: Long, val globalPct: Double?,
    )

    fun load(key: String, steamId: String, appid: String): List<Ach> {
        val base = "https://api.steampowered.com/ISteamUserStats"
        val schema = JSON.parseToJsonElement(net.get("$base/GetSchemaForGame/v2/?key=${NintendoEu.enc(key)}&appid=$appid&l=italian")) as JsonObject
        val player = try {
            JSON.parseToJsonElement(net.get("$base/GetPlayerAchievements/v1/?key=${NintendoEu.enc(key)}&steamid=$steamId&appid=$appid&l=italian")) as JsonObject
        } catch (e: NetError) {
            if (e.code == 403 || e.code == 400) throw SteamLibrary.SteamProblem("Steam non mostra i tuoi obiettivi: nel profilo imposta \"Dettagli dei giochi\" su Pubblico")
            throw e
        }
        val global = runCatching {
            JSON.parseToJsonElement(net.get("$base/GetGlobalAchievementPercentagesForApp/v2/?gameid=$appid")) as JsonObject
        }.getOrNull()
        return merge(schema, player, global)
    }

    companion object {
        private fun JsonElement?.s(): String = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

        fun merge(schema: JsonObject, player: JsonObject, global: JsonObject?): List<Ach> {
            val defs = (((schema["game"] as? JsonObject)?.get("availableGameStats") as? JsonObject)?.get("achievements") as? JsonArray).orEmpty()
            val mine = ((player["playerstats"] as? JsonObject)?.get("achievements") as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }.associateBy { it["apiname"].s() }
            val pct = (((global?.get("achievementpercentages") as? JsonObject)?.get("achievements")) as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }.associate { it["name"].s() to ((it["percent"] as? JsonPrimitive)?.doubleOrNull ?: it["percent"].s().toDoubleOrNull()) }
            return defs.mapNotNull { el ->
                val d = el as? JsonObject ?: return@mapNotNull null
                val id = d["name"].s()
                val p = mine[id]
                Ach(
                    id, d["displayName"].s().ifEmpty { id }, d["description"].s(), d["icon"].s(), d["icongray"].s(),
                    (d["hidden"] as? JsonPrimitive)?.intOrNull == 1,
                    (p?.get("achieved") as? JsonPrimitive)?.intOrNull == 1,
                    (p?.get("unlocktime") as? JsonPrimitive)?.longOrNull ?: 0, pct[id],
                )
            }.sortedWith(compareByDescending<Ach> { it.unlocked }.thenByDescending { if (it.unlocked) it.unlockTime else 0 }.thenByDescending { it.globalPct ?: 0.0 })
        }
    }
}
