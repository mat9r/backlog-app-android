package it.backlog.core

import kotlinx.serialization.Serializable

/** Dati personali della guida di un gioco: fonti scelte, checklist, segnaposti trovati sulle mappe, pagine salvate. */
@Serializable
data class GuideData(
    val wikiApi: String? = null,
    val wikiTitle: String? = null,
    val wikipediaIt: String? = null,
    val wikipediaEn: String? = null,
    val wikidata: String? = null,
    val sitoUfficiale: String? = null,
    /** true quando le fonti sono già state cercate automaticamente (per non rifarlo a ogni apertura) */
    val fontiCercate: Boolean = false,
    val checklist: List<CheckItem> = emptyList(),
    /** titolo della mappa -> id dei segnaposti segnati come trovati */
    val trovati: Map<String, List<String>> = emptyMap(),
    val salvate: List<String> = emptyList(),
    val recenti: List<String> = emptyList(),
)

@Serializable
data class CheckItem(val id: String, val testo: String, val fatto: Boolean = false)
