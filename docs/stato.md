# Stato del lavoro e ripresa (17/12/2026, sera)

Questo documento serve a riprendere il lavoro da una sessione nuova. Le decisioni sono in [idea.md](idea.md), le lingue passo per passo in [lingue.md](lingue.md), le fonti in [fonti.md](fonti.md).

Ultimo commit: `9dfeb71` su `main`, pubblicato su GitHub. Build e test passano.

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
- **Previsioni e correzione** solo per **italiano, inglese e spagnolo**: i loro dizionari sono nella release `dict-2026-12-16`, scaricata dalla build (`app/dictionaries.txt`).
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

Le parole si contano da Wikipedia sul Mac, in `~/Projects/alfaglyph-data/<lingua>` (fuori dal repository). I conteggi fatti prima del 17/12/2026 contenevano i nomi delle categorie di Wikipedia e vengono rifatti. Lo stato alle 17:15 del 17/12:

| Stato | Lingue |
|---|---|
| Nell'app | it en es |
| Contate di nuovo, dizionario da costruire | lv lt et sk gu or ne sw as pa mr kn bs ml bg bn hy el ro tr |
| In conteggio | he (dalle 13:59), nb (dalle 17:12) |
| In coda, prima serie | vi sr hu id cs ko fa sv ar nl uk pl pt ru de |
| In coda, seconda serie | fi hi ka te ta mk hr sl ms da fr es |

Le due serie girano in parallelo, lanciate dalla sessione del 17/12. Se si sono fermate (Mac spento, sessione chiusa), si riprendono con gli stessi comandi: `count-all.sh` salta le lingue già contate, cioè quelle con `info.txt` nella cartella. I log sono in `count-all.log` e `recount.log`.

```
D=~/Projects/alfaglyph-data
caffeinate -i tools/dict/count-all.sh $D he vi sr hu id cs ko fa sv ar nl uk pl pt ru de >> $D/count-all.log 2>&1
caffeinate -i tools/dict/count-all.sh $D nb fi hi ka te ta mk hr sl ms da fr es >> $D/recount.log 2>&1
```

Le lingue grandi sono lente: il turco ha richiesto 5 ore; tedesco, russo, portoghese e polacco ne richiederanno di più. In `~/Projects/alfaglyph-data/dict` ci sono dizionari costruiti dai vecchi conteggi: **non vanno pubblicati**, si ricostruiscono.

Per ogni lingua contata, i passi successivi:

1. Costruire il dizionario:
   ```
   python3 tools/dict/build.py --lang <l> --counts ~/Projects/alfaglyph-data/<l> --out app/src/main/assets/dict/<l>.dict
   ```
   Lo stesso comando scrive accanto anche il file `.next` delle parole successive; le opzioni sono in cima a `build.py`.
2. Guardare le parole più frequenti e quelle strane, poi misurarle con `tools/dict/evaluate.py`.
3. Pubblicare tutti i dizionari in una release nuova con `tools/dict/release.sh dict-AAAA-MM-GG`, che aggiorna `app/dictionaries.txt`. Va fatto solo su richiesta dell'utente, perché pubblica su GitHub.
4. Quando i dizionari sono nell'app, la lingua compare nell'elenco delle lingue: si mostrano solo quelle con un dizionario.

Già deciso, da fare: distribuire i dizionari come risorse per lingua su Play, e come pacchetti da importare dalle release di GitHub ([decisioni.md](decisioni.md)).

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

## Limiti noti

- Con T9, tastierino e gli altri composer non c'è correzione automatica: la striscia mostra solo completamenti o, con T9, le parole possibili.
- Nella striscia, "ciao" esce come "Ciao": nel dizionario italiano la forma con la maiuscola è più frequente.
- Il testo del campo di prova nelle impostazioni si perde quando la pagina viene ricreata (rotazione, cambio di tema). È un comportamento della pagina, non della tastiera.
- Nessuno che parli amarico, tibetano, mongolo o le lingue africane ha ancora controllato le tastiere.
