package it.backlog.core

import kotlin.math.max

/** Testo letto in una foto, riga per riga, con l'altezza delle lettere (i titoli sono scritti più grandi). */
data class RigaFoto(val testo: String, val altezza: Float = 1f)

/** Capire cosa c'è in una foto a partire dal testo letto sul telefono. */
object Foto {
    private val NOISE = Regex("(?i)^(nintendo( switch( 2)?)?|switch|playstation|ps[45]|xbox|pegi|www\\..*|only on.*|game ?key.*|hac.*|bee.*|[0-9 .,:/%€$-]+|deluxe|edition|play|gioca|continua|installa|aggiorna|libreria|store|home|opzioni|menu|esci|ok)$")
    private fun clean(s: String) = s.replace(Regex("[™®©|_•·]"), " ").replace(Regex("\\s+"), " ").trim()

    /** "SPLAT0ON" -> "SPLATOON", "Pikmin4" -> "Pikmin 4": gli scambi tipici tra lettere e numeri. */
    private fun raddrizza(s: String) = s.replace(Regex("(?<=\\p{L})[015]+(?=\\p{L})")) { m -> m.value.map { c -> when (c) { '0' -> 'o'; '1' -> 'l'; else -> 's' } }.joinToString("") }
        .replace(Regex("(?<=\\p{L})(?=\\d)"), " ")
    /** Sui dorsi il nome della console è sulla stessa riga del titolo. */
    private val CONSOLE = Regex("(?i)^(nintendo\\s*switch(\\s*2(?=\\s))?(?!\\s+sports)|playstation\\s*\\d?|ps[45]|xbox( one| series x)?)\\s+(?=\\S)|\\s+nintendo\\s*switch(\\s*2)?$")

    // ---------------------------------------------------------------- tanti giochi da una foto
    data class Riconosciuto(val letto: String, val hit: CatalogHit, val sicuro: Boolean)

    /**
     * I giochi del catalogo nominati nella foto. Si provano le righe da sole e unite a quelle vicine, perché sulle
     * copertine e sui dorsi un titolo occupa spesso due righe.
     */
    fun giochi(righe: List<RigaFoto>, cerca: (String) -> List<CatalogHit>): List<Riconosciuto> {
        val l = righe.map { it.copy(testo = raddrizza(clean(it.testo)).let { t -> if (NOISE.matches(t)) t else t.replace(CONSOLE, "") }) }.filter { r -> r.testo.count(Char::isLetterOrDigit) >= 3 && !NOISE.matches(r.testo) }.take(160)
        data class C(val from: Int, val to: Int, val text: String, val hit: CatalogHit, val score: Double)
        val all = ArrayList<C>()
        for (i in l.indices) for (n in 1..3) {
            if (i + n > l.size) break
            val t = l.subList(i, i + n).joinToString(" ") { it.testo }
            if (t.length !in 3..90) continue
            val best = cerca(t).map { h -> h to somiglia(t, h.titolo) }.maxWithOrNull(compareBy<Pair<CatalogHit, Double>> { it.second }.thenByDescending { it.first.titolo.length }) ?: continue
            // una parola sola ("Inside", "Journey") deve essere scritta identica
            val words = fold(best.first.titolo).split(" ").size
            val min = if (words == 1) 0.99 else if (words == 2) 0.88 else 0.8
            if (best.second >= min) all += C(i, i + n, t, best.first, best.second)
        }
        val used = BooleanArray(l.size)
        val out = ArrayList<Riconosciuto>()
        for (c in all.sortedWith(compareByDescending<C> { it.score * 10 + fold(it.hit.titolo).length / 12.0 }.thenBy { it.from })) {
            if ((c.from until c.to).any { used[it] }) continue
            for (i in c.from until c.to) used[i] = true
            if (out.none { titleKey(it.hit.titolo) == titleKey(c.hit.titolo) }) out += Riconosciuto(c.text, c.hit, c.score >= 0.95)
        }
        return out.sortedBy { r -> l.indexOfFirst { r.letto.startsWith(it.testo) } }
    }

    /** Quanto un testo letto male somiglia a un nome: 1 = uguale. Conta le lettere da cambiare (la lettura scambia 0/O, l/I, rn/m). */
    fun somiglia(x: String, y: String): Double {
        val letto = raddrizza(x); val nome = raddrizza(y)
        val a = ocr(letto); val b = ocr(nome)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        // numeri diversi: "Splatoon 2" e "Splatoon 3" differiscono di una sola lettera ma sono due giochi
        val na = Regex("\\d+").findAll(arabic(fold(letto))).map { it.value }.toSet(); val nb = Regex("\\d+").findAll(arabic(fold(nome))).map { it.value }.toSet()
        if (na != nb) return 0.0
        return 1 - dist(a, b).toDouble() / max(a.length, b.length)
    }
    private fun ocr(s: String) = fold(s).replace(" ", "").replace('0', 'o').replace('1', 'l').replace('i', 'l').replace("rn", "m").replace("vv", "w")
    private fun dist(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    // ---------------------------------------------------------------- inquadra lo schermo
    data class Trovato(val nome: String, val letto: String, val punti: Double, /** la wiki della pagina, se non è quella principale (di solito la versione italiana) */ val api: String? = null)

    /** Frasi da provare, dalla più promettente: le righe corte scritte in grande (nome del boss, della zona, dell'oggetto). */
    fun frasi(righe: List<RigaFoto>, n: Int = 12): List<String> {
        val big = righe.maxOfOrNull { it.altezza } ?: return emptyList()
        return righe.map { it.copy(testo = clean(it.testo)) }
            .filter { r -> r.testo.count(Char::isLetter) >= 3 && r.testo.length <= 60 && r.testo.split(" ").size <= 8 && !NOISE.matches(r.testo) }
            .sortedByDescending { r -> r.altezza / big * 2 + (if (r.testo.first().isUpperCase()) 0.6 else 0.0) + (if (r.testo.split(" ").size in 1..5) 0.5 else 0.0) - (if (r.testo.endsWith(".")) 0.8 else 0.0) }
            .map { it.testo.trim(' ', '.', ',', ':', ';', '-', '!', '"') }.distinctBy { fold(it) }.take(n)
    }

    /** Le pagine già conosciute del gioco (checklist, segnaposti, indice della guida) nominate nella foto. */
    fun conosciuti(righe: List<RigaFoto>, nomi: Collection<String>): List<Trovato> {
        val lines = righe.map { clean(it.testo) }.filter { it.count(Char::isLetter) >= 3 }
        val cand = lines + lines.zipWithNext { a, b -> "$a $b" }
        val out = ArrayList<Trovato>()
        for (n in nomi.distinctBy { fold(it) }) {
            val bare = n.replace(Regex("\\s*\\(.*?\\)$"), "")
            val k = fold(bare); if (k.length < 4) continue
            var best = 0.0; var from = ""
            for (c in cand) {
                val f = fold(c)
                // dentro una frase il nome deve esserci per intero; da solo può avere qualche lettera letta male
                val s = if (" $f ".contains(" $k ")) (if (f == k) 1.0 else 0.93) else if (kotlin.math.abs(f.length - k.length) <= 3) somiglia(c, bare) else 0.0
                if (s > best) { best = s; from = c }
            }
            if (best >= (if (k.length <= 6) 0.93 else 0.84)) out += Trovato(n, from, best + k.length / 200.0)
        }
        return out.sortedByDescending { it.punti }.take(12)
    }

    /** "Margit, Presagio Caduto", "Godrick l'Innestato" -> il nome proprio, che è uguale in tutte le lingue. */
    internal fun nomeProprio(s: String): String? = Regex("^(\\p{Lu}[\\p{L}'’-]{3,})(?:,\\s|\\s(?:il|lo|la|i|gli|le|the|of|di|del|della|dell['’]\\p{L}+)\\s|\\s(?:l|dell)['’])").find(s)?.groupValues?.get(1)

    /**
     * Cerca nella wiki le scritte lette sullo schermo. Con il gioco in italiano si prova anche la versione italiana
     * della wiki, che dice il nome inglese della stessa pagina (se non lo dice, si tiene la pagina italiana). [mie] toglie le pagine di altri giochi.
     */
    fun nellaWiki(net: Net, w: MediaWiki, righe: List<RigaFoto>, mie: (List<String>) -> List<String>): List<Trovato> {
        val it = if ("fandom.com/api.php" in w.api) MediaWiki(net, w.api.replace("fandom.com/api.php", "fandom.com/it/api.php")) else null
        val itOk = it != null && runCatching { it.search("a", 1); true }.getOrDefault(false)
        val out = frasi(righe, 8).parallel(4, 30) { f ->
            val name = nomeProprio(f)
            fun score(t: String) = somiglia(f, t.replace(Regex("\\s*\\(.*?\\)$"), "")).let { s -> if (s < 0.78 && name != null && (fold(t) == fold(name) || nomeProprio(t)?.let(::fold) == fold(name))) 0.78 else s }
            fun hits(x: MediaWiki, n: Int) = (runCatching { x.search(f, n) }.getOrDefault(emptyList()) + (if (name == null) emptyList() else runCatching { x.search(name, n) }.getOrDefault(emptyList()))).map { it.title }.distinct()
            val a = hits(w, 5).map { t -> Trovato(t, f, score(t)) }
            val b = if (!itOk) emptyList() else runCatching {
                hits(it!!, 4).map { t -> t to score(t) }.filter { p -> p.second >= 0.75 }.map { (t, s) -> it.altraLingua(t, "en")?.let { en -> Trovato(en, f, s) } ?: Trovato(t, f, s - 0.02, it.api) }
            }.getOrDefault(emptyList())
            a + b
        }.filterNotNull().flatten().filter { it.punti >= 0.72 }.filter { "/" !in it.nome && "disambig" !in it.nome }
            .sortedWith(compareByDescending<Trovato> { it.punti }.thenBy { it.nome.length })
            .distinctBy { it.letto + fold(it.nome.replace(Regex("\\s*\\(.*?\\)$"), "")) }.distinctBy { fold(it.nome) }
        val ok = mie(out.filter { it.api == null }.map { it.nome }).toSet()
        return out.filter { it.api != null || it.nome in ok }.take(8)
    }
}
