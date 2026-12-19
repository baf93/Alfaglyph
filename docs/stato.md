# Stato del lavoro e ripresa (19/12/2026, pomeriggio, versione 0.3)

Questo documento serve a riprendere il lavoro da una sessione nuova. Le decisioni sono in [idea.md](idea.md), le lingue passo per passo in [lingue.md](lingue.md), le fonti in [fonti.md](fonti.md).

Versione 0.3 (`versionCode` 3), su `main` e su GitHub; dizionari nella release `dict-2026-12-17`. Build e test passano. Non ancora caricata su Play.

**Dove siamo (19/12/2026).** Il lavoro in corso è la **correzione automatica**, che l'utente mette prima di tutto: più della previsione della parola dopo. Si lavora solo su italiano e inglese; il metodo andrà alle altre lingue quando funziona. Ultimo commit `42ef460`, tutto su GitHub. Sul telefono dell'utente c'è la build debug di quel commit, con le due reti neurali e il registro della scrittura acceso: l'utente la usa qualche giorno, poi si analizza il registro (sezione "Correzione: ripresa" sotto).

## Cosa c'è

- **Tastiere** per quasi tutte le scritture (circa 60 file in `app/src/main/assets/layouts`):
  - latine, con le varianti nazionali, yoruba, hausa e igbo;
  - cirillico, compreso il mongolo; greco, armeno, georgiano;
  - arabo, persiano, urdu, ebraico;
  - scritture indiane (InScript, Tamil99, singalese);
  - thai, lao, khmer, birmano;
  - coreano e vietnamita, compreso Telex;
  - amarico, tibetano/dzongkha, mongolo tradizionale;
  - griglia 3×3, tastierino a pressioni ripetute e T9.
- **Previsioni e correzione** per 26 lingue: italiano, inglese, spagnolo e le 23 della tabella sotto. I dizionari sono allegati di una release di GitHub, scaricati dalla build (`app/dictionaries.txt`).
- **Funzioni:**
  - correzione automatica;
  - scrittura a gesti;
  - apprendimento locale;
  - emoji con ricerca;
  - appunti;
  - correttore ortografico di sistema;
  - tastiera a una mano, divisa e flottante;
  - temi da file;
  - backup;
  - impostazioni tradotte in 6 lingue.

## In corso: i dizionari delle altre lingue

Le parole si contano da Wikipedia sul Mac, in `~/Projects/alfaglyph-data/<lingua>` (fuori dal repository). I conteggi fatti prima del 17/12/2026 contenevano i nomi delle categorie di Wikipedia e vengono rifatti.

| Stato (17/12/2026, sera) | Lingue |
|---|---|
| Nella versione 0.3 e nella release `dict-2026-12-17` | it en es, lv lt et sk gu or ne sw as pa mr kn bs ml bg bn hy el ro tr nb he vi |
| Da contare | sr hu id cs ko fa sv ar nl uk pl pt ru de fi hi ka te ta mk hr sl ms da fr es |

I conteggi sono fermi per scelta dell'utente. Si riprendono con una serie sola; `count-all.sh` salta le lingue già contate, cioè quelle con `info.txt` nella cartella.

```
D=~/Projects/alfaglyph-data
caffeinate -i tools/dict/count-all.sh $D sr hu id cs ko fa sv ar nl uk pl pt ru de fi hi ka te ta mk hr sl ms da fr es >> $D/count-all.log 2>&1
```

Dal 17/12 sera `count.py` legge il testo solo quando i processi che contano sono pronti: prima teneva in memoria tutto il testo in attesa (35 GB per l'ebraico, con il Mac in swap). L'ebraico ora richiede 18 minuti, mentre il turco aveva richiesto 5 ore. Meglio una serie alla volta, non due in parallelo. In `~/Projects/alfaglyph-data/dict` ci sono dizionari costruiti dai vecchi conteggi: **non vanno pubblicati**, si ricostruiscono. I dizionari nuovi del 17/12 sono anche in `~/Projects/alfaglyph-data/dict-2026-12-17`.

Per ogni lingua contata, i passi successivi:

1. Costruire il dizionario:
   ```
   python3 tools/dict/build.py --lang <l> --counts ~/Projects/alfaglyph-data/<l> --out app/dictionaries/<l>.dict
   ```
   Lo stesso comando scrive accanto anche il file `.next` delle parole successive; le opzioni sono in cima a `build.py`. Italiano, inglese e spagnolo hanno una ricetta diversa: conteggi mescolati con Tatoeba e lista ortografica, `--counts ~/Projects/alfaglyph-data/<l>-mix20 --spell ~/Projects/alfaglyph-data/spell/<it_IT|en_US|es_ES>.dic`; il loro `.next` attuale viene da opzioni non registrate e si tiene com'è.
2. Guardare le parole più frequenti e quelle strane, poi misurarle con `tools/dict/evaluate.py` e `tools/dict/sentences.py`.
3. `tools/dict/release.sh dict-AAAA-MM-GG --list-only` riscrive `app/dictionaries.txt` senza pubblicare (per costruire l'app in locale); senza `--list-only` crea anche la release su GitHub. Pubblicare solo su richiesta dell'utente.
4. La lingua compare da sola nell'elenco delle lingue: si mostrano quelle con un dizionario.

Come arrivano i dizionari agli utenti (fatto il 17/12/2026, dettagli in [architettura.md](architettura.md)):
- **Play:** ogni dizionario è una risorsa della sua lingua, quindi Play installa solo quelli delle lingue del telefono; l'inglese sta nella parte base. Da verificare con il primo test chiuso.
- **F-Droid e lingue che non sono fra quelle del telefono:** si scaricano i file `.dict` e `.next` dalle release di GitHub con il browser e si importano in Lingue → Importa un dizionario. L'app resta senza permessi di rete.

## Prossimi passi, in ordine

0. **Prima di tutto la correzione** (sezione "Correzione: ripresa" sotto). Gli altri punti aspettano.
1. **Cinese in pinyin.** Le licenze sono verificate ([fonti.md](fonti.md), sezione cinese e giapponese):
   - letture dei caratteri da Unihan;
   - parole da CC-CEDICT;
   - frequenze contate da noi su Wikipedia in cinese, che richiede di dividere il testo in parole.

   L'utente deve dare il via. Idea di lavoro:
   - un composer che tiene le lettere latine come testo in composizione;
   - nella striscia i caratteri e le parole che corrispondono, cercati in un dizionario pinyin → parole costruito sul Mac;
   - il tocco su un suggerimento scrive i caratteri.
2. **Giapponese** (romaji o kana → kanji), con il dizionario OSS di Mozc: le sue condizioni chiedono solo di riportare gli avvisi di IPAdic e ICOT.
3. **Thai, lao, khmer, birmano:** per contare le parole serve il segmentatore ICU4J sul Mac. L'utente non ha ancora dato il permesso.
4. **Dizionari per le scritture nuove:** amarico, tibetano, mongolo, yoruba, hausa e igbo hanno le tastiere ma nessun dizionario. Wikipedia c'è per quasi tutte; per il mongolo tradizionale no.
5. **Prove a mano mai fatte:** TalkBack, tablet, schermo diviso, un pieghevole vero.
6. **Rilascio su Play:**
   - test chiuso (12 tester per 14 giorni);
   - scheda dello Store aggiornata;
   - F-Droid dopo Play.

## Correzione: ripresa (19/12/2026)

L'utente trovava la correzione "quasi inusabile" rispetto a Gboard e la tastiera "pesante"; con italiano e inglese attivi, mentre scrive in italiano a volte gli correggeva le parole in inglese. Tutto è descritto con le misure in [architettura.md](architettura.md), sezione 8. Fatto:
- **correzione:** si correggono anche le parole vere sbagliate, e le parole prima contano; le parole imparate non bloccano più la correzione delle parole del dizionario; un solo annullamento non rifiuta più per sempre una correzione;
- **velocità:** la ricerca delle parole e la rete girano fuori dal thread dell'interfaccia (lavoro per tasto 19 → 4 ms in mediana);
- **modello neurale della parola dopo** (`tools/dict/neural.py`, `dict/LanguageModel.kt`): rete LSTM nostra, circa 4,8 MB per lingua, conti fatti a mano nell'app, combinata con la tabella `.next`; con la rete la correzione si fida di più delle parole prima;
- **due lingue insieme:** la frase prima conta per indovinare la lingua, e la parola com'è scritta paga la penalità della sua lingua ("son", "cos" in una frase italiana);
- **contesto con ripiego** dalla coppia di parole alla parola sola (`Scores.BACKOFF`); `build.py --kn` e `--next-min-pair` per provare Kneser-Ney e le coppie rare;
- **gestori di password:** le schede di 1Password compaiono nella striscia (`supportsInlineSuggestions`);
- **registro della scrittura**, solo nelle build di prova (`ime/TypingLog.kt`).

Misure di oggi sulle frasi di prova di Tatoeba, con italiano e inglese attivi insieme, correzione giusta dopo lo spazio:

| | Inizio giornata | Ora |
|---|---|---|
| Frasi italiane | 90,8% | 92,8% |
| Frasi italiane, parole con un errore di battitura | 57,6% | 66,7% |
| Frasi inglesi (con l'italiano primo) | 92,2% | 93,7% |

**Come riprendere.**
- **Registro:** `adb shell run-as app.alfaglyph.debug cat files/typing-log.txt > ~/Projects/alfaglyph-data/logs/typing-log-<data>.txt`, poi `python3 tools/dict/typing-log.py <file> --show`. Elenca le correzioni annullate, quelle sostituite con un'altra, le parole lasciate e poi cancellate a mano. Il registro contiene quello che l'utente scrive: resta sul Mac, mai nel repository né in messaggi o servizi esterni. Il primo, del 19/12 (67 parole, build vecchia), è già in `~/Projects/alfaglyph-data/logs/`.
- **Simulazione** (lo specchio dell'app): `tools/dict/sentences.py`, con `--also en` per la seconda lingua attiva, `--lm app/dictionaries/it.lm` per la rete (serve PyTorch: `~/Projects/alfaglyph-data/venv/bin/python`), `--hard` per errori più difficili, `--show` per gli esempi sbagliati. Ogni cambio alla correzione va misurato così, in italiano e in inglese, guardando per prime "right after space" e le parole giuste rovinate ("0 slips").
- **Rete:** `neural.py train --lang it --out <file.pt>` (circa 40 minuti in italiano, un'ora e mezza in inglese su un M1 con 8 GB), `export`, `measure`. I file `.lm` sono in `app/dictionaries/` solo in locale.

**Prossimi passi, in ordine.**
1. **Leggere il registro** dopo qualche giorno d'uso e correggere i casi veri. Si guarda per primo quali correzioni l'utente annulla e quali parole lascia sbagliate.
2. **Parole attaccate** ("passoin" → "passo in", visto nel primo registro): la correzione non sa ancora dividere una parola in due.
3. **Pubblicare i file `.lm`** nella release dei dizionari (`tools/dict/release.sh`, `app/dictionaries.txt`): finché non ci sono, chi compila da GitHub non ha le reti.
4. **Più testo per la rete:** oggi impara solo da Tatoeba e Common Voice (4,7 milioni di parole in italiano); la tabella `.next` conta anche Wikipedia. Una parte di Wikipedia letta al volo potrebbe aiutare. Va misurato sulla correzione, non solo sulla previsione.
5. **Confronto con Gboard** sulle stesse frasi, sul telefono di prova: l'utente lo ha rimandato.
6. Il caso "fai stadera" resta com'è: "stadera" è una parola vera e "stasera" vince di poco.

## Limiti noti

- Con T9, tastierino e gli altri composer non c'è correzione automatica: la striscia mostra solo completamenti o, con T9, le parole possibili.
- Nella striscia, "ciao" esce come "Ciao": nel dizionario italiano la forma con la maiuscola è più frequente.
- Il testo del campo di prova nelle impostazioni si perde quando la pagina viene ricreata (rotazione, cambio di tema). È un comportamento della pagina, non della tastiera.
- Nessuno che parli amarico, tibetano, mongolo o le lingue africane ha ancora controllato le tastiere.
