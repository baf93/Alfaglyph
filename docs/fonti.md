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
| **Mozilla Common Voice, frasi** — [repository](https://github.com/common-voice/common-voice), cartella `server/data/<lingua>` | frasi brevi scritte o raccolte dai volontari per essere lette ad alta voce, spesso colloquiali | **CC0** (README del repository, verificato il 19/12/2026; il codice è MPL 2.0, ma non lo usiamo). Esclusi i file `europarl-*` (Parlamento europeo, altre condizioni) e i `wiki.*` (già in Wikipedia) | sì, senza condizioni | **sì**: poche frasi (14 mila in italiano, 67 mila in inglese) ma di lingua parlata |
| **Google Books Ngram** (v3) — [pagina](https://storage.googleapis.com/books/ngrams/books/datasetsv3.html) | n-grammi già contati da milioni di libri | **CC BY 3.0** | CC BY 3.0 non è nella lista FSF (lo è la 4.0); basta attribuzione. Tenerlo come file dati separato | **forse**: ottimo per le coppie di parole, ma lingua dei libri e file enormi. Da decidere dopo aver visto i risultati con la sola Wikipedia. Da verificare che ci sia l'italiano nella v3 |
| **Unicode CLDR** (emoji e parole chiave) — [LICENSE](https://github.com/unicode-org/cldr/blob/main/LICENSE) | nomi e parole chiave delle emoji in tutte le lingue delle tastiere (55) | **Unicode License v3** | sì, "compatible with all versions of the GNU GPL" (FSF) | **sì**, per la ricerca emoji |
| **Vosk** small-it-0.22, small-en-us-0.15 — [modelli](https://alphacephei.com/vosk/models) | riconoscimento vocale offline | **Apache 2.0** (colonna licenza; altri modelli Vosk sono AGPL o NC) | sì | **non ora**: solo se faremo la dettatura |
| **whisper.cpp** — [LICENSE](https://github.com/ggml-org/whisper.cpp/blob/master/LICENSE); **Whisper** (OpenAI) — [LICENSE](https://github.com/openai/whisper/blob/main/LICENSE) | riconoscimento vocale migliore, più pesante | **MIT** (codice). Licenza dei pesi del modello **non verificata** | codice sì | **non ora** |

### Come confezionare i dati senza problemi di licenza

- Il **codice** è GPLv3 (versione 3 esatta, non "o successive": è una condizione di CC per ricevere materiale CC BY-SA 4.0).
- I **dizionari generati** escono come file dati con licenza propria e attribuzioni (CC BY-SA 4.0 per quelli che derivano da Wikipedia), più gli script che li generano. La pagina di CC avverte che il passaggio BY-SA → GPLv3 è pensato per contenuti difficili da separare dal codice: tenere i dati come file distinti con la loro licenza evita la questione. Sul Play Store non cambia niente: GPL e CC BY-SA permettono la vendita e la distribuzione.
- Schermata "Licenze e fonti" nell'app con tutte le attribuzioni (obbligatoria per SCOWL, CLDR, Wikipedia, Tatoeba se non CC0, Google Ngram se usato).

## Come le usiamo (16/12/2026)

- **Wikipedia letta al volo**: lo strumento `tools/dict/count-wikipedia.sh` legge il dump mentre arriva e conta parole e coppie di parole senza salvarlo (sul Mac restano solo i conteggi, qualche centinaio di MB, fuori dal repository). Italiano: tutto il dump (4,3 GB compressi). Inglese: i primi sei pezzi (circa 2,5 GB compressi su 26). Si rifà uguale per ogni lingua, quando serve.
- Dai conteggi `tools/dict/build.py` fa il dizionario dell'app (`app/dictionaries/<lingua>.dict`, poi risorsa della sua lingua): le parole più frequenti con la frequenza, sotto **CC BY-SA 4.0** come Wikipedia. Da aggiungere: schermata "Licenze e fonti" con l'attribuzione.
- **Tatoeba** (italiano e inglese scaricati il 16/12/2026, spagnolo anche, CC BY 2.0 FR, attribuzione nella schermata delle licenze): `tools/dict/count-tatoeba.py` conta parole, coppie e terne delle frasi per la lingua parlata, che Wikipedia non ha ("come stai"); `merge-counts.py` le somma ai conteggi di Wikipedia con un peso. Fuori dai conteggi le frasi con l'id che finisce per 0, che servono solo a misurare (`sentences.py`), e quelle con i personaggi fissi di Tatoeba (Tom, Mary...), che altrimenti diventerebbero fra le parole più comuni.
- Da fare: controllo delle parole con il dizionario LibreOffice (italiano) e SCOWL (inglese).

## Solo per i test

- **JUnit 4.13.2** (Eclipse Public License 1.0): serve solo a far girare i test sul computer (`testImplementation`) e non entra nell'APK. Non viene distribuito con l'app, quindi la licenza EPL non tocca la GPLv3 dell'app.

## Cinese e giapponese: licenze verificate, dati non ancora usati (17/12/2026)

Controllate sulle pagine delle fonti il 17/12/2026, prima di scrivere l'inserimento:

- **Unihan** (Unicode, https://www.unicode.org/license.txt, Unicode License V3): le letture pinyin di ogni carattere (`kMandarin`, `kHanyuPinyin`). Licenza permissiva: basta riportare l'avviso di copyright e non usare il nome Unicode per promuovere l'app. Compatibile con GPLv3.
- **CC-CEDICT** (https://www.mdbg.net/chinese/dictionary?page=cc-cedict, CC BY-SA 4.0): parole cinesi con pinyin, semplificato e tradizionale. CC BY-SA 4.0 è compatibile in un senso con GPLv3 (dichiarazione di Creative Commons dell'8/10/2015): i dati derivati vanno distribuiti con attribuzione; nel nostro APK GPLv3 va bene, il file di dati derivato resta anche CC BY-SA. Uso commerciale ammesso.
- **rime-essay** e **rime-luna-pinyin** (https://github.com/rime): file LICENSE con il testo LGPL-3.0, che si può portare sotto GPLv3; il file non nomina il titolare né `essay.txt`: prima di usarli va controllata l'intestazione dei file di dati. Per le frequenze delle parole cinesi possiamo anche contare noi su Wikipedia in cinese, come per le altre lingue.
- **Mozc, dizionario OSS** (https://github.com/google/mozc, `src/data/dictionary_oss/README.txt`): il vocabolario per kana → kanji, con i costi. Non è BSD come il codice: valgono le condizioni di IPAdic (avviso di copyright del NAIST da riportare) e di ICOT (la clausola "nessuna garanzia" sempre allegata), più il dizionario di Okinawa in pubblico dominio. Condizioni di solo avviso, compatibili con GPLv3; nessun limite all'uso commerciale.

Esito: il pinyin (Unihan + CC-CEDICT, frequenze contate da noi) e il giapponese (Mozc OSS) si possono fare rispettando le licenze; servono gli avvisi nella schermata "Licenze e fonti" e qui. Niente dati con licenze non verificate (SKK, librerie con dizionari senza intestazione).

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

## Emoji (16/12/2026)

- **Unicode `emoji-test.txt`** (versione 18.0), https://unicode.org/Public/emoji/latest/emoji-test.txt. Licenza: Unicode License v3 (https://www.unicode.org/license.txt), permissiva, compatibile con GPLv3 e con il Play Store; chiede di conservare l'avviso di copyright, che sta in testa a `app/src/main/assets/emoji/emoji.txt`. Usato da `tools/emoji/build.py` per l'elenco e i gruppi delle emoji; i disegni sono quelli del telefono, non ne distribuiamo.
- **Unicode CLDR, annotazioni delle emoji** (`cldr-annotations-full` e `cldr-annotations-derived-full` del repository [cldr-json](https://github.com/unicode-org/cldr-json)), scaricate il 17/12/2026. Licenza: Unicode License v3, come sopra; l'avviso sta in testa a ogni file. Usate da `tools/emoji/keywords.py`, che scrive `app/src/main/assets/emoji/keywords/<lingua>.txt` (nome e parole chiave di ogni emoji) per la ricerca delle emoji. Circa 9 MB di testo, circa 2,3 MB compressi nell'APK.
- **Spagnolo** (16/12/2026): conteggi di Wikipedia (coppie, senza terne) più Tatoeba con peso 20, come italiano e inglese. Sulle frasi di prova di Tatoeba: parola prevista prima di scriverla 24,3%, tocchi risparmiati 39,1%, parola giusta nella striscia con errori di battitura 93,1%.
- **Terne di Wikipedia** (16/12/2026): riconteggio di italiano e inglese con le terne (limiti 5 milioni di coppie e 4 milioni di terne, per stare negli 8 GB del Mac). Dizionari ricostruiti con Wikipedia + Tatoeba ×20: sulle frasi di prova di Tatoeba non migliorano (italiano: parola prevista 32,1% → 31,1%, scritte esattamente 85,8% → 85,5%; inglese uguale) e il file .next raddoppia (13 MB). Restano i dizionari di prima, con il contesto di due parole solo da Tatoeba.
- **Liste ortografiche Hunspell di LibreOffice** (16/12/2026, https://github.com/LibreOffice/dictionaries), usate solo sul Mac per filtrare i dizionari, non nell'APK. Italiano `it_IT` (LibreItalia, GNU GPL 3, dichiarata in README_it_IT.txt); inglese `en_US` (SCOWL di Kevin Atkinson: permesso di usare, copiare, modificare e distribuire, conservando l'avviso, README_en_US.txt; il livello 60 non contiene le parti UKACD); spagnolo `es_ES` (RLA-ES, triplice licenza a scelta GPLv3+/LGPLv3+/MPL 1.1+, LICENSE.md: scegliamo GPLv3). `tools/dict/spelling.py` le espande, `build.py --spell` toglie le forme minuscole fuori lista quando la stessa parola con altri accenti o apostrofi è in lista ed è almeno il doppio più frequente ("perchè", "qual'è", "gia"), e moltiplica per 0,25 il conteggio delle altre parole minuscole fuori lista. Parole scritte esattamente sulle frasi di prova: italiano 85,8% → 86,5%, inglese 86,9% → 87,0%, spagnolo 83,5% → 83,7%; il resto uguale. Coppie e terne restano quelle di prima (terne solo da Tatoeba).
- **Common Voice, frasi** (19/12/2026): scaricate le frasi italiane e inglesi (non `wiki.*`, non `europarl-*`) in `~/Projects/alfaglyph-data/commonvoice`, contate con `count-tatoeba.py --plain --held-out` (tolte le frasi uguali a quelle di prova di Tatoeba) e sommate ai conteggi con peso 20. Sulle frasi di prova la parola prevista peggiora un po' (italiano 33,7% → 32,4%, inglese 34,5% → 34,3%), la correzione resta uguale: **non usate** per ora. Sono poche; forse servono con un peso più basso, o come testo per addestrare il modello neurale.
- **xkeyboard-config** (16/12/2026, https://gitlab.freedesktop.org/xkeyboard-config/xkeyboard-config, licenza MIT): da qui le disposizioni lao, khmer (NiDA) e birmana (Myanmar Unicode), convertite con `tools/layouts/xkb.py`; il 17/12/2026 anche urdu (`symbols/pk`, variante `urd-phonetic`) e singalese (`symbols/lk`, variante `sin_phonetic`). Ancora il 17/12/2026: tibetano/dzongkha (`symbols/bt`, la tastiera standard del Bhutan, convertita con `xkb.py`) e mongolo (`symbols/mn`, trascritto a mano); amarico, yoruba e hausa scritti a mano (yoruba e hausa con le lettere al posto di q x v come le varianti di `symbols/ng`). Mongolo tradizionale (`symbols/cn`, variante `mon_trad`, dallo standard cinese GB/T 28038-2011), trascritto a mano; igbo scritto a mano. Il Tamil99 segue lo standard del Tamil Nadu (disposizione dei tasti e regole di composizione), scritto a mano. Le altre disposizioni seguono le tastiere nazionali, senza dati copiati.
