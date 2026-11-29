package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

val JSON = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@Serializable
data class BackupFile(
    val app: String = "Il mio Backlog",
    val versione: Int = 1,
    val esportato: String = "",
    val obiettivo: Int = 0,
    val giochi: List<Game>,
    /** guide dei giochi (checklist, segnaposti trovati, fonti scelte), per id del gioco */
    val guide: Map<String, GuideData> = emptyMap(),
)

data class ImportResult(val giochi: List<Game>, val obiettivo: Int, val scartati: Int, val guide: Map<String, GuideData> = emptyMap())

/**
 * Legge un backup: quello scaricato dalla versione web ("Scarica backup completo (.json)"), quello dell'app,
 * oppure una semplice lista di giochi. I campi vengono letti uno per uno con tolleranza (numeri scritti come testo,
 * campi mancanti, valori nulli), così un campo strano non fa fallire tutto l'import.
 */
fun parseBackup(text: String): ImportResult {
    val root = JSON.parseToJsonElement(text.trimStart('﻿'))
    val (list, goal) = when (root) {
        is JsonArray -> root to 0
        is JsonObject -> (root["giochi"] as? JsonArray ?: JsonArray(emptyList())) to (root["obiettivo"].int() ?: 0)
        else -> JsonArray(emptyList()) to 0
    }
    var bad = 0
    val out = ArrayList<Game>()
    val seen = HashSet<String>()
    for ((i, el) in list.withIndex()) {
        val o = el as? JsonObject
        val g = o?.let { runCatching { gameFrom(it, i) }.getOrNull() }
        if (g == null) { bad++; continue }
        val id = if (seen.add(g.id)) g.id else g.id + "-" + i
        seen.add(id)
        out += g.copy(id = id)
    }
    val guide = ((root as? JsonObject)?.get("guide") as? JsonObject)?.let { g ->
        g.mapNotNull { (k, v) -> runCatching { k to JSON.decodeFromJsonElement(GuideData.serializer(), v) }.getOrNull() }.toMap()
    }.orEmpty().filterKeys { k -> out.any { it.id == k } }
    return ImportResult(out, goal, bad, guide)
}

fun exportBackup(games: List<Game>, obiettivo: Int, esportato: String, guide: Map<String, GuideData> = emptyMap()): String =
    JSON.encodeToString(BackupFile(esportato = esportato, obiettivo = obiettivo, giochi = games, guide = guide))

private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
private fun JsonElement?.dbl(): Double? = (this as? JsonPrimitive)?.let { p ->
    if (p is JsonNull) null else p.doubleOrNull ?: p.content.replace(',', '.').trim().toDoubleOrNull()
}
private fun JsonElement?.int(): Int? = dbl()?.toInt()
private fun JsonElement?.bool(): Boolean = (this as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.content == "1") } ?: false

private fun gameFrom(o: JsonObject, index: Int): Game? {
    val titolo = o["titolo"].str()?.trim().orEmpty()
    if (titolo.isEmpty()) return null
    val id = o["id"].str()?.takeIf { it.isNotBlank() } ?: "imp-$index-${titolo.hashCode().toUInt()}"
    // Le copertine caricate nella versione web stanno nell'archivio di Claude ("/_blob/..."): non sono raggiungibili
    // dall'app, quindi si tengono solo gli indirizzi https e le altre verranno cercate di nuovo online.
    val cov = o["copertinaUrl"].str()?.takeIf { it.startsWith("https://") }
    val hltb = (o["hltb"] as? JsonObject)?.let { h ->
        Hltb(h["id"].dbl()?.toLong(), h["nome"].str(), h["storia"].dbl(), h["extra"].dbl(), h["completo"].dbl(), h["voto"].int())
    }
    val altre = (o["altrePiattaforme"] as? JsonArray)?.mapNotNull { it.str() }.orEmpty()
    val piatt = o["piattaforma"].str()?.takeIf { it in PIATTAFORME } ?: "Altro"
    val aggiunto = (o["aggiunto"] as? JsonPrimitive)?.longOrNull ?: o["aggiunto"].dbl()?.toLong() ?: 0L
    return Game(
        id = id,
        titolo = titolo,
        stato = Stato.of(o["stato"].str()).key,
        piattaforma = piatt,
        altrePiattaforme = altre.filter { it != piatt && it in PIATTAFORME },
        formato = o["formato"].str().orEmpty(),
        genere = o["genere"].str().orEmpty(),
        anno = o["anno"].int()?.takeIf { it in 1950..2100 },
        sviluppatore = o["sviluppatore"].str().orEmpty(),
        priorita = (o["priorita"].int() ?: 0).coerceIn(0, 3),
        ore = o["ore"].dbl(),
        stima = o["stima"].dbl(),
        inizio = o["inizio"].str().orEmpty(),
        fine = o["fine"].str().orEmpty(),
        note = o["note"].str().orEmpty(),
        voto = (o["voto"].int() ?: 0).coerceIn(0, 5),
        copertinaUrl = cov,
        sistema = o["sistema"].str(),
        steamId = o["steamId"].str()?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() },
        hltb = hltb,
        wl = o["wl"].bool(),
        wlFormato = o["wlFormato"].str().orEmpty(),
        wlNegozio = o["wlNegozio"].str().orEmpty(),
        wlPrezzo = o["wlPrezzo"].dbl(),
        wlLink = o["wlLink"].str().orEmpty(),
        wlAggiunto = o["wlAggiunto"].str(),
        wlComprato = o["wlComprato"].str(),
        aggiunto = aggiunto,
        daCompletare = cov == null || hltb == null,
    )
}

/** Serve all'app per leggere/scrivere un singolo gioco nel database. */
fun Game.toJson(): String = JSON.encodeToString(this)
fun gameFromJson(s: String): Game = JSON.decodeFromString(Game.serializer(), s)
