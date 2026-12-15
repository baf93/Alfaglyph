# Fonti aperte: dizionari, frequenze, corpora, modelli

Licenze **lette sulla fonte il 15/12/2026** (link sotto). Compatibilità con GPLv3 secondo la lista ufficiale della FSF (https://www.gnu.org/licenses/license-list.html) e, per CC BY-SA, secondo Creative Commons (https://creativecommons.org/share-your-work/licensing-considerations/compatible-licenses/). Non è un parere legale.

## Il punto di partenza: cosa ci serve davvero

Per la tastiera classica servono quattro tipi di dati, per italiano e inglese:

1. **Lista di parole valide** (con le forme flesse: in italiano "mangiavamo", "dammelo"): per sapere cosa è una parola e cosa un errore.
2. **Frequenza di ogni parola**: per ordinare i suggerimenti e decidere le correzioni.
3. **Frequenza delle coppie e terne di parole** (n-grammi): per prevedere la parola successiva e scegliere fra candidati ("e" o "è", "a" o "ha").
4. **Emoji con le parole chiave** (facoltativo).

Non servono: modelli neurali (per ora), dataset di gesti per lo swipe (l'algoritmo non va addestrato, si tara a mano), alberi sintattici.

**Proposta**: le frequenze **le calcoliamo noi**, con uno strumento nostro che gira sul Mac, da testi con licenza pulita (Wikipedia soprattutto). Le liste di parole valide le prendiamo dai dizionari ortografici con licenza chiara. Così sappiamo esattamente da dove viene ogni numero, e il procedimento è ripetibile da chiunque (requisito della GPL: "forma preferita per la modifica" = testi di partenza + script).

## Fonti utilizzabili

| Fonte | Cosa dà | Licenza (verificata) | GPLv3 / Play | Serve? |
|---|---|---|---|---|
| **Dizionario italiano LibreOffice** (it_IT, LibreItalia, v5.1.1) — [README](https://raw.githubusercontent.com/LibreOffice/dictionaries/master/it_IT/README_it_IT.txt) | parole italiane valide con le regole di flessione (formato Hunspell) | **GPL 3** | sì, stessa licenza | **sì**: base delle parole italiane valide. Da controllare la cartella "legacy" con le note originali del progetto da cui deriva |
| **SCOWL** (Kevin Atkinson) — [Copyright](https://github.com/en-wl/wordlist/blob/v2/Copyright) | parole inglesi valide, divise in livelli di "comunità" (rozza frequenza) e varianti US/UK | permissiva tipo MIT ("use, copy, modify, distribute, and sell"), con avvisi da conservare | sì | **sì**: base delle parole inglesi. Usare i livelli fino a 70 (sopra 80 entrano altre condizioni, UKACD) |
| **Dizionario en_US LibreOffice** — [README](https://raw.githubusercontent.com/LibreOffice/dictionaries/master/en/README_en_US.txt) | come sopra, già in Hunspell | stesse condizioni di SCOWL | sì | alternativa a SCOWL; l'en_GB dice LGPL: meglio partire da SCOWL direttamente |
| **Wikipedia** (dump it, en) — [legal](https://dumps.wikimedia.org/legal.html) | testo per contare frequenze di parole e n-grammi | **CC BY-SA 4.0** e GFDL | CC BY-SA 4.0 → GPLv3 compatibile **solo in un verso** (CC e FSF) | **sì**: fonte principale delle frequenze. Limite: lingua enciclopedica, poco "chat" |
| **Tatoeba** (frasi) — [downloads](https://tatoeba.org/en/downloads) | frasi brevi e colloquiali in it e en | CC BY 2.0 FR; **un sottoinsieme in CC0** | CC0 sì senza condizioni | **sì, per i test**: frasi per misurare la qualità della tastiera (battiture simulate). Forse un po' anche per le frequenze del parlato |
| **Google Books Ngram** (v3) — [pagina](https://storage.googleapis.com/books/ngrams/books/datasetsv3.html) | n-grammi già contati da milioni di libri | **CC BY 3.0** | CC BY 3.0 non è nella lista FSF (lo è la 4.0); basta attribuzione. Tenerlo come file dati separato | **forse**: ottimo per le coppie di parole, ma lingua dei libri e file enormi. Da decidere dopo aver visto i risultati con la sola Wikipedia. Da verificare che ci sia l'italiano nella v3 |
| **Unicode CLDR** (emoji e parole chiave) — [LICENSE](https://github.com/unicode-org/cldr/blob/main/LICENSE) | nomi ed etichette delle emoji in it e en | **Unicode License v3** | sì, "compatible with all versions of the GNU GPL" (FSF) | **sì**, per la ricerca emoji |
| **Vosk** small-it-0.22, small-en-us-0.15 — [modelli](https://alphacephei.com/vosk/models) | riconoscimento vocale offline | **Apache 2.0** (colonna licenza; altri modelli Vosk sono AGPL o NC) | sì | **non ora**: solo se faremo la dettatura |
| **whisper.cpp** — [LICENSE](https://github.com/ggml-org/whisper.cpp/blob/master/LICENSE); **Whisper** (OpenAI) — [LICENSE](https://github.com/openai/whisper/blob/main/LICENSE) | riconoscimento vocale migliore, più pesante | **MIT** (codice). Licenza dei pesi del modello **non verificata** | codice sì | **non ora** |

### Come confezionare i dati senza problemi di licenza

- Il **codice** è GPLv3 (versione 3 esatta, non "o successive": è una condizione di CC per ricevere materiale CC BY-SA 4.0).
- I **dizionari generati** escono come file dati con licenza propria e attribuzioni (CC BY-SA 4.0 per quelli che derivano da Wikipedia), più gli script che li generano. La pagina di CC avverte che il passaggio BY-SA → GPLv3 è pensato per contenuti difficili da separare dal codice: tenere i dati come file distinti con la loro licenza evita la questione. Sul Play Store non cambia niente: GPL e CC BY-SA permettono la vendita e la distribuzione.
- Schermata "Licenze e fonti" nell'app con tutte le attribuzioni (obbligatoria per SCOWL, CLDR, Wikipedia, Tatoeba se non CC0, Google Ngram se usato).

## Fonti escluse

| Fonte | Licenza trovata | Perché no |
|---|---|---|
| **OpenSubtitles** e derivati (FrequencyWords di hermitdave, parte di **wordfreq**) | wordfreq: dati CC BY-SA 4.0, ma costruiti anche da sottotitoli OpenSubtitles/SUBTLEX, Twitter, Reddit con condizioni loro; FrequencyWords: "CC-by-sa-4.0 for content" ma generato da OpenSubtitles | i sottotitoli sono testi protetti, la catena di licenze non è pulita. wordfreq inoltre non è più aggiornato (dati fermi al 2021). Esclusi come deciso |
| **Liste AOSP LatinIME** (it/en_wordlist.combined.gz) — [NOTICE](https://android.googlesource.com/platform/packages/inputmethods/LatinIME/+/refs/heads/main/NOTICE) | codice Apache 2.0, ma i dizionari sono "© Lexiteria LLC. Used by permission" | permesso dato a Google, non a noi: nessuna licenza pubblica per i dati |
| **Dizionari HeliBoard** ([aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries)) | it/en "legacy" senza licenza (sono quelli AOSP); "experimental" dicono "source lists under CC BY 4.0" senza fonti chiare; emoji con parti AGPL-3.0 (Signal) | provenienza non tracciabile, e comunque vogliamo non dipendere da loro |
| **FUTO Keyboard** (codice e modelli) — [LICENSE](https://github.com/futo-org/android-keyboard/blob/master/LICENSE.md) | "FUTO Source First License 1.1": modifiche e distribuzione solo non commerciali | non è una licenza aperta, incompatibile con GPLv3 |
| **PAISÀ** (corpus italiano) — [descrizione](https://www.corpusitaliano.it/it/contents/description.html) | CC BY-NC-SA 3.0 | non commerciale |
| **UD Italian-ISDT** (treebank) | CC BY-NC-SA 3.0 | non commerciale (e non serve) |
| **UD English-EWT** | CC BY-SA 4.0 | utilizzabile, ma non serve |
| **Morph-it!** (morfologia italiana) — [pagina](https://docs.sslmit.unibo.it/doku.php?id=resources:morph-it) | doppia: CC BY-SA 2.0 e (testo confuso) GPL 2 o successive | sarebbe utile per lemmi e coniugazioni, ma la doppia licenza è ambigua. Se servirà, scrivere agli autori. Per ora il dizionario LibreOffice copre le forme flesse |

## Non verificate (pagina non leggibile)

- **Leipzig Corpora Collection**: la pagina dei download è dietro un controllo anti-robot. Va guardata a mano nel browser prima di prenderla in considerazione.
- **ItWaC** (WaCky): la pagina risponde con errore. Non usarla senza verifica.
- **"How We Swipe"** (dataset di gesti, Leiva e altri, 2021): licenza non trovata. Sarebbe utile solo per tarare lo swipe; possiamo farne a meno registrando i nostri gesti sul telefono di laboratorio.
- **Pesi dei modelli Whisper**: da verificare solo se si arriva alla dettatura.
