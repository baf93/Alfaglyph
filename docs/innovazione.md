# Funzioni nuove e metodi di inserimento alternativi (per dopo)

Ricerca del 15/12/2026. Prima si fa la tastiera classica; questo documento serve a non chiuderci porte nell'architettura e a scegliere le priorità dopo. I riferimenti a prodotti e articoli vengono dalla conoscenza della letteratura e del mercato, **non riverificati uno per uno oggi**: prima di investire su una di queste strade si rifà una ricerca mirata.

Legenda: **R** = realistica per noi, **M** = realistica ma impegnativa, **S** = speculativa.

## Cosa esiste già e com'è andata

### Metodi di inserimento

| Idea | Esempi | Com'è andata |
|---|---|---|
| **Scrittura a gesti** | ShapeWriter/SHARK2 (IBM, Zhai e Kristensson, 2003-04), Swype, poi Gboard, SwiftKey | **ha vinto**: è l'unica vera alternativa al tocco entrata nell'uso di massa. Per questo è già nella tastiera classica |
| **Disposizioni ottimizzate** | ATOMIK, KALQ (tastiera divisa per tablet, 2013), varie "Dvorak per pollici" | **fallite nell'adozione**: più veloci sulla carta, ma il costo di imparare una nuova disposizione scoraggia quasi tutti |
| **Tasti grandi con gesti brevi** | MessagEase, Thumb-Key (aperta) | nicchia affezionata, ottime a una mano e per tasti grandi; curva di apprendimento ripida |
| **Una riga compressa / 8 direzioni** | Minuum, 8pen | **abbandonate** |
| **Digitazione "alla cieca" con correzione forte** | Fleksy | tecnicamente valida, commercialmente diventata un SDK |
| **Tasti esagonali** | Typewise | esiste, nicchia |
| **Inserimento a flusso continuo** | Dasher (Ward e MacKay) | geniale per l'accessibilità, lento per chi usa bene le dita |
| **Decodifica di frase intera** | VelociTap (Vertanen e altri, 2015): si batte tutta la frase in modo impreciso, la si decodifica alla fine | nei test molto veloce; **mai arrivata davvero nei prodotti** |
| **Voce** | dettatura Google, Whisper in locale (anche nella tastiera FUTO) | per molti oggi è il metodo più veloce per testi lunghi; il locale è diventato fattibile |

### Intelligenza nelle tastiere commerciali

- **Gboard**: decodificatore a trasduttori a stati finiti (articolo Google 2017), apprendimento federato (i modelli imparano sui telefoni e mandano aggiornamenti aggregati), correzione di frase con modelli neurali sul dispositivo nei Pixel recenti.
- **iOS** (dal 2023): autocorrezione con un piccolo modello transformer sul dispositivo e previsione in linea della fine della frase.
- **SwiftKey**: previsioni neurali, ora legate ai servizi Microsoft.
- **Aperte** (HeliBoard e simili, FUTO): basate sul motore AOSP del 2014 circa; FUTO aggiunge un piccolo modello di lingua neurale e la voce, ma con licenza non aperta.

**Lezione**: ciò che ha funzionato sono miglioramenti **invisibili** della tastiera QWERTY (correzione migliore, previsioni, gesti, voce), non nuovi metodi da imparare. Le idee radicali vanno offerte come **opzione accanto**, mai come sostituto.

## Cosa potremmo fare noi

### Pensate per l'italiano e per le due lingue (il nostro vero vantaggio)

1. **Accenti e omografi dal contesto** — R. Scegliere da soli "e"/"è", "si"/"sì", "da"/"dà", "la"/"là", "ne"/"né", "perche"/"perché", "po"/"po'", "pò"→"po'" usando le coppie di parole. Nessuna tastiera lo fa bene, ed è uno dei fastidi più frequenti in italiano.
2. **Apostrofi ed elisioni** — R. "lamico" → "l'amico", "un altra" → "un'altra", "qual'è" → "qual è" (se l'utente lo vuole).
3. **Due lingue senza interruttore** — R/M. Già nella classica (punto 6 dell'architettura); qui l'idea in più è ricordare la lingua **per app e per conversazione** (non per contatto: non leggiamo chi è il destinatario).
4. **Coniugazione e accordo** — M. Suggerire "sono andata" se l'utente scrive di solito al femminile; accordare aggettivi al nome precedente. Richiede morfologia (vedi Morph-it! in [fonti.md](fonti.md)).

### Correzione trasparente e controllabile

5. **"Perché hai corretto?"** — R. Pressione lunga sulla parola corretta: mostra l'originale, le alternative, e "non correggere più questa".
6. **Annullamento a un tocco e memoria dei rifiuti** — R (già nella classica, va fatto benissimo).
7. **Correzione della frase a posteriori** — M. Dopo il punto, sottolineatura discreta delle parole sospette alla luce di tutta la frase (stile VelociTap, ma senza cambiare il modo di scrivere).

### Gesti di servizio sulla tastiera QWERTY

8. **Cursore trascinando sulla barra spaziatrice, cancellazione di parole trascinando dal tasto cancella, selezione** — R, cose già note ma spesso fatte male.
9. **Swipe sui simboli**: dal tasto "?123" trascinare sul simbolo e rilasciare, senza cambiare pagina — R.
10. **Gesti di frase**: scorrere verso l'alto su un suggerimento per inserire la frase che continua — M.

### Velocità oltre il tocco

11. **Previsione di più parole** (completamento in linea come iOS e Gmail) — M con n-grammi per frasi fatte e firme; S con un modello neurale piccolo addestrato da noi su dati aperti (lavoro grosso: dati, addestramento, dimensione, velocità).
12. **Scorciatoie personali / espansione di testo** ("indir" → indirizzo completo) — R.
13. **Dettatura locale** — M. Vosk (Apache 2.0) o whisper.cpp (MIT, pesi da verificare). Modelli da 40-150 MB: download facoltativo non possibile senza internet, quindi o APK grande, o pacchetto separato installabile, o file importato dall'utente. Da decidere.
14. **Modalità a una mano con tasti grandi tipo MessagEase** come layout alternativo — R/M: con la nostra struttura dei layout è "solo" un altro layout più i gesti brevi.
15. **Decodifica di frase intera** (scrivi tutto impreciso, correggi alla fine) — S: affascinante, rischiosa nell'uso reale.

### Privacy come funzione visibile

16. **Pagina "cosa so di te"**: parole imparate, statistiche, pulsante cancella, scadenza automatica dei dati — R. Nessuna tastiera lo mostra in modo chiaro.
17. **Modalità ospite / riservata a tempo**: per qualche minuto non impara niente, anche se l'app non lo chiede — R.
18. **Esportazione cifrata** dei dati appresi per passare a un nuovo telefono senza cloud — R/M.

### Speculative

19. **Modello del tocco adattivo in tempo reale** che ridimensiona invisibilmente i tasti in base alla lettera probabile successiva (già noto in letteratura, Gunawardana e altri 2010; Apple lo fa) — M più che S: è un'estensione naturale del nostro modello del tocco.
20. **Rilevare la postura** (due pollici, una mano, telefono appoggiato) e adattare il modello del tocco — S.
21. **Piccolo modello neurale tutto nostro** al posto degli n-grammi — S per ora: solo se le misure mostrano che gli n-grammi sono il limite.

## Cosa terremmo d'occhio già nell'architettura

- Decodificatore unico per tocco, gesti e (domani) altri metodi: consente 9, 14, 15.
- Modello di lingua dietro un'interfaccia: consente 11 e 21 senza riscrivere il resto.
- Formato dei layout dichiarativo: consente 14 e altre disposizioni.
- Apprendimento con dati ispezionabili: consente 5, 16, 17, 18.
