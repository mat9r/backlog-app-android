package it.backlog.core

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Errore di rete con il codice HTTP (0 = nessuna risposta), per poter dire all'utente cosa non ha funzionato. */
class NetError(val code: Int, msg: String) : IOException(msg)

/** Identità per le wiki e per Wikimedia: sono servizi che chiedono alle app di presentarsi con un nome proprio. */
const val WIKI_UA = "IlMioBacklog/0.2 (app Android personale)"

const val BROWSER_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

/**
 * Come presentarsi per scaricare un'immagine: quelle delle wiki (Fandom in particolare) rifiutano un finto Chrome,
 * lì l'app dice chi è. Va usato per ogni immagine, altrimenti copie di mappe e pagine offline restano senza.
 */
fun imageUa(url: String): String {
    val host = url.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
    return if (host.endsWith("nocookie.net") || host.endsWith("fandom.com") || "wiki" in host) WIKI_UA else BROWSER_UA
}

/** Accesso a internet condiviso da tutte le fonti. Le richieste partono dal telefono, come quelle di un browser. */
class Net(val client: OkHttpClient = defaultClient()) {

    fun get(url: String, headers: Map<String, String> = emptyMap()): String {
        val rb = Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Accept-Language", "it-IT,it;q=0.9,en;q=0.8")
        headers.forEach { (k, v) -> rb.header(k, v) }
        return exec(rb.build())
    }

    /**
     * Come [get], ma se non c'è rete usa la copia salvata nella cache del client (se il client ne ha una):
     * così le pagine delle guide già aperte si leggono anche offline.
     */
    fun getOrCache(url: String, headers: Map<String, String> = emptyMap()): String = try {
        get(url, headers)
    } catch (e: NetError) {
        if (e.code != 0 || client.cache == null) throw e
        try { get(url, headers + ("Cache-Control" to "only-if-cached, max-stale=31536000")) } catch (e2: NetError) { throw e }
    }

    fun postJson(url: String, json: String, headers: Map<String, String> = emptyMap()): String {
        val rb = Request.Builder().url(url).header("User-Agent", BROWSER_UA)
            .post(json.toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> rb.header(k, v) }
        return exec(rb.build())
    }

    /** Primi byte di un file (per controllare che un'immagine esista davvero) oppure null se non c'è. */
    fun probe(url: String): Probe? = try {
        client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            val src = body.source()
            val big = src.request(2001)
            val head = src.buffer.snapshot(minOf(src.buffer.size, 600L).toInt()).toByteArray()
            Probe(body.contentType()?.toString().orEmpty(), head, big)
        }
    } catch (e: IOException) { null }

    /** Come [getOrCache], ma se il sito dice "troppe richieste" rinuncia subito: per quando c'è un'altra strada. */
    fun getQuick(url: String, headers: Map<String, String> = emptyMap(), retries: Int = 0): String {
        val rb = Request.Builder().url(url).header("User-Agent", BROWSER_UA)
        headers.forEach { (k, v) -> rb.header(k, v) }
        return exec(rb.build(), retries)
    }

    private fun exec(req: Request, retries: Int = 3): String {
        // "Troppe richieste" (429) o servizio occupato (503): si riprova un paio di volte, aspettando quanto chiede il server
        var attempt = 0
        val gate = gateOf(req.url.host)
        // per una richiesta di cui si può fare a meno non si fa la fila: il sito ha appena detto di rallentare
        if (retries <= 1 && gate.until - System.currentTimeMillis() > 500) throw NetError(429, "HTTP 429 da ${req.url.host}")
        while (true) {
            // se il sito ha chiesto di rallentare, aspettano tutte le richieste dirette lì (non solo quella rifiutata)
            if (retries > 0) (gate.until - System.currentTimeMillis()).coerceAtMost(8000).takeIf { it > 0 }?.let { try { Thread.sleep(it) } catch (e: InterruptedException) { throw NetError(0, "interrotto") } }
            try { gate.slots.acquire() } catch (e: InterruptedException) { throw NetError(0, "interrotto") }
            try {
                client.newCall(req).execute().use { r ->
                    if (r.isSuccessful) return r.body?.string().orEmpty()
                    if ((r.code == 429 || r.code == 503) && attempt < retries) {
                        val wait = r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 8) ?: (2L shl attempt)
                        attempt++
                        gate.until = maxOf(gate.until, System.currentTimeMillis() + wait * 1000)
                        return@use null
                    }
                    if (r.code == 429) gate.until = maxOf(gate.until, System.currentTimeMillis() + (r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 8) ?: 2) * 1000)
                    throw NetError(r.code, "HTTP ${r.code} da ${req.url.host}")
                } ?: continue
            } catch (e: NetError) { throw e } catch (e: InterruptedException) { throw NetError(0, "interrotto") } catch (e: IOException) {
                throw NetError(0, "${req.url.host} non raggiungibile (${e.javaClass.simpleName})")
            } finally { gate.slots.release() }
        }
    }

    /** Traffico verso un gruppo di siti (tutte le wiki di fandom.com insieme): poche richieste alla volta e pause comuni. */
    private class Gate(n: Int) { val slots = java.util.concurrent.Semaphore(n); @Volatile var until = 0L }
    private val gates = java.util.concurrent.ConcurrentHashMap<String, Gate>()
    private fun gateOf(host: String) = host.split('.').takeLast(2).joinToString(".").let { d ->
        // le wiki indipendenti stanno su server piccoli: con troppe richieste insieme rallentano tutte
        gates.getOrPut(d) { Gate(if (d == "fandom.com" || d == "wiki.gg" || d.startsWith("wiki")) 6 else 3) }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }
}

class Probe(val type: String, val head: ByteArray, val atLeast2k: Boolean) {
    val isImage: Boolean get() = atLeast2k && (type.startsWith("image/") || looksLikeImage())
    private fun looksLikeImage(): Boolean {
        if (head.size < 4) return false
        val b0 = head[0].toInt() and 0xff; val b1 = head[1].toInt() and 0xff
        return (b0 == 0xff && b1 == 0xd8) || (b0 == 0x89 && b1 == 0x50) || (b0 == 0x52 && b1 == 0x49) // JPEG, PNG, WEBP
    }
}
