# Stato del lavoro e ripresa (17/12/2026, sera, versione 0.3)

Questo documento serve a riprendere il lavoro da una sessione nuova. Le decisioni sono in [idea.md](idea.md), le lingue passo per passo in [lingue.md](lingue.md), le fonti in [fonti.md](fonti.md).

Versione 0.3 (`versionCode` 3), su `main` e su GitHub; dizionari nella release `dict-2026-12-17`. Build e test passano. Non ancora caricata su Play.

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

## Correzione e velocità (19/12/2026)

L'utente trovava la correzione molto peggiore di Gboard e la tastiera "pesante". Cosa è cambiato e le misure: [architettura.md](architettura.md), sezione 8. In breve:
- si correggono anche le parole vere sbagliate, e la parola prima conta;
- le parole imparate non bloccano più la correzione delle parole del dizionario;
- la ricerca delle parole gira fuori dal thread dell'interfaccia.

Gestori di password (19/12/2026): le schede di 1Password nella striscia non comparivano mai, perché `method.xml` non dichiarava `supportsInlineSuggestions`; 1Password ripiegava sul suo menu sotto il campo, che non tutte le pagine mostrano. Ora sono dichiarate; la richiesta si fa anche prima che la tastiera sia disegnata, le schede si disegnano all'altezza chiesta (prima: crash della tastiera) e con la misura data dal gestore (prima: larghe 0). Provato su github.com/login in Brave.

Le modifiche sono provate sul telefono con la build debug. Prossimi passi: le parole precise che l'utente vede sbagliare; il caso "fai stadera", che resta com'è, perché "stadera" è una parola vera e "stasera" vince di poco.

Per avvicinarsi a Gboard (19/12/2026; per ora **solo italiano e inglese**: il metodo si porta alle altre lingue quando funziona):
- **Registro della scrittura** (solo build di prova, `ime/TypingLog.kt`): per ogni parola finita scrive in `files/typing-log.txt` le lettere, i tocchi, le due parole prima, la striscia, cosa è stato scritto; e le scelte dalla striscia, gli annullamenti, i tasti cancella. Mai nei campi dove la tastiera non impara; si cancella con "Dimentica ciò che hai imparato". L'utente lo usa qualche giorno sul suo telefono; poi `adb shell run-as app.alfaglyph.debug cat files/typing-log.txt > typing-log.txt` e `python3 tools/dict/typing-log.py typing-log.txt --show` (correzioni annullate, parole lasciate e poi corrette a mano). Il file resta sul Mac, fuori dal repository.
- **Contesto con ripiego**: quando la coppia di parole prima è nota, le parole che vengono solo dalla parola singola perdono 2 nat (`Scores.BACKOFF`). Parola prevista fra le tre: italiano 32,9% → 33,7%, inglese 33,2% → 34,5%; correzione uguale.
- **Kneser-Ney** (`build.py --kn D`): da sole le liste lisciate non migliorano (italiano 32,1%). Un modello completo sul Mac (lo stesso conteggio, ma tutte le coppie con almeno 20 terne) arriva al 36,0%, contro il 33,5% con la soglia di oggi (200): il guadagno viene dalle coppie rare. Tenerle porta il `.next` italiano da 13 a 35 MB (`--next-min-pair 20`): serve un formato più compatto (parole come numeri del dizionario invece che come testo) o il modello neurale.
- **Common Voice** (CC0): provato, per ora non serve (vedi fonti.md).
- **Modello neurale piccolo** (`tools/dict/neural.py`, `dict/LanguageModel.kt`): fatto per l'italiano, combinato con la tabella; parola prevista 33,7% → 36,9% e, ritarando la correzione per la rete, correzione giusta dopo lo spazio 91,7% → 92,8% (errori difficili 93,7%) (architettura.md §8). PyTorch è installato in `~/Projects/alfaglyph-data/venv`, solo sul Mac. Fatta anche per l'inglese (correzione 93,1% → 93,7%). Corretto anche il cambio di lingua con italiano e inglese attivi insieme (architettura.md §8). Da fare: più testo per addestrarla (oggi solo Tatoeba e Common Voice, 4,7 milioni di parole in italiano), pubblicare i file `.lm` nella release dei dizionari.

## Limiti noti

- Con T9, tastierino e gli altri composer non c'è correzione automatica: la striscia mostra solo completamenti o, con T9, le parole possibili.
- Nella striscia, "ciao" esce come "Ciao": nel dizionario italiano la forma con la maiuscola è più frequente.
- Il testo del campo di prova nelle impostazioni si perde quando la pagina viene ricreata (rotazione, cambio di tema). È un comportamento della pagina, non della tastiera.
- Nessuno che parli amarico, tibetano, mongolo o le lingue africane ha ancora controllato le tastiere.
