package it.backlog.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Una mappa nel formato che si può condividere: un solo file, con dentro l'immagine o il suo indirizzo sulla wiki. */
@Serializable
data class MappaComune(
    val formato: String = FORMATO,
    val gioco: String, val nome: String, val autore: String = "", val note: String = "",
    /** indirizzo dell'immagine (mappe nate da una wiki) oppure l'immagine stessa in base64 (jpeg) */
    val immagineUrl: String = "", val immagineDati: String = "",
    val categorie: List<InteractiveMap.Category> = emptyList(), val segnaposti: List<InteractiveMap.Marker> = emptyList(),
    val wiki: String? = null, val origine: String? = null,
) {
    /** La mappa scaricata diventa una mappa propria. */
    fun personale(id: String, immagine: String) = PersonalMap(id, nome, immagine, immagineUrl.ifEmpty { "galleria" }, categorie, segnaposti, wiki,
        origine ?: autore.trim().takeIf { it.isNotEmpty() }?.let { "una mappa della comunità di $it" } ?: "una mappa della comunità")

    val nomeFile: String get() = "$gioco~$nome".let(::slug) + ".json"

    companion object {
        const val FORMATO = "backlog-mappa-1"
        const val MAX_BYTE = 4_000_000
        private fun slug(s: String) = s.split("~").joinToString("~") { fold(it).replace(' ', '-').take(60).ifEmpty { "mappa" } }

        fun da(m: PersonalMap, gioco: String, autore: String, note: String, dati: String): MappaComune {
            val web = m.fonte.startsWith("http")
            return MappaComune(gioco = gioco, nome = m.nome, autore = autore.trim().take(40), note = note.trim().take(300), immagineUrl = if (web) m.fonte else "", immagineDati = if (web) "" else dati,
                categorie = m.categorie.filter { c -> m.segnaposti.any { it.category == c.id } }.ifEmpty { m.categorie.take(1) }, segnaposti = m.segnaposti, wiki = m.wiki, origine = m.origine)
        }

        /** Legge un file ricevuto: null se non è una mappa o ha dentro cose che non ci dovrebbero stare. */
        fun leggi(text: String): MappaComune? {
            if (text.length > MAX_BYTE * 2) return null
            val m = runCatching { JSON.decodeFromString(serializer(), text) }.getOrNull() ?: return null
            if (!m.formato.startsWith("backlog-mappa-") || m.nome.isBlank() || m.gioco.isBlank() || m.segnaposti.size > PersonalMap.MAX_COPY) return null
            if (m.immagineUrl.isEmpty() == m.immagineDati.isEmpty() || m.immagineUrl.isNotEmpty() && !m.immagineUrl.startsWith("https://")) return null
            if (m.wiki != null && !m.wiki.startsWith("https://")) return null
            val cats = m.categorie.map { it.id }.toSet()
            return m.copy(nome = m.nome.take(80), gioco = m.gioco.take(120), segnaposti = m.segnaposti.filter { it.x in 0.0..1.0 && it.y in 0.0..1.0 && it.category in cats })
        }

        /** Perché questa mappa non si può pubblicare; null se si può. */
        fun vietata(m: PersonalMap): String? = when {
            m.segnaposti.isEmpty() -> "Non c'è ancora nessun segnaposto da condividere."
            m.fonte.startsWith("http") && !wikiLibera(m.fonte) -> "L'immagine viene da un sito che non permette di ridistribuirla. Si possono pubblicare le mappe fatte su immagini tue o delle wiki."
            m.fonte.startsWith("pagina:") -> "Lo sfondo è la cattura di una pagina di un altro sito: resta solo per te, non si può ridistribuire."
            else -> null
        }
        private fun wikiLibera(url: String): Boolean { val h = url.substringAfter("://").substringBefore('/').lowercase(); return h.endsWith("nocookie.net") || h.endsWith("fandom.com") || "wiki" in h || h.endsWith("bulbagarden.net") || h.endsWith("zeldamods.org") }
    }
}

/** La raccolta di mappe della comunità: una cartella pubblica su GitHub, senza server da pagare. */
class MappeComuni(private val net: Net, private val repo: String = "mat9r/backlog-app-android", private val ramo: String = "mappe") {
    data class Voce(val gioco: String, val nome: String, val url: String, val byte: Long)

    /** I file presenti. La cartella che non c'è ancora vale "nessuna mappa". */
    fun elenco(): List<Voce> = try {
        parseElenco(net.get("https://api.github.com/repos/$repo/contents/mappe?ref=$ramo", mapOf("Accept" to "application/vnd.github+json")))
    } catch (e: NetError) { if (e.code == 404) emptyList() else throw e }

    fun scarica(v: Voce): MappaComune = MappaComune.leggi(net.get(v.url)) ?: throw NetError(-1, "il file non è una mappa valida")

    /** Dove si carica il proprio file (serve un account GitHub): arriva come proposta, da approvare. */
    val paginaCarica get() = "https://github.com/$repo/upload/$ramo/mappe"

    companion object {
        fun parseElenco(text: String): List<Voce> = (JSON.parseToJsonElement(text) as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val n = s("name"); if (!n.endsWith(".json") || '~' !in n) return@mapNotNull null
            val (g, m) = n.removeSuffix(".json").split("~", limit = 2)
            Voce(g.replace('-', ' '), m.replace('-', ' ').replaceFirstChar(Char::uppercase), s("download_url").takeIf { it.startsWith("https://raw.githubusercontent.com/") } ?: return@mapNotNull null, s("size").toLongOrNull() ?: 0)
        }
        /** Quelle del gioco per prime. */
        fun per(l: List<Voce>, titoli: List<String>): List<Voce> { val k = titoli.map { titleKey(it) }.toSet(); return l.filter { v -> titleKey(v.gioco) in k || titoli.any { titleSimilarity(it, v.gioco) >= 0.9 } } }
    }
}
