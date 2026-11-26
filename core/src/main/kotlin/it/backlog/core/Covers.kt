package it.backlog.core

import java.net.URLEncoder

/**
 * Trova la copertina di un gioco, con lo stesso ordine di fonti della versione web:
 * - Switch / Switch 2: catalogo Nintendo > ricerca del sito Nintendo Europa > Steam
 * - PC / Steam Deck: Steam (copertina verticale, poi orizzontale) > Nintendo
 * - Retro: libretro-thumbnails
 * Restituisce l'indirizzo di un'immagine controllata (esiste davvero), che l'app mostra e tiene in cache.
 */
class CoverFinder(private val net: Net, private val catalog: Catalog, private val nintendo: NintendoEu, private val steam: Steam) {

    sealed interface Outcome {
        data class Found(val url: String, val fonte: String) : Outcome
        data object NotInCatalog : Outcome
        data class Failed(val why: String) : Outcome
    }

    fun find(g: Game): Outcome {
        val tried = ArrayList<String>()
        for ((src, url) in candidates(g)) {
            val u = url() ?: continue
            if (u in tried) continue
            tried += u
            val ok = verify(u) ?: continue
            return Outcome.Found(ok, src)
        }
        return if (tried.isEmpty()) Outcome.NotInCatalog else Outcome.Failed("immagini non scaricabili")
    }

    /** Controlla che l'immagine esista. Per libretro segue i "collegamenti" (file di testo con il nome dell'immagine vera). */
    fun verify(url: String): String? {
        val p = net.probe(url) ?: return null
        if (p.isImage) return url
        if (url.contains("libretro-thumbnails") && !p.atLeast2k) {
            val name = String(p.head, Charsets.UTF_8).trim()
            if (name.endsWith(".png") && '\n' !in name && ".." !in name && '/' !in name) {
                val real = url.substringBeforeLast('/') + "/" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                if (net.probe(real)?.isImage == true) return real
            }
        }
        return null
    }

    private fun candidates(g: Game): Sequence<Pair<String, () -> String?>> = sequence {
        val plat = g.piattaforma
        val sid = g.steamId ?: Regex("/steam/apps/(\\d+)/").find(g.copertinaUrl.orEmpty())?.groupValues?.get(1)
        if (plat == "Retro") {
            val hit = catalog.exact(g.titolo, "Retro")?.takeIf { g.sistema == null || it.sistema == g.sistema }
                ?: catalog.exact(g.titolo, "Retro")
            hit?.img?.takeIf { it.isNotEmpty() }?.let { yield("libretro" to { it }) }
            return@sequence
        }
        val pc = plat == "PC" || plat == "Steam Deck"
        val steamId = sid ?: catalog.exact(g.titolo, "PC")?.steamId
        suspend fun SequenceScope<Pair<String, () -> String?>>.steamOnes() {
            if (steamId != null) {
                yield("Steam" to { Steam.capsule(steamId) })
                yield("Steam" to { Steam.header(steamId) })
                yield("Steam" to { runCatching { steam.details(steamId)?.header }.getOrNull() })
            }
        }
        suspend fun SequenceScope<Pair<String, () -> String?>>.nintendoCat() {
            val hit = catalog.exact(g.titolo, if (pc) "Switch" else plat)
            if (hit != null && hit.fonte == "Nintendo" && hit.img.isNotEmpty()) yield("eShop" to { hit.img })
        }
        suspend fun SequenceScope<Pair<String, () -> String?>>.nintendoSite() {
            if (pc) return
            yield("Nintendo" to {
                val k = titleKey(g.titolo)
                runCatching { nintendo.search(k, 15) }.getOrNull()
                    ?.filter { titleKey(it.titolo) == k && it.img.isNotEmpty() }
                    ?.sortedBy { if (it.piattaforma == plat) 0 else 1 }
                    ?.firstOrNull()?.img
            })
        }
        when {
            pc -> { steamOnes(); nintendoCat() }
            plat == "Switch 2" -> { nintendoSite(); nintendoCat(); steamOnes() }
            else -> { nintendoCat(); nintendoSite(); steamOnes() }
        }
    }
}
