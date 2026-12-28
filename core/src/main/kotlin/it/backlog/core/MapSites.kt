package it.backlog.core

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Siti specializzati in mappe interattive (Map Genie, Wand, IGN Maps, Mapmaster…). L'app NON copia i loro dati:
 * legge solo l'elenco pubblico dei giochi di ogni sito per trovare la pagina giusta, e la apre nel browser interno.
 */
object MapSites {
    data class Site(
        val name: String,
        val index: String,
        val linkRx: Regex,
        /** false: l'indirizzo di un gioco si ricava solo dall'elenco, non si può indovinare dal titolo */
        val guessable: Boolean = true,
        /** lettura dell'elenco per i siti che scrivono anche il nome dei giochi (senza: basta l'identificativo) */
        val read: ((String) -> List<Entry>)? = null,
        val url: (String) -> String,
    )

    /** Un gioco nell'elenco di un sito: i nomi con cui può comparire e la pagina delle sue mappe. */
    data class Entry(val names: List<String>, val url: String)

    /** Mappa dedicata a una sola serie: vale solo per i titoli che corrispondono a [title]. */
    data class Dedicated(val name: String, val url: String, val title: Regex)

    /** Cambia quando si aggiungono siti: le guide già aperte rifanno la ricerca da sole. */
    const val VERSION = 2
    const val FOUND = "trovato"
    const val UNREACHABLE = "sito non raggiungibile"

    /** Esito della ricerca su un sito: trovato (con link), non presente, oppure sito non raggiungibile. */
    data class Result(val site: String, val link: SavedLink?, val status: String)

    private val NOT_GAMES = setOf(
        "login", "register", "pro", "about", "contact", "privacy", "terms", "faq", "blog", "news", "maps", "games", "search",
        "account", "settings", "upgrade", "api", "static", "assets", "images", "img", "css", "js", "app", "apps", "download", "discord",
        "en", "es", "fr", "de", "it", "ja", "ko", "pt", "ru", "zh", "hi", "th", "pl", "tr", "cookie-policy", "sitemap",
    )

    val SITES = listOf(
        Site("Map Genie", "https://mapgenie.io/", Regex("(?:https?://mapgenie\\.io)?/([a-z0-9]+(?:-[a-z0-9]+)*)(?:/maps/[a-z0-9-]+)?[\"'/?#]")) { "https://mapgenie.io/$it" },
        Site("Wand", "https://wand.com/maps", Regex("/maps/([a-z0-9]+(?:-[a-z0-9]+)+)")) { "https://wand.com/maps/$it" },
        Site("IGN Maps", "https://www.ign.com/maps", Regex("/maps/([a-z0-9]+(?:-[a-z0-9]+)*)")) { "https://www.ign.com/maps/$it" },
        // la mappa del sito elenca un file per ogni gioco
        Site("Mapmaster", "https://mapmaster.io/sitemap.xml", Regex("sitemap-game-([a-z0-9-]+)\\.xml")) { "https://mapmaster.io/games/$it" },
        Site("GameMaps", "https://www.gamemaps.net/", Regex("/game/([A-Za-z0-9_]+)\""), guessable = false, read = { h ->
            Regex("href=\"/game/([A-Za-z0-9_]+)\"(?:(?!href=).){0,500}?alt=\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL).findAll(h)
                .map { m -> Entry(listOf(unescape(m.groupValues[2]), m.groupValues[1].replace('_', ' ')), "https://www.gamemaps.net/game/${m.groupValues[1]}") }.toList()
        }) { "https://www.gamemaps.net/game/$it" },
        Site("Gamepressure", "https://www.gamepressure.com/maps/", Regex("\"/([a-z0-9-]+)/[a-z0-9-]+/z[0-9a-f]+\""), guessable = false, read = ::gamepressure) { "https://www.gamepressure.com/$it/" },
        Site("TH.GL", "https://www.th.gl/", Regex("https://([a-z0-9-]+)\\.th\\.gl\""), guessable = false, read = { h ->
            Regex("<a href=\"(https://[a-z0-9-]+\\.th\\.gl)\"[^>]*>([^<]{3,80})</a>").findAll(h).filter { it.groupValues[1] !in TH_GL_PAGES }
                .map { m -> Entry(listOf(unescape(m.groupValues[2])), m.groupValues[1]) }.toList()
        }) { "https://$it.th.gl" },
        Site("Game-Maps", "https://game-maps.com/", Regex("game-maps\\.com/([A-Za-z0-9-]+)/"), guessable = false, read = ::gameMapsCom) { "https://game-maps.com/$it/" },
    )

    /** PinDrop vieta le letture automatiche: l'app non lo contatta, ha solo i collegamenti alle sue mappe. */
    private val PINDROP = listOf(
        "enshrouded", "palworld", "sons-of-the-forest", "the-forest", "project-zomboid", "bellwright", "kenshi", "7-days-to-die", "medieval-dynasty",
        "planet-crafter", "hollow-knight", "hollow-knight-silksong", "subnautica", "subnautica-below-zero", "subnautica-2", "satisfactory", "green-hell",
        "abiotic-factor", "valheim", "icarus", "gta-6",
    ).map { Entry(listOf(it), "https://pindrop.gg/$it/map") }

    fun pindrop(titles: List<String>): Result =
        best(PINDROP, titles)?.let { Result("PinDrop", SavedLink("PinDrop", it.url), FOUND) } ?: Result("PinDrop", null, "non ha questo gioco")

    /** siti controllati a ogni ricerca (oltre a SITES: PinDrop e Fextralife) */
    val SITE_COUNT get() = SITES.size + 2

    private val TH_GL_PAGES = setOf("https://www.th.gl", "https://app.th.gl", "https://assets.th.gl", "https://a.th.gl")

    private fun unescape(s: String) = s.replace("&#x27;", "'").replace("&#39;", "'").replace("&#039;", "'").replace("&amp;", "&").replace("&quot;", "\"").trim()

    /** Gamepressure ha più mappe per gioco: si tiene la principale ("interactive-map"), se c'è. */
    private fun gamepressure(h: String): List<Entry> =
        Regex("<a href=\"/([a-z0-9-]+)/([a-z0-9-]+)/(z[0-9a-f]+)\"[^>]*title=\"([^\"]*)\"").findAll(h).toList().groupBy { it.groupValues[1] }.map { (slug, ms) ->
            val m = ms.firstOrNull { it.groupValues[2] == "interactive-map" } ?: ms.first()
            Entry(
                listOf(slug, unescape(m.groupValues[4]).substringBefore(":").replace(Regex("(?i)interactive map.*"), "")),
                "https://www.gamepressure.com/$slug/${m.groupValues[2]}/${m.groupValues[3]}",
            )
        }

    private val FILLER = Regex("(?i)\\b(all|maps?|walkthroughs?|guides?|starter|revealed|full|game|asp)\\b")

    /** Game-Maps.com: il nome del gioco è nel testo del collegamento ("Baldur's Gate 3 - Maps") o nell'indirizzo. */
    private fun gameMapsCom(h: String): List<Entry> =
        Regex("<a[^>]+href=\"(https://game-maps\\.com/[A-Za-z0-9-]+/([A-Za-z0-9-]+)(?:\\.asp)?)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(h)
            .filter { "gamingpc" !in it.groupValues[1] && "old-game-maps" !in it.groupValues[1] }
            .map { m ->
                val text = unescape(m.groupValues[3].replace(Regex("<[^>]+>"), " ")).split(" - ")[0]
                Entry(listOf(text, m.groupValues[2].replace('-', ' ')).filter { FILLER.containsMatchIn(it) || it.length > 12 }.map { it.replace(FILLER, " ").trim() }.filter { it.length >= 3 }, m.groupValues[1])
            }.filter { it.names.isNotEmpty() }.toList()

    private fun zelda(name: String) = Regex("zelda.*\\b$name\\b")
    private fun pokemon(names: String) = Regex("^pokemon\\b.*\\b($names)\\b")

    /** Mappe curate per una sola serie (indirizzi controllati a mano). */
    val DEDICATED = listOf(
        Dedicated("Zelda Dungeon", "https://www.zeldadungeon.net/tears-of-the-kingdom-interactive-map", zelda("tears of the kingdom")),
        Dedicated("Zelda Dungeon", "https://www.zeldadungeon.net/breath-of-the-wild-interactive-map", zelda("breath of the wild")),
        Dedicated("Zelda Dungeon", "https://www.zeldadungeon.net/links-awakening-interactive-map", zelda("links? s? ?awakening")),
        Dedicated("Object Map", "https://objmap-totk.zeldamods.org/", zelda("tears of the kingdom")),
        Dedicated("Object Map", "https://objmap.zeldamods.org/", zelda("breath of the wild")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/paldea/", pokemon("scarlet|violet|scarlatto|violetto")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/galar/", pokemon("sword|shield|spada|scudo")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/hisui/", pokemon("arceus")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/lumiosecity/", pokemon("legends z a|leggende z a")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/alola/", pokemon("sun|moon|sole|luna|ultrasole|ultraluna")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/kalos/", Regex("^pokemon (x|y)\\b")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/unova/", pokemon("black|white|nero|bianco|nera|bianca")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/sinnoh/", pokemon("diamond|pearl|platinum|diamante|perla|platino")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/hoenn/", pokemon("ruby|sapphire|emerald|rubino|zaffiro|smeraldo")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/johto/", pokemon("heartgold|soulsilver|crystal|cristallo|gold|silver|oro|argento")),
        Dedicated("Serebii Pokéarth", "https://www.serebii.net/pokearth/kanto/", pokemon("let s go|firered|leafgreen|rosso fuoco|verde foglia|red|blue|yellow|rosso|giallo")),
        Dedicated("Chunkbase (mappa dal seed)", "https://www.chunkbase.com/apps/seed-map", Regex("^minecraft( (java|bedrock|nintendo|switch|edition|2|for|and))*$")),
        Dedicated("Satisfactory Calculator", "https://satisfactory-calculator.com/en/interactive-map", Regex("^satisfactory\\b")),
        Dedicated("HoYoLAB (ufficiale)", "https://act.hoyolab.com/ys/app/interactive-map/index.html", Regex("^genshin impact\\b")),
        Dedicated("UESP (Elder Scrolls)", "https://en.uesp.net/wiki/UESPWiki:Maps", Regex("elder scrolls.*\\b(skyrim|oblivion|morrowind)\\b|^(skyrim|oblivion|morrowind)\\b")),
    )

    fun dedicated(titles: List<String>): List<Dedicated> {
        val t = titles.filter { it.isNotBlank() }.map { fold(it.replace(Regex("[™®©]"), "")) }
        // spin-off che non hanno la mappa della regione
        val spinOff = t.any { Regex("^pokemon\\b.*\\b(dungeon|ranger|colosseum|stadium|snap|pinball|quest|masters|unite)\\b").containsMatchIn(it) }
        return DEDICATED.filter { d -> t.any { d.title.containsMatchIn(it) } && !(spinOff && d.name.startsWith("Serebii")) }.distinctBy { it.name }
    }

    /** I giochi dell'elenco di un sito, con i nomi e la pagina. */
    fun entries(site: Site, html: String): List<Entry> {
        val h = html.replace("\\/", "/")
        return site.read?.invoke(h) ?: parseIndex(site, h).map { Entry(listOf(it), site.url(it)) }
    }

    /** Gli identificativi dei giochi presenti nella pagina-elenco di un sito (anche dentro i dati JSON della pagina). */
    fun parseIndex(site: Site, html: String): Set<String> =
        site.linkRx.findAll(html.replace("\\/", "/")).map { it.groupValues[1] }
            .filter { it.length >= 3 && it !in NOT_GAMES && !it.all(Char::isDigit) }.toCollection(LinkedHashSet())

    private val STOP = setOf(
        "the", "of", "and", "a", "an", "edition", "remastered", "deluxe", "complete", "definitive", "nintendo", "game", "tm", "directors", "cut",
        "ultimate", "enhanced", "scholarship", "pc", "playstation", "for",
    )
    /** parole che fanno di "Final Fantasy VII Rebirth" un gioco diverso da "Final Fantasy VII" */
    private val OTHER_GAME = setOf("rebirth", "remake", "reunion", "remix", "intergrade", "online", "multiplayer", "tactics", "prologue", "resynced", "dlc")

    private val SPLIT = Regex("[:–—]| - ")

    /** Le parole che contano di un titolo, uguali per siti che lo scrivono in modi diversi ("assassin-s-creed", "gta-6"). */
    private fun words(s: String): List<String> {
        val f = " " + baseTitle(s.replace("Δ", " delta ").replace('-', ' ').replace('_', ' ')) + " "
        val x = f.replace(" s t a l k e r ", " stalker ").replace(Regex("([a-z]{2,}) s "), "$1s ").replace(" gta ", " grand theft auto ")
            .replace(Regex(" ac(\\d*) "), " assassins creed $1 ").replace(" nfs ", " need for speed ").replace(Regex(" (nintendo )?switch( 2)? (?=$)"), " ")
        return arabic(x.trim().replace(Regex("\\s+"), " ")).split(" ").filter { it.isNotEmpty() && it !in STOP }
    }

    private fun numbers(w: Collection<String>) = w.filter { it.all(Char::isDigit) }.toSet()

    /** Quanto un nome dell'elenco ("monster-hunter-stories-3") corrisponde ai titoli del gioco: 0..1. */
    fun score(name: String, titles: List<String>): Double = titles.maxOfOrNull { score(words(name), it) } ?: 0.0

    private fun score(nl: List<String>, title: String): Double {
        val n = nl.toSet()
        val fl = words(title); val full = fl.toSet()
        if (n.isEmpty() || full.isEmpty()) return 0.0
        if (n == full || nl.joinToString("") == fl.joinToString("")) return 1.0
        val parts = title.split(SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            // "The Elder Scrolls IV: Oblivion" è "Oblivion Remastered"
            val tail = words(parts.last())
            if (tail.toSet() == n && tail.joinToString("").length >= 6) return 0.9
        }
        // capitoli diversi: "Hades" non è "Hades II"
        if (numbers(n) != numbers(full) && nl.joinToString("").filter(Char::isDigit) != numbers(full).joinToString("")) return 0.0
        val numbered = numbers(full).isNotEmpty()
        if (parts.size > 1 && numbered) {
            // "The Witcher 3" è "The Witcher 3: Wild Hunt"; senza un numero no: "Hollow Knight" non è "Hollow Knight: Silksong"
            val head = words(parts[0])
            if (numbers(head) == numbers(full) && (head.toSet() == n || head.joinToString("") == nl.joinToString(""))) return 0.85
        }
        if (n.containsAll(full)) {
            val extra = n - full
            // doppie versioni: "Pokémon Violet" è nella pagina di "Pokémon Scarlet & Violet"
            if ("pokemon" in full && full.size >= 2 && extra.size == 1 && OTHER_GAME.none { it in extra }) return 0.8
            // un remake con lo stesso nome dell'originale ("Resident Evil 4 Remake"); Final Fantasy VII invece sono giochi diversi
            if (extra == setOf("remake") && "fantasy" !in full) return 0.8
            return if (numbered && nl.take(fl.size) == fl && OTHER_GAME.none { it in extra }) 0.8 else 0.0
        }
        return if (full.containsAll(n) && OTHER_GAME.none { it in full - n }) n.size.toDouble() / full.size else 0.0
    }

    private const val MIN = 0.74
    /** sotto questo numero di giochi la pagina letta non è l'elenco */
    private const val MIN_LIST = 10
    private const val RETRY_MS = 4000L

    fun bestMatch(slugs: Collection<String>, titles: List<String>): String? = best(slugs.map { Entry(listOf(it), it) }, titles)?.url

    /** La pagina del gioco nell'elenco; a parità, quella col nome più corto ("GTA V" prima di "GTA V Enhanced"). */
    fun best(entries: List<Entry>, titles: List<String>): Entry? =
        entries.map { e -> e to (e.names.maxOfOrNull { score(it, titles) } ?: 0.0) }.filter { it.second >= MIN }
            .minWithOrNull(compareBy({ -it.second }, { it.first.names.minOf(String::length) }))?.first

    /** "Monster Hunter Stories 3: Twisted Reflection" -> monster-hunter-stories-3-twisted-reflection, monster-hunter-stories-3 … */
    fun slugs(titles: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (t in titles.filter { it.isNotBlank() }) {
            val full = baseTitle(t)
            val head = baseTitle(t.split(Regex("[:–—]| - "))[0])
            for (b in listOf(full, full.removePrefix("the legend of "), head, head.removePrefix("the legend of "))) {
                val s = b.trim().replace(Regex("\\s+"), "-")
                if (s.length >= 3) out += s
            }
            if (full.startsWith("the legend of zelda")) out += full.removePrefix("the legend of ").replace(' ', '-')
        }
        return out.take(6)
    }

    /** Elenchi già scaricati (sito -> quando, giochi): cercando per più giochi di fila non si riscaricano. */
    private val cache = ConcurrentHashMap<String, Pair<Long, List<Entry>>>()

    private class Reader(net: Net) {
        private val client: OkHttpClient = net.client.newBuilder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(25, TimeUnit.SECONDS).build()

        /** codice HTTP, testo della pagina (solo se serve) e indirizzo finale; null se il sito non risponde */
        fun get(url: String, body: Boolean = true): Triple<Int, String, String>? = runCatching {
            client.newCall(Request.Builder().url(url).header("User-Agent", BROWSER_UA).header("Accept", "text/html,application/xml").header("Accept-Language", "en-US,en;q=0.9").build())
                .execute().use { r -> Triple(r.code, if (r.code == 200 && body) r.body?.string().orEmpty() else "", r.request.url.toString()) }
        }.getOrNull()
    }

    /** Cerca il gioco su tutti i siti insieme, più le mappe dedicate alla serie e quella di Fextralife. */
    fun find(net: Net, titles: List<String>): List<Result> {
        val rd = Reader(net)
        val names = titles.filter { it.isNotBlank() }
        val jobs: List<Callable<Result?>> = dedicated(names).map { d -> Callable<Result?> { checkDedicated(rd, d) } } +
            SITES.map { site -> Callable<Result?> { search(rd, site, names) } } +
            Callable<Result?> { pindrop(names) } + Callable<Result?> { fextralife(net, rd, names) }
        val ex = Executors.newFixedThreadPool(6)
        try {
            val res = jobs.map { j -> ex.submit(j) }.mapNotNull { f -> runCatching { f.get() }.getOrNull() }
            val general = SITES.map { it.name }
            // senza rete anche Fextralife non ha risposto: il collegamento già trovato resta
            val offline = res.filter { it.site in general }.all { it.status == UNREACHABLE }
            return if (offline) res.map { if (it.site == "Fextralife" && it.link == null) it.copy(status = UNREACHABLE) else it } else res
        } finally { ex.shutdown() }
    }

    private fun search(rd: Reader, site: Site, titles: List<String>): Result {
        val saved = cache[site.name]?.takeIf { System.currentTimeMillis() - it.first < 6 * 3_600_000 }?.second
        fun read(r: Triple<Int, String, String>?) = if (r?.first == 200) entries(site, r.second) else emptyList()
        var idx = if (saved == null) rd.get(site.index) else null
        var list = saved ?: read(idx)
        // al primo contatto Map Genie e IGN possono rispondere senza l'elenco: si richiede una volta sola, poi si lascia stare
        if (idx != null && list.size < MIN_LIST) { Thread.sleep(RETRY_MS); idx = rd.get(site.index) ?: idx; list = read(idx) }
        if (list.size >= MIN_LIST) {
            if (saved == null) cache[site.name] = System.currentTimeMillis() to list
            val m = best(list, titles) ?: return Result(site.name, null, "non ha questo gioco")
            return Result(site.name, SavedLink(site.name, m.url), FOUND)
        }
        // elenco non leggibile: si provano gli indirizzi più probabili
        var reached = idx != null && idx.first !in REFUSED
        if (site.guessable) for (sl in slugs(titles).filter { score(it, titles) >= MIN }) {
            val r = rd.get(site.url(sl), body = false) ?: continue
            if (r.first in REFUSED) continue
            reached = true
            if (r.first == 200) return Result(site.name, SavedLink(site.name, site.url(sl)), FOUND)
        }
        return Result(site.name, null, if (reached) "non trovato" else UNREACHABLE)
    }

    /** risposte di un sito che rifiuta i controlli automatici: non dicono se la pagina esiste */
    private val REFUSED = setOf(401, 403, 429, 503)

    /** Le mappe dedicate hanno un indirizzo noto: si scartano solo se la pagina non esiste più. */
    private fun checkDedicated(rd: Reader, d: Dedicated): Result? {
        val r = rd.get(d.url, body = false)
        return if (r != null && r.first in setOf(404, 410)) null else Result(d.name, SavedLink(d.name, d.url), FOUND)
    }

    /** La pagina "Interactive Map" della wiki di Fextralife del gioco (se manca, il sito risponde 404). */
    private fun fextralife(net: Net, rd: Reader, titles: List<String>): Result {
        val w = WebWikis.findFextralife(net, titles) ?: return Result("Fextralife", null, "non ha questo gioco")
        for (p in listOf("Interactive+Map", "Interactive+Maps", "Maps", "Map")) {
            val r = rd.get(w.url + p, body = false)
            if (r?.first == 200 && r.third.contains("map", ignoreCase = true)) return Result("Fextralife", SavedLink("Fextralife", w.url + p), FOUND)
        }
        return Result("Fextralife", null, "non ha mappe di questo gioco")
    }
}
