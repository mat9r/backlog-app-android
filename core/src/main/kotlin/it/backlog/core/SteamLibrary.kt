package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Libreria Steam dell'utente, con l'API web ufficiale di Steam (chiave gratuita da steamcommunity.com/dev/apikey).
 * Serve che nel profilo Steam i "Dettagli dei giochi" siano pubblici.
 */
class SteamLibrary(private val net: Net) {

    data class Owned(val appid: String, val nome: String, val minuti: Int, val ultimaVolta: Long)

    class SteamProblem(msg: String) : Exception(msg)

    /** Accetta SteamID64, indirizzo del profilo (…/profiles/123… o …/id/nome) o il solo nome personalizzato. */
    fun resolve(key: String, profile: String): String {
        val p = profile.trim().trimEnd('/')
        Regex("(\\d{17})").find(p)?.let { if (p.contains("/profiles/") || p.matches(Regex("\\d{17}"))) return it.groupValues[1] }
        val vanity = p.substringAfter("/id/", p).substringBefore('/').trim()
        if (vanity.isEmpty()) throw SteamProblem("Scrivi l'indirizzo del tuo profilo Steam")
        val o = call("https://api.steampowered.com/ISteamUser/ResolveVanityURL/v1/?key=${enc(key)}&vanityurl=${enc(vanity)}")
        val r = o["response"] as? JsonObject ?: throw SteamProblem("Risposta di Steam non valida")
        if ((r["success"] as? JsonPrimitive)?.intOrNull != 1) throw SteamProblem("Profilo \"$vanity\" non trovato su Steam")
        return (r["steamid"] as JsonPrimitive).content
    }

    fun owned(key: String, steamId: String): List<Owned> {
        val o = call(
            "https://api.steampowered.com/IPlayerService/GetOwnedGames/v1/?key=${enc(key)}&steamid=$steamId" +
                "&include_appinfo=1&include_played_free_games=1&format=json",
        )
        return parseOwned(o)
    }

    private fun call(url: String): JsonObject = try {
        JSON.parseToJsonElement(net.get(url)) as JsonObject
    } catch (e: NetError) {
        throw when (e.code) {
            401, 403 -> SteamProblem("Chiave Steam non valida: controllala su steamcommunity.com/dev/apikey")
            0 -> SteamProblem("Steam non raggiungibile: controlla la connessione")
            else -> SteamProblem("Steam ha risposto con un errore (${e.code})")
        }
    }

    companion object {
        private fun enc(s: String) = NintendoEu.enc(s.trim())

        fun parseOwned(o: JsonObject): List<Owned> {
            val r = o["response"] as? JsonObject ?: throw SteamProblem("Risposta di Steam non valida")
            val games = r["games"] as? JsonArray
                ?: throw SteamProblem("Steam non mostra i tuoi giochi: nel profilo Steam imposta \"Dettagli dei giochi\" su Pubblico (Profilo → Modifica profilo → Impostazioni privacy)")
            return games.mapNotNull { el ->
                val g = el as? JsonObject ?: return@mapNotNull null
                val id = (g["appid"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                val name = (g["name"] as? JsonPrimitive)?.content?.let(::cleanTitle).orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                Owned(id, name, (g["playtime_forever"] as? JsonPrimitive)?.intOrNull ?: 0, (g["rtime_last_played"] as? JsonPrimitive)?.longOrNull ?: 0)
            }
        }

        data class Plan(val nuovi: List<Game>, val aggiornati: List<Game>, val giaPresenti: Int)

        /**
         * Cosa cambia importando la libreria: i giochi nuovi (da giocare, con le ore di Steam) e quelli già nel backlog
         * a cui aggiornare ore e codice Steam. Un gioco è "già presente" se ha lo stesso codice Steam o lo stesso titolo su PC.
         */
        fun plan(existing: List<Game>, owned: List<Owned>, onlyPlayed: Boolean, newId: () -> String, now: Long): Plan {
            val bySteam = existing.filter { it.steamId != null }.associateBy { it.steamId }
            val byTitle = existing.filter { "PC" in it.tuttePiattaforme || "Steam Deck" in it.tuttePiattaforme || it.steamId != null }
                .associateBy { titleKey(it.titolo) }
            val nuovi = ArrayList<Game>(); val agg = ArrayList<Game>(); var gia = 0
            for (o in owned) {
                val ore = if (o.minuti > 0) Math.round(o.minuti / 6.0) / 10.0 else null
                val cur = bySteam[o.appid] ?: byTitle[titleKey(o.nome)]
                if (cur != null) {
                    gia++
                    val next = cur.copy(steamId = cur.steamId ?: o.appid, ore = if (ore != null && ore > (cur.ore ?: 0.0)) ore else cur.ore)
                    if (next != cur) agg += next
                    continue
                }
                if (onlyPlayed && o.minuti == 0) continue
                nuovi += Game(
                    id = newId(), titolo = o.nome, piattaforma = "PC", formato = "Digitale", ore = ore, steamId = o.appid,
                    copertinaUrl = Steam.capsule(o.appid), aggiunto = now, daCompletare = true,
                )
            }
            return Plan(nuovi, agg, gia)
        }
    }
}
