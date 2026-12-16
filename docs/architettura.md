# Architettura della tastiera classica

Proposta del 15/12/2026, **da approvare**. Scritta pensando a italiano e inglese; dal 15/12 la tastiera deve coprire tutte le lingue: i cambiamenti e il nuovo ordine (prima la tastiera base multilingue) sono in [lingue.md](lingue.md). Kotlin, nessuna dipendenza AndroidX né librerie esterne nell'app. Gli strumenti per costruire i dizionari stanno in un modulo separato che gira sul Mac e non finisce nell'APK.

## Il quadro d'insieme

```
 tocchi / gesti ──▶ [Modello del tocco] ──▶ [Decodificatore] ◀── [Dizionario (trie)]
                                              │      ▲
                                              │      └── [Modello di lingua it+en] ◀── [Apprendimento locale]
                                              ▼
                                     candidati con punteggio
                                              │
                              [Politica di correzione] ──▶ barra dei suggerimenti
                                              │
                                              ▼
                                   [Servizio IME] ──▶ campo di testo dell'app
```

Un'idea guida: **tocchi e swipe passano dallo stesso decodificatore**. Cambia solo il modo di misurare "quanto questi punti assomigliano a questa parola"; dizionario, modello di lingua, apprendimento e barra dei suggerimenti sono gli stessi. Così ogni miglioria al modello di lingua migliora entrambi.

Moduli proposti (pacchetti Kotlin, non moduli Gradle separati, tranne lo strumento):

| Modulo | Dove gira |
|---|---|
| `ime` — servizio, stato del campo, invio del testo | app |
| `layout` + `vista` — disposizioni dei tasti, disegno, tocchi | app |
| `decodifica` — modello del tocco, swipe, ricerca dei candidati | app, **Kotlin puro** (provabile sul Mac) |
| `lingua` — dizionario, n-grammi, mescolanza it/en | app, **Kotlin puro** |
| `apprendimento` — parole e abitudini dell'utente | app |
| `strumenti` — costruzione dei dizionari, valutazione | Mac (modulo JVM) |

Tenere decodifica e lingua in Kotlin puro (senza API Android) permette di **misurare la qualità sul Mac** con migliaia di frasi simulate, senza telefono. È il modo per migliorare le previsioni con i numeri e non a sensazione.

## 1. Servizio IME

**Cosa serve.** Una sottoclasse di `InputMethodService`, la dichiarazione nel manifest con il permesso `BIND_INPUT_METHOD`, una schermata di attivazione e impostazioni. Gestione di `EditorInfo` (tipo di campo: testo, email, URL, numero, password; azione del tasto invio), della parola in composizione (`setComposingText` / `commitText`), del cursore (`onUpdateSelection`), del testo prima del cursore (`getTextBeforeCursor`) per il contesto.

**Difficile.** Le app si comportano male in modi diversi: campi che non rispondono a `getTextBeforeCursor`, WebView, terminali, campi che cancellano il testo in composizione. Il cursore spostato dall'utente a metà parola. L'avvio prima dello sblocco (Direct Boot): lì si può leggere solo la memoria "protetta dal dispositivo", quindi niente dati dell'utente fino al primo sblocco.

**Privacy, qui.** Nessun permesso di rete nel manifest (verificabile da chiunque). Niente apprendimento se il tipo di campo è password (tutte le varianti: testo, web, visibile, numerica) o se l'app chiede `IME_FLAG_NO_PERSONALIZED_LEARNING`. In quei campi niente suggerimenti dalla memoria personale e niente appunti. `allowBackup=false` per i dati appresi (esportazione solo manuale, decisa dall'utente).

## 2. Layout e vista

**Cosa serve.** QWERTY italiano/inglese (stessa disposizione: non serve cambiare tastiera fra le due lingue), con accenti sulla pressione lunga e, opzionale, riga dei numeri. Simboli, numeri, emoji. Una sola `View` disegnata a mano su Canvas (più veloce e controllabile di una vista per tasto). Anteprima del tasto, vibrazione leggera, tasto cancella che accelera, spostamento del cursore trascinando sulla barra spaziatrice.

**Difficile.** Le misure: altezza regolabile, telefoni con bordi curvi e barra di navigazione a gesti (inset), modalità a una mano, orizzontale. L'accessibilità con TalkBack (va prevista da subito nella struttura, anche se completata dopo). Il formato dei layout: proposta un file di testo semplice nostro, così aggiungere una lingua o una disposizione non tocca il codice.

## 3. Correzione in base al punto toccato (modello del tocco)

**Cosa serve.** Non si decide "hai premuto la O": si tiene la posizione esatta del tocco. Per ogni tasto, una distribuzione (gaussiana 2D) di dove la gente lo tocca davvero. La probabilità di una parola, dati i tocchi, è il prodotto delle probabilità di ogni tocco per la lettera corrispondente. Più i casi classici: lettera mancante, lettera in più, due lettere scambiate, accento mancante ("perche" → "perché"), apostrofo ("lamico" → "l'amico").

**Difficile.** Tarare le gaussiane (centro spostato verso il pollice, dimensioni diverse ai bordi). Poi personalizzarle: dopo qualche giorno la tastiera impara dove *tu* tocchi ogni tasto (solo dalle parole confermate). È uno dei vantaggi più grandi e meno visibili.

## 4. Dizionari con frequenze, italiano e inglese insieme

**Cosa serve.** Un **trie** compatto (albero dei prefissi) in un file binario nostro, letto direttamente dalla memoria (memory-mapped), con per ogni parola: frequenza quantizzata (un byte), lingua (it, en, entrambe), forma con maiuscole e accenti. Lo costruisce lo strumento sul Mac partendo dalle fonti in [fonti.md](fonti.md): parole valide dai dizionari ortografici, frequenze contate su Wikipedia.

Dimensioni orientative: 150-250 mila forme per l'italiano (con le flessioni), 100-150 mila per l'inglese; qualche MB in tutto.

**Difficile.** L'italiano ha molte forme flesse e i clitici ("dimmelo", "andarsene"): espandere le regole Hunspell genera milioni di forme, quasi tutte mai usate. Si tengono solo quelle viste nei testi più quelle frequenti generate. Le parole straniere comuni nell'italiano ("weekend", "email"). I nomi propri e le maiuscole. La parte da tarare è la **mescolanza** delle due lingue: vedi il punto 6.

## 5. Previsione della parola successiva

**Cosa serve.** Un modello a n-grammi (coppie e terne di parole) con "backoff" (se la terna non c'è si usa la coppia, poi la singola parola), costruito dallo strumento, sfoltito e quantizzato. Serve due volte: per proporre la prossima parola prima di scrivere, e per scegliere fra candidati mentre scrivi ("ho fatto" e non "o fatto", "è andato" e non "e andato").

**Difficile.** La dimensione: le terne sono tantissime. Si tengono le più utili (sfoltimento per entropia o per frequenza minima), obiettivo 10-30 MB totali. La lingua di Wikipedia è diversa da quella dei messaggi: l'apprendimento locale compensa col tempo. Più avanti si può valutare un piccolo modello neurale (vedi [innovazione.md](innovazione.md)), ma il n-gramma ben fatto è la base giusta: veloce, piccolo, spiegabile.

## 6. Due lingue insieme

**Cosa serve.** Un unico dizionario con l'etichetta di lingua e due modelli di lingua. Mentre scrivi, la tastiera stima **in che lingua stai scrivendo adesso** (dalle ultime parole, dall'app e dal campo, da cosa hai scritto lì in passato) e pesa i candidati di conseguenza. Una parola inglese in mezzo a una frase italiana ("ho fatto il meeting") deve funzionare; la correzione automatica deve invece essere prudente quando la lingua è incerta.

**Difficile.** È il punto in cui le tastiere attuali sbagliano di più (correzioni verso la lingua sbagliata). Le parole che esistono in entrambe le lingue con significati diversi ("come", "a", "data", "font", "camera"). Va misurato con frasi miste.

## 7. Apprendimento locale

**Cosa serve.** Un piccolo archivio nell'area privata dell'app (file nostro, non serve SQLite) con: parole nuove dell'utente, conteggi personali di parole e coppie, correzioni rifiutate ("non correggere più X in Y"), modello del tocco personale. Decadimento nel tempo (le abitudini vecchie pesano meno). Una pagina nelle impostazioni per **vedere e cancellare** cosa ha imparato.

**Quando imparare una parola nuova.** Non alla prima: dopo che l'utente l'ha scritta e confermata (non cancellata) un paio di volte, o subito se la sceglie dalla barra. Mai dai campi esclusi (punto 1). Mai il testo incollato.

**Difficile.** Non imparare errori di battitura (per questo la conferma ripetuta). Non diventare lenti con un archivio che cresce: limite di dimensione e potatura.

## 8. Quando correggere da sola

**Cosa serve.** Una regola chiara, che si possa spiegare all'utente. Proposta:

- si corregge solo **alla fine della parola** (spazio o punteggiatura), mai a metà;
- solo se il miglior candidato è **molto più probabile** di quello che hai scritto letteralmente (soglia sul rapporto dei punteggi, tarata sul Mac);
- **mai** se quello che hai scritto è una parola valida e plausibile nel contesto, se è nelle tue parole, se il campo è URL, email, codice o password, se la lingua è incerta;
- **annullamento immediato**: un tocco su cancella subito dopo la correzione rimette la parola originale, e la seconda volta che succede la tastiera impara a non farlo più;
- tre livelli nelle impostazioni: spenta, prudente (predefinito), decisa.

**Difficile.** La taratura. Si misura sul Mac: percentuale di errori corretti contro percentuale di parole giuste rovinate. Una correzione sbagliata costa molto più di un errore non corretto.

## 9. Swipe (scrittura a gesti)

**Cosa serve.** Lo stesso schema descritto in letteratura (SHARK2, Kristensson e Zhai, 2004; usato in sostanza da tutte le tastiere a gesti): il gesto viene campionato in N punti; per ogni parola candidata si costruisce il gesto "ideale" che passa per i centri dei tasti; si confrontano forma e posizione; si combinano col modello di lingua. Per non confrontare con 300 mila parole: si filtra per primo e ultimo tasto e per le lettere attraversate, usando il trie.

**Difficile.** Lettere doppie ("caffè", "letto"), parole brevi, gesti veloci con angoli tagliati, disambiguazione fra parole con percorso quasi uguale ("sono"/"suono", "fatto"/"fato", "per"/"pero"/"però"). La velocità: il risultato deve arrivare in meno di 50 ms dal sollevamento del dito. Dati per tarare: invece di dataset dalla licenza incerta, registriamo i nostri gesti sul telefono di laboratorio con uno strumento di raccolta locale.

## Adattarsi a ogni schermo

Le dimensioni dei tasti si calcolano in **millimetri reali** (dalla densità dello schermo), non in pixel: un tasto deve essere comodo per il pollice sia su un telefono da 6" sia su un tablet da 12". Da qui:

- **Telefono verticale**: tastiera a tutta larghezza, altezza regolabile (una percentuale dello schermo con minimo e massimo in mm).
- **Telefono orizzontale**: altezza ridotta, tasti più larghi che alti; opzione tastiera divisa.
- **Tablet e pieghevoli aperti**: tastiera **divisa** in due metà per i pollici o **flottante** (piccola e spostabile), scelta automatica in base alla larghezza in mm, modificabile.
- **Pieghevoli**: passaggio aperto/chiuso senza ricominciare (lo stato della parola in corso resta), cerniera evitata con le API di sistema per le finestre (disponibili nel framework senza AndroidX).
- **Modalità a una mano**: tastiera stretta spostata a destra o a sinistra.
- **Bordi**: barra di navigazione a gesti, bordi curvi, fori della fotocamera (inset di sistema).
- **Finestre divise e multi-finestra**: la tastiera segue la larghezza reale della finestra.

Il layout (file di disposizione) dice solo *quali* tasti e in che proporzione; è la vista che li dispone in base allo schermo. Così ogni lingua funziona da sola su ogni schermo.

## Temi, feedback e velocità

**Velocità.** Obiettivi misurabili, controllati sul telefono di laboratorio: tasto disegnato come premuto entro un fotogramma dal tocco (16 ms a 60 Hz, meno sugli schermi a 120 Hz); tastiera visibile in meno di 100 ms all'apertura; suggerimenti aggiornati entro 20-30 ms; risultato dello swipe entro 50 ms dal sollevamento. Come: una sola vista disegnata a mano, niente allocazioni durante il disegno, calcoli di previsione su un thread separato che non blocca mai il disegno, dizionari letti con memory-map (nessun caricamento lungo).

**Feedback.** Vibrazione con gli effetti "leggeri" del sistema (`performHapticFeedback` con le costanti per i tasti, che il sistema regola per ogni telefono), intensità regolabile; suono facoltativo con i suoni di sistema; anteprima del tasto sopra il dito, animazione breve della pressione, tasto cancella che accelera in modo prevedibile. Tutto rispetta le impostazioni di sistema (vibrazione spenta, animazioni ridotte).

**Temi.** Un tema è un **file di testo semplice** che dice colori, angoli dei tasti, spaziature, font di sistema, ombre, eventuale immagine di sfondo, colori per lo stato premuto, intensità dell'animazione. Formato proposto: chiave = valore, con commenti, leggibile da chiunque, per esempio:

```
name = Night
name.it = Notte
background = #101418
key = #1C2228
key.text = #E8EAED
key.pressed = #2E3A44
key.radius = 8dp
special = #263038
action = #7FB2FF
```

Formato completo in `app/src/main/assets/themes/README.md` (chiavi in inglese, perché il progetto è internazionale). Si possono usare anche i colori dello sfondo di Android 12+ (`@system:accent1_600`).

- Temi pronti nell'app (proposta: 10-15, chiari, scuri, ad alto contrasto, colori dinamici di Android dal 12 in su).
- L'utente crea un tema: lo scrive o lo modifica da uno esistente, lo importa con il selettore di file di sistema (niente permessi di memoria), vede subito l'anteprima. Errori nel file → messaggio chiaro con la riga sbagliata, il resto del tema funziona lo stesso.
- I temi sono dati, non codice: nessun rischio di sicurezza nell'importarli. Si possono condividere come file.
- **Immagini** (fatto il 15/12/2026): un tema può essere uno `.zip` con `theme.txt` e immagini PNG/JPEG/WebP. Immagine di sfondo (riempie, stirata o ripetuta), un'immagine per tipo di tasto (lettere, speciali, invio, ciascuno anche premuto) stirata "a cornice" così gli angoli non si deformano, e un'immagine per un singolo tasto (`key[a]`, `key[space]`) che sostituisce il tasto intero. Limiti contro i file malevoli o enormi: 2 MB per immagine, 16 MB e 150 file per archivio, immagini ridotte in memoria, cartelle dell'archivio appiattite (niente scrittura fuori dalla cartella del tema). I temi importati stanno nella memoria protetta del dispositivo, leggibile anche prima del primo sblocco come il resto della tastiera. Temi nell'app oltre a quelli di soli colori: forme diverse dei tasti (`key.shape`: tondi, a pillola, squadrati, solo una riga sotto la lettera) in Bolle, Capsule, Brutale, Linea, Essenziale; immagini in Macchina da scrivere, Retro (tasti tondi), Meccanica, Neon, Vetro, Carta, Pixel; immagini disegnate da `tools/themes/draw.py`. Un tema sceglie anche il carattere tra quelli del telefono e può mostrare le lettere maiuscole. Le impostazioni (tema, altezza) si vedono subito sulla tastiera aperta. Formato in `app/src/main/assets/themes/README.md`.
- Più avanti: un piccolo editor visuale nell'app che scrive lo stesso file.

## 10. Il resto

Emoji con ricerca (CLDR), maiuscola automatica a inizio frase, doppio spazio = punto, punteggiatura intelligente (spazio prima/dopo), appunti locali (opzionali, a scadenza, esclusi i campi password), tema chiaro/scuro e colori di sistema.

## Come misuriamo la qualità

Uno strumento sul Mac prende frasi vere (Tatoeba CC0, testi di prova nostri), simula tocchi imprecisi e gesti con rumore realistico, e misura: parole sbagliate dopo la correzione, correzioni dannose, tasti risparmiati dalle previsioni, posizione della parola giusta nella barra, tempo per parola. Ogni modifica al decodificatore si valuta con questi numeri prima di andare sul telefono. È la differenza principale rispetto a come nascono molte tastiere amatoriali.

Per i test serve JUnit (o simile) **solo come dipendenza di test**, non nell'APK: da approvare (vedi decisioni).

## Ordine di sviluppo

Aggiornato: prima la tastiera base per tutte le lingue (passi B0-B5 in [lingue.md](lingue.md)), che sostituisce la fase 0; poi le fasi 1-10 sotto, per italiano e inglese e poi per le altre lingue.

| Fase | Contenuto | Risultato visibile |
|---|---|---|
| 0 | Progetto Gradle, servizio IME minimo, layout QWERTY disegnato, invio di lettere, maiuscole, cancella, invio, simboli | una tastiera "stupida" che funziona ovunque |
| 1 | Strumento sul Mac: dizionari it+en con frequenze da Wikipedia + liste ortografiche; formato binario del trie | file dizionario |
| 2 | Barra dei suggerimenti: completamento della parola dal prefisso | suggerimenti |
| 3 | Modello del tocco e decodificatore (errori di battitura, accenti, apostrofi); strumento di valutazione | correzioni nei suggerimenti |
| 4 | Correzione automatica con la politica del punto 8 e l'annullamento | autocorrezione |
| 5 | N-grammi: previsione della parola successiva e scelta col contesto | previsioni |
| 6 | Due lingue insieme, tarate con frasi miste | it+en senza cambiare lingua |
| 7 | Apprendimento locale e pagina "cosa ho imparato" | personalizzazione |
| 8 | Swipe | scrittura a gesti |
| 9 | Emoji, appunti, temi, impostazioni, accessibilità, rifiniture | uso quotidiano |
| 10 | Pubblicazione: test chiuso sul Play Store, poi produzione | sul Play Store |

Le fasi 0-4 sono il minimo per usarla davvero al posto di FUTO; dopo la 5 dovrebbe già prevedere meglio. Lo swipe è alla fase 8 perché si appoggia su decodificatore e modello di lingua: fatto prima, verrebbe peggio.

## Scelte tecniche da confermare

- **Solo Kotlin, niente codice nativo (NDK)** all'inizio. Il decodificatore in Kotlin su un telefono moderno è abbastanza veloce; si passa a C++ solo se le misure lo chiedono.
- **minSdk 29** (Android 10): copre quasi tutti i telefoni in uso e semplifica la gestione delle finestre e dei bordi. targetSdk all'ultima versione richiesta dal Play Store.
- **Formati binari nostri** per dizionario e n-grammi, versionati, letti con memory-map.
