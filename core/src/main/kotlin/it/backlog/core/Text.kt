package it.backlog.core

import java.text.Normalizer

private val MARKS = Regex("\\p{Mn}+")
private val NON_ALNUM = Regex("[^a-z0-9]+")
private val TM = Regex("[™®©]")
private val S2_EDITION = Regex("\\b(nintendo switch 2 edition|switch 2 edition)\\b")
private val EDITIONS = Regex(
    "\\b(nintendo switch 2 edition|switch 2 edition|nintendo switch edition|digital deluxe edition|complete edition|" +
        "deluxe edition|definitive edition|ultimate edition|game of the year edition|goty edition|enhanced edition|" +
        "tarnished edition|remastered|hd)\\b",
)
private val BRACKETS = Regex("\\[[^\\]]*]|\\([^)]*\\)")
private val SPACES = Regex("\\s+")

/** Minuscole, senza accenti né punteggiatura: "Pokémon: Leggende" -> "pokemon leggende". */
fun fold(s: String?): String {
    if (s.isNullOrEmpty()) return ""
    val n = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "")
    return n.lowercase().replace(NON_ALNUM, " ").trim()
}

/** Chiave per confrontare titoli tra cataloghi diversi (toglie ™ e "Switch 2 Edition"). */
fun titleKey(s: String?): String =
    fold(s?.replace(TM, "")).replace(S2_EDITION, "").replace(SPACES, " ").trim()

/** Titolo "di base" per HowLongToBeat: senza edizioni, parentesi e simboli. */
fun baseTitle(s: String?): String {
    val noBr = (s ?: "").replace(BRACKETS, " ")
    return fold(noBr.replace(TM, "")).replace(EDITIONS, " ").replace(SPACES, " ").trim()
}

fun cleanTitle(s: String): String = s.replace(TM, "").replace(' ', ' ').replace(SPACES, " ").trim()

/** Le prime 4 cifre di una data o di un testo che contiene un anno plausibile. */
fun yearOf(s: String?): Int? = s?.let { Regex("\\b(19[7-9]\\d|20\\d\\d)\\b").find(it)?.groupValues?.get(1)?.toInt() }

private val ROMAN_NUMBERS = listOf("ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii", "xiii", "xiv", "xv", "xvi").withIndex().associate { (i, r) -> r to "${i + 2}" }
/** Numeri romani in cifre: "minecraft dungeons ii" = "minecraft dungeons 2". */
fun arabic(folded: String): String = folded.split(" ").joinToString(" ") { ROMAN_NUMBERS[it] ?: it }

/** I due titoli hanno gli stessi numeri? "Minecraft Dungeons" e "Minecraft Dungeons 2" no: sono giochi diversi. */
fun sameNumbers(a: String, b: String): Boolean {
    fun nums(s: String) = arabic(baseTitle(s)).split(" ").filter { it.isNotEmpty() && it.all(Char::isDigit) }.toSet()
    return nums(a) == nums(b)
}

private fun titleWords(s: String): Set<String> = arabic(baseTitle(s))
    .replace(Regex("\\b(the|of|a|il|la|lo|di|de|and|e)\\b"), " ").split(" ").filter { it.isNotBlank() }.toSet()

/** [name] contiene tutte le parole di [query]: "Rescue Team DX" per "Mystery Dungeon DX", non "Super Mystery Dungeon". */
fun coversTitle(name: String, query: String): Boolean = titleWords(name).containsAll(titleWords(query))

/** Possono essere lo stesso gioco? Se ognuno dei due ha una parola che all'altro manca, devono essere quasi uguali. */
fun mayBeSameGame(name: String, query: String): Boolean {
    val s = titleSimilarity(name, query)
    return s >= 0.8 || s >= 0.6 && (coversTitle(name, query) || coversTitle(query, name))
}

/**
 * Quanto si somigliano due titoli di giochi (0..1): parole in comune sul totale, con i numeri che devono coincidere
 * ("Hades" e "Hades II" non sono lo stesso gioco) e senza contare l'ordine delle parole ("Pokémon Leggende Z-A" =
 * "Leggende Pokémon: Z-A").
 */
fun titleSimilarity(a: String, b: String): Double {
    val toks = ::titleWords
    val ta = toks(a); val tb = toks(b)
    if (ta.isEmpty() || tb.isEmpty()) return 0.0
    val numA = ta.filter { it.all(Char::isDigit) }.toSet(); val numB = tb.filter { it.all(Char::isDigit) }.toSet()
    if (numA != numB) return 0.0
    val common = ta.intersect(tb).size.toDouble()
    return common / maxOf(ta.size, tb.size)
}
