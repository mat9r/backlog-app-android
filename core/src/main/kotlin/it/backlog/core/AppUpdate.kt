package it.backlog.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Ultima versione pubblicata nella pagina Releases di GitHub (repository pubblico, nessuna chiave). */
object AppUpdate {
    const val REPO = "mat9r/backlog-app-android"

    data class Release(val versionCode: Int, val name: String, val apkUrl: String, val size: Long, val notes: String)

    fun latest(net: Net): Release? =
        parse(net.get("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json")))

    /** tag "v0.2-38" -> versione 0.2, versionCode 38; prima erano "v0.1.12" -> 0.1.12, versionCode 12 (è il numero della compilazione, lo stesso usato da Android). */
    fun parse(text: String): Release? {
        val o = JSON.parseToJsonElement(text) as? JsonObject ?: return null
        val tag = (o["tag_name"] as? JsonPrimitive)?.content ?: return null
        val code = Regex("(\\d+)$").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val apk = (o["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { (it["name"] as? JsonPrimitive)?.content?.endsWith(".apk") == true } ?: return null
        val url = (apk["browser_download_url"] as? JsonPrimitive)?.content?.takeIf { it.startsWith("https://github.com/$REPO/") } ?: return null
        return Release(
            code, tag.removePrefix("v").substringBefore('-'), url, (apk["size"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0,
            (o["body"] as? JsonPrimitive)?.content.orEmpty(),
        )
    }
}
