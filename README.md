# Il mio Backlog — app Android

App Android nativa (Kotlin + Jetpack Compose) del backlog di videogiochi. Funziona senza Claude, senza server
e senza API a pagamento: i dati restano sul telefono e l'app legge da sola le fonti pubbliche.

## Fonti online (dal telefono)
| Cosa | Fonte |
|---|---|
| Ricerca giochi Switch / Switch 2, catalogo Nintendo settimanale, uscite Nintendo | ricerca pubblica del sito Nintendo Europa |
| Ricerca giochi PC, dati e copertine PC, uscite PC | negozio Steam (pagine pubbliche) |
| Copertine retro | libretro-thumbnails (GitHub) |
| Durate e voto | HowLongToBeat (ricerca del sito, non ufficiale) |
| Prezzi eShop, upgrade per Switch 2 | sito e negozio Nintendo (stesse richieste di nintendo.it) |
| PC Game Pass | elenchi pubblici di xbox.com |
| Usato e valore dei giochi fisici | CEX, Subito, Vinted, Amazon (pagine di ricerca) |
| Guide, percorsi e mappe | Wikipedia, Wikidata e wiki MediaWiki (Fandom, wiki.gg…), con la loro licenza |
| Mappe della comunità | ramo `mappe` di questo repository |
| Testo nelle foto | riconoscimento sul telefono (ML Kit), le foto non vengono inviate |

Cataloghi iniziali (`app/src/main/assets`) e calendario di partenza vengono dalla versione web del backlog.

## Installare
Ogni push su `main` compila l'APK con GitHub Actions e lo pubblica nella pagina **Releases**:
aprila dal telefono, scarica `IlMioBacklog-*.apk` e aprilo.

## Sviluppo
- `./gradlew :core:test` — logica (formati, ricerca, fonti) in Kotlin puro, anche senza Android SDK.
- `./gradlew :app:assembleRelease` — APK (serve l'Android SDK).
