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

**Stato (16/12/2026).** Prima versione fatta (`dict/UserModel.kt`). Un file di testo nell'area privata cifrata dell'app (prima del primo sblocco dopo un riavvio non si legge né si impara), mai nel backup. Impara a ogni fine parola (spazio, punteggiatura, invio, parola scelta dalla striscia, gesto successivo): la parola com'è scritta e la parola che la precede. Una parola che nessun dizionario conosce, scritta 3 volte (o subito, se l'utente la sceglie dalla striscia o annulla la correzione), non si corregge più e compare fra i suggerimenti e fra i candidati dei tocchi. Le parole usate guadagnano fino a 2,4 nat; le coppie dell'utente entrano nel contesto accanto a quelle del dizionario (vince la stima più alta). Una correzione annullata non si ripete. Oltre 20.000 parole o 10.000 parole precedenti si dimezzano tutti i conteggi (le abitudini vecchie sbiadiscono). Nelle impostazioni (Correzione): interruttore e "Cancella quello che ha imparato". Mancano: la pagina per vedere cosa ha imparato, il modello del tocco personale, le parole imparate nello swipe.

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

**Stato (16/12/2026).** Prima versione fatta. Il gesto parte quando il dito si allontana da una lettera di più di 0,6 tasti; la scia si disegna col colore d'accento. Decodificatore (`dict/SwipeDecoder.kt`, tarato con `tools/dict/swipe.py`): percorso ricampionato in 48 punti; ricerca best-first sul trie, in cui le lettere di un prefisso si allineano in ordine ai punti del percorso (ognuna entro 1,3 tasti), la prima all'inizio e l'ultima alla fine, e una svolta netta del percorso (oltre 70°) deve essere una lettera; punteggio: distanza media fra il percorso e quello ideale della parola, più la distanza delle lettere dal percorso, meno la frequenza, più la parola precedente come per i tocchi. Misure con gesti simulati (mira imprecisa di un quarto di tasto, angoli tagliati): parola giusta prima nell'86% dei casi in italiano e nell'89% in inglese, fra le prime tre nel 97-98%. Sul telefono 11-35 ms per parola. La parola si scrive subito, con uno spazio prima se serve; la striscia offre le alternative; cancella subito dopo toglie la parola intera; spento nei campi password e numerici, e si può spegnere nelle impostazioni. Mancano: taratura con gesti veri, decodifica in un thread a parte, gesti per le parole con apostrofo.

**Difficile.** Lettere doppie ("caffè", "letto"), parole brevi, gesti veloci con angoli tagliati, disambiguazione fra parole con percorso quasi uguale ("sono"/"suono", "fatto"/"fato", "per"/"pero"/"però"). La velocità: il risultato deve arrivare in meno di 50 ms dal sollevamento del dito. Dati per tarare: invece di dataset dalla licenza incerta, registriamo i nostri gesti sul telefono di laboratorio con uno strumento di raccolta locale.

## Adattarsi a ogni schermo

Le dimensioni dei tasti si calcolano in **millimetri reali** (dalla densità dello schermo), non in pixel: un tasto deve essere comodo per il pollice sia su un telefono da 6" sia su un tablet da 12". Da qui:

- **Telefono verticale**: tastiera a tutta larghezza, altezza regolabile (una percentuale dello schermo con minimo e massimo in mm).
- **Telefono orizzontale**: altezza ridotta, tasti più larghi che alti; opzione tastiera divisa.
- **Tablet e pieghevoli aperti**: tastiera **divisa** in due metà per i pollici o **flottante** (piccola e spostabile), scelta automatica in base alla larghezza in mm, modificabile.
- **Pieghevoli**: passaggio aperto/chiuso senza ricominciare: la parola in corso si rilegge dal testo prima del cursore, quindi resta finché l'app tiene il testo (provato cambiando la misura dello schermo con la tastiera aperta). La vista nuova legge lo spazio della barra di navigazione già quando si misura, altrimenti la prima volta i tasti finivano sotto i pulsanti di sistema. Cerniera: la tastiera divisa ha il vuoto al centro, dove sta la cerniera verticale; uno schermo interno di pieghevole (circa 12 cm) resta sotto la soglia della divisa (13 cm), quindi la tastiera intera. Le API della cerniera (posizione esatta, mezzo aperto) sono in AndroidX WindowManager o nelle estensioni dei produttori: fuori dalle nostre regole, si aggiungono solo se servono davvero.
- **Modalità a una mano**: tastiera stretta spostata a destra o a sinistra.
- **Bordi**: barra di navigazione a gesti, bordi curvi, fori della fotocamera (inset di sistema).
- **Finestre divise e multi-finestra**: la tastiera segue la larghezza reale della finestra.

Il layout (file di disposizione) dice solo *quali* tasti e in che proporzione; è la vista che li dispone in base allo schermo. Così ogni lingua funziona da sola su ogni schermo.

## Temi, feedback e velocità

**Velocità.** Obiettivi misurabili, controllati sul telefono di laboratorio: tasto disegnato come premuto entro un fotogramma dal tocco (16 ms a 60 Hz, meno sugli schermi a 120 Hz); tastiera visibile in meno di 100 ms all'apertura; suggerimenti aggiornati entro 20-30 ms; risultato dello swipe entro 50 ms dal sollevamento. Come: una sola vista disegnata a mano, niente allocazioni durante il disegno, calcoli di previsione su un thread separato che non blocca mai il disegno, dizionari letti con memory-map (nessun caricamento lungo).

**Feedback.** Vibrazione con intensità scelta dall'utente (16/12/2026: il colpo standard del sistema per i tasti si sentiva poco e non si può regolare; ora la tastiera usa il `Vibrator` con forza e durata dal cursore nelle impostazioni, e chiede il solo permesso `VIBRATE`, che non è di rete); suono facoltativo con i suoni di sistema; anteprima del tasto sopra il dito, animazione breve della pressione, tasto cancella che accelera in modo prevedibile. Tutto rispetta le impostazioni di sistema (vibrazione spenta, animazioni ridotte).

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

**Gesti (16/12/2026).** Da ?123 il dito che scivola su un simbolo lo scrive e torna alle lettere (un tocco semplice resta sui simboli). Da cancella, scivolando a sinistra si selezionano le parole prima del cursore, una ogni 0,6 tasti, e si cancellano quando il dito si stacca; tornando indietro la selezione si accorcia, fino a niente. Sulla barra spaziatrice il cursore segue il dito: più veloce se il dito corre, su e giù di una riga per ogni fila di tasti, e con shift tenuto premuto da un altro dito seleziona invece di spostare.

**Annulla e ripeti, scorciatoie, accessibilità (16/12/2026).** Annulla e ripeti usano una cronologia tenuta dalla tastiera (molte app non ne hanno una, o non la offrono alle tastiere): gli ultimi 30 passi, dove un passo è una parola scritta (con la sua correzione e lo spazio), una serie di cancellazioni, una parola a gesti, un suggerimento, un incolla. Ogni passo si ricava confrontando il testo prima e dopo; annulla torna indietro di un passo, ripeti avanti, e scrivere dopo un annulla scarta i passi annullati. Si azzera cambiando campo, non vale nei campi password. Dopo una cancellazione due icone piccole, annulla e ripeti, compaiono accanto a incolla; sono sempre nel pannello ⋯. Senza passi nostri da annullare si chiede all'app (ctrl-Z). Scorciatoie di testo: parola breve e testo intero, scritte nelle impostazioni (Correzione), solo sul telefono nell'area cifrata, incluse nel backup; la parola breve fa comparire il testo al centro della striscia e non viene mai corretta. Con TalkBack la tastiera dice il tasto sotto il dito e lo scrive quando il dito si stacca lì; staccandosi fuori dalla tastiera non scrive niente. Lo stesso vale per i pannelli emoji, appunti e ⋯ (un appunto password coperto resta coperto anche a voce); le liste scorrono con due dita, come ovunque con TalkBack. Sulla griglia 3×3, con TalkBack, il dito sopra una lettera piccola la legge e staccandolo lì la scrive; al centro del tasto c'è la lettera grande. La dimensione del testo scelta nel telefono cambia le scritte dei tasti e della striscia per metà, in su e in giù, fra -15% e +12%. C'è già il tema ad alto contrasto.

**Griglia 3×3 (16/12/2026).** Disposizione a tasti grandi (`grid.txt`): nove tasti, un tocco scrive la lettera al centro, uno scorrimento verso una delle otto direzioni scrive la lettera piccola che sta da quel lato. Le nove lettere più frequenti di italiano, inglese e spagnolo stanno al centro, le otto successive attorno alla e, le più rare si scrivono scorrendo dai tasti esterni verso il centro; la disposizione è nostra. Il formato dei file ha la sezione `[slide]`, l'intestazione `heights` (righe più alte) e `suggested = no` (mai scelta da sola). Sulla griglia niente scrittura a gesti, e la correzione non usa la posizione dei tocchi (che lì non dice niente).

**Cosa ho imparato, modalità riservata (16/12/2026).** Nelle impostazioni (Correzione → Cosa ho imparato) l'elenco delle parole imparate, con quante volte e quando l'ultima, la ricerca e la ✕ per dimenticarne una (con le sue coppie e la correzione rifiutata). Le parole non scritte da 3 mesi, 6 mesi o un anno (predefinito) si dimenticano da sole; mai, a scelta. Il file tiene per ogni parola il giorno in cui è stata scritta l'ultima volta (i file vecchi senza data valgono da oggi). La pagina legge il file, scrive ogni cambio subito e fa rileggere il file alla tastiera. Dal pannello ⋯, "Riservata" ferma per 10 minuti l'apprendimento, gli emoji recenti, gli appunti e il log dei gesti; i tre puntini prendono il colore d'accento finché dura, e un secondo tocco la spegne. Annulla e ripeti restano (sono solo in memoria e per il campo).

**Swipe: parole imparate, apostrofi, thread (16/12/2026).** Le parole imparate che i dizionari non hanno (nomi, gergo) sono candidate anche a gesti: le prime e ultime lettere devono stare vicino all'inizio e alla fine del gesto, poi `SwipeDecoder.shape()` misura la forma come per le altre; contano come una parola di frequenza 120 più il bonus dell'apprendimento. In italiano, francese e catalano un gesto solo scrive anche una parola elisa e la successiva ("l'amico", "c'è"): dopo una parola che finisce con l'apostrofo la ricerca riparte dalla radice del dizionario con una vocale o una h. Le coppie che i dati delle parole successive hanno costano meno (con la loro probabilità), quelle che non hanno costano 1,5 nat in più, altrimenti nascono coppie come "m'anni"; le parole che sembrano elise ma non lo sono ("po'": dopo di loro di solito non c'è una vocale) non valgono. Su 400 parole simulate una sola si rompe ("tre" → "t'è"). La decodifica gira in un thread suo: la scia e i tasti restano fluidi; qualunque altro input prima aspetta il risultato, così l'ordine delle parole non cambia.

**Accenti e apostrofi dal contesto (16/12/2026).** Una parola scritta senza accento diventa la forma accentata quando questa è più probabile di 1 nat, contando la frequenza e le parole prima ("questo e" → "questo è"); prima contava solo la frequenza, con 45 gradini di distacco. Misura nuova di `sentences.py`, parole scritte esattamente (accenti e apostrofi compresi) con battiture imprecise: 83,8% → 85,8% su 1000 frasi di Tatoeba (margini provati da 0,6 a 2,4 nat). Apostrofi: "lamico" → "l'amico" quando le lettere non sono una parola (o sono solo un refuso raro, come "luomo") e la parola dopo l'apostrofo è comune; "un altra" → "un'altra" e "qual'è" → "qual è" quando una delle due coppie è più frequente di 2 nat nei dati delle parole successive ("un altro", "un amico", "la acqua" restano). Un tocco sulla parola corretta rimette il testo com'era.

**Tocco personale, tasti che crescono, correzioni ricordate, frasi (16/12/2026).**
- *Tocco personale* (`dict/TouchModel.kt`): per ogni disposizione, orientamento e modo a una mano, lo scostamento medio dei tocchi di ogni tasto dal suo centro, imparato solo dalle parole tenute come scritte (un tocco più lontano di 0,8 tasti non insegna). Il decodificatore dei tocchi usa i centri spostati; uno scostamento conta per intero solo dopo una trentina di tocchi. Solo numeri, in `touch.txt` nell'area cifrata, cancellato con quello che ha imparato, mai dai campi che chiedono di non imparare. `tools/dict/touch.py`: chi preme sempre spostato di 0,4 tasti passa dal 91,3% al 96,5% di parole giuste; chi preme al centro resta al 97%.
- *Tasti che crescono* (`KeyboardView.grow()`): un tocco vicino al bordo fra due lettere (entro 1 nat) va a quella che più spesso viene dopo le lettere già scritte, secondo l'albero dei dizionari; mai sulla prima lettera. `tools/dict/keybias.py`: lettere giuste 86,6% → 91,8%, parole del dizionario scritte esattamente 53% → 72%; parole sconosciute 39% → 38%.
- *Correzioni ricordate*: le ultime 20 correzioni con le altre candidate. Subito dopo, la striscia mostra la parola com'era scritta e le alternative; tornando col cursore alla fine di una parola corretta (finché il testo lì è ancora quello), le ripropone. Scegliere la parola come scritta vale come "non correggere più".
- *Frasi*: dopo una parola, se le due o tre parole successive insieme hanno probabilità almeno 0,3, la frase occupa le due caselle di sinistra della striscia e un tocco la scrive tutta; a destra resta il secondo suggerimento. `tools/dict/phrases.py`: compare dopo il 3% delle parole ed è giusta metà delle volte.
- *Tastiera per app* (`settings/AppLayouts.kt`): ogni app ritrova la disposizione usata l'ultima volta, salvata nell'area cifrata, fuori dai backup; si può spegnere.
- *Dimensione delle lettere*: impostazione propria (70–130%, 90% di partenza), non segue più il carattere di sistema.

**Altre disposizioni e telex (16/12/2026).** Ceco, slovacco (QWERTZ con la riga delle lettere accentate in alto), ungherese, lituano, lettone (riga delle lettere nazionali in alto), estone; lao, khmer e birmano dai layout standard di xkeyboard-config. Vietnamita in telex: `ime/Composer.kt` è l'interfaccia comune dei compositori (coreano e telex), `ime/TelexComposer.kt` ricostruisce la parola dai tasti a ogni tasto (aa → â, aw → ă, dd → đ, uow → ươ, s f r x j toni, z nessuno; lo stesso tasto ripetuto torna indietro) e mette il tono sulla vocale giusta. La disposizione vietnamita con gli accenti alla pressione lunga resta, ma non viene più scelta da sola. Le lingue senza spazi fra le parole (thai, lao, khmer, birmano) hanno le tastiere ma non ancora le previsioni: serve una divisione in parole sia per contare sia nell'app. Il 17/12/2026 la parte nell'app è fatta (`ime/Spaceless.kt`): la parola che si sta scrivendo è l'ultimo pezzo della frase secondo le divisioni di `android.icu` (con i dizionari di Android per queste scritture), allungato finché il nostro dizionario lo riconosce come inizio di parola; un suggerimento scelto non aggiunge lo spazio e la striscia passa alle parole successive; niente correzione automatica, perché dove finisce una parola è solo una stima. Manca la divisione per contare: un filtro con ICU4J davanti a `count.py`, poi i conteggi di thai, lao, khmer e birmano.

**Dizionari fuori da git (16/12/2026).** I file `.dict` e `.next` non sono più nel repository: sono allegati di una release di GitHub (`dict-AAAA-MM-GG`), elencati con indirizzo e SHA-256 in `app/dictionaries.txt`. Il task Gradle `fetchDictionaries` (prima di `preBuild`) scarica quelli che mancano o sono diversi e controlla l'impronta; `tools/dict/release.sh` crea una release nuova e riscrive l'elenco. È la compilazione sul Mac che scarica: l'app resta senza rete. I dizionari restano nella storia dei commit di prima del 16/12/2026.

**Appunti (16/12/2026).** Un'icona nella striscia apre, al posto dei tasti, gli ultimi 20 testi copiati, due per riga, il più recente per primo: un tocco incolla e torna ai tasti, una pressione lunga ne dimentica uno, "Cancella tutto" li dimentica tutti. Solo in memoria (mai scritti da nessuna parte, persi quando la tastiera si ferma), ognuno dimenticato dopo un'ora. I testi che l'app che li copia segna come sensibili (le password copiate dai password manager, Android 13+) compaiono coperti da pallini e si dimenticano dopo due minuti. Non si tengono quelli copiati mentre è aperto un campo che chiede di non imparare, quelli oltre 20.000 caratteri.

**Password manager (16/12/2026).** Nei campi di accesso i suggerimenti del password manager (1Password, Bitwarden, Google…) compaiono come pillole sopra la striscia (Android 11+, "inline suggestions"). La tastiera non vede le password: ogni pillola la disegna il password manager in una sua vista, e il tocco riempie il campo attraverso l'autofill di Android. Lo stile delle pillole va passato nel formato di AndroidX `autofill.inline` v1, che i password manager leggono: lo costruiamo a mano, senza la libreria.

**Backup (16/12/2026).** Due strade, nella pagina Privacy, backup e licenze. Il backup di Android (`backup/Backup.kt`), spento finché l'utente non lo accende: impostazioni, temi importati e quello che ha imparato; verso Google solo se Android lo cifra con il blocco schermo, sempre nel passaggio diretto a un telefono nuovo. Oppure un file con tutto, cifrato con una password scelta dall'utente (PBKDF2 e AES-GCM di Android, `backup/BackupFile.kt`), da esportare e importare a mano. Provato il 16/12/2026 con il trasporto locale di Android (`bmgr transport com.android.localtransport/.LocalTransport`, `settings put secure backup_local_transport_parameters fake_encryption_flag=true`, `bmgr backupnow`, `bmgr restore`): backup e ripristino danno file identici. Il trasporto locale segnala la cifratura finta con il bit 31 (`FLAG_FAKE_CLIENT_SIDE_ENCRYPTION_ENABLED`, nascosto nell'SDK), che solo le build di prova accettano; nelle build di prova l'agente scrive nel log (`AlfaglyphBackup`) i segnali ricevuti. Il backup di Google vero non è provato.

**Misure su frasi vere (16/12/2026).** Con `tools/dict/sentences.py` sulle frasi di Tatoeba tenute da parte: aggiungere ai conteggi di Wikipedia le frasi di Tatoeba con peso 20 (`merge-counts.py`) porta le parole previste prima di scriverle dal 15% al 33% (italiano) e dal 19% al 33% (inglese), i tocchi risparmiati dalla striscia dal 34% al 45% e dal 37% al 47%, le parole giuste dopo lo spazio scrivendo con errori dall'82% all'86% e dall'85% all'88%. L'apprendimento, su 1000 frasi a caso (non di una sola persona), aggiunge 4-5 punti alle previsioni e 2-3 alla correzione e allo swipe.

## 10. Il resto

Emoji con ricerca (CLDR), maiuscola automatica a inizio frase, doppio spazio = punto, punteggiatura intelligente (spazio prima/dopo), appunti locali (opzionali, a scadenza, esclusi i campi password), tema chiaro/scuro e colori di sistema.

## Come misuriamo la qualità

Uno strumento sul Mac (`tools/dict/sentences.py`) prende frasi vere (Tatoeba, le frasi con l'id che finisce per 0, escluse dai conteggi), simula tocchi imprecisi e gesti con rumore realistico, e misura: parole sbagliate dopo la correzione, correzioni dannose, tasti risparmiati dalle previsioni, posizione della parola giusta nella barra, tempo per parola. Ogni modifica al decodificatore si valuta con questi numeri prima di andare sul telefono. È la differenza principale rispetto a come nascono molte tastiere amatoriali.

Per i test serve JUnit (o simile) **solo come dipendenza di test**, non nell'APK: da approvare (vedi decisioni).

## Ordine di sviluppo

Aggiornato: prima la tastiera base per tutte le lingue (passi B0-B5 in [lingue.md](lingue.md)), che sostituisce la fase 0; poi le fasi 1-10 sotto, per italiano e inglese e poi per le altre lingue.

| Fase | Contenuto | Risultato visibile |
|---|---|---|
| 0 | Progetto Gradle, servizio IME minimo, layout QWERTY disegnato, invio di lettere, maiuscole, cancella, invio, simboli | una tastiera "stupida" che funziona ovunque |
| 1 (in corso, 16/12/2026) | Strumento sul Mac: dizionari it+en con frequenze da Wikipedia + liste ortografiche; formato binario del trie. Fatto: conteggio al volo da Wikipedia, formato `.dict` (trie per parola senza accenti né maiuscole, frequenza 1-255, letto in memory-map). Fatti italiano (620 milioni di parole contate, 50 minuti) e inglese (515 milioni, 32 minuti): 200.000 parole ciascuno, 6,8 MB, più le previsioni (4,8 e 3,7 MB). Mancano le liste ortografiche e il testo parlato (Tatoeba) | file dizionario |
| 2 (in corso, 16/12/2026) | Barra dei suggerimenti: completamento della parola dal prefisso. Fatto: tre suggerimenti nella striscia in alto (il migliore al centro), le lingue di scrittura insieme, maiuscole come scritte, elisioni ("l'am" → "amico"), niente suggerimenti in password, indirizzi, email; la punteggiatura dopo un suggerimento va prima del suo spazio | suggerimenti |
| 3 (in corso, 16/12/2026) | Modello del tocco e decodificatore (errori di battitura, accenti, apostrofi); strumento di valutazione. Fatto: la tastiera ricorda dove è caduto ogni tocco; il decodificatore (`dict/Decoder.kt`) cerca nel trie le parole i cui tasti sono vicini ai tocchi (distanza gaussiana) con al più una lettera in più o in meno, e le pesa con la frequenza ("ciap" → "ciao"). `tools/dict/evaluate.py` simula tocchi imprecisi e misura: con il dizionario italiano provvisorio la parola giusta è prima nel 96-99% dei casi contro il 65% dei soli tasti toccati, e in 1-5 casi su 100 una parola scritta giusta perde il primo posto. Mancano: tarare la dispersione dei tocchi sull'uso reale, contesto della parola prima (fase 5) | correzioni nei suggerimenti |
| 4 (in corso, 16/12/2026) | Correzione automatica con la politica del punto 8 e l'annullamento. Fatto: corregge allo spazio o alla punteggiatura; nella striscia la parola che verrà scritta è al centro su una pillola col colore d'accento, quella scritta a sinistra (un tocco la tiene); dopo la correzione al centro compare "↩ parola scritta" e un tocco la rimette. Corregge una parola che nessun dizionario conosce se la migliore è molto più probabile delle lettere scritte e davanti alla seconda; una parola vera ma rara solo se una molto più comune è a una svista di distanza ("teh" → "the"); accenti mancanti ("perche" → "perché") se la parola accentata è almeno 20 volte più comune; maiuscole dei nomi ("london" → "London") a meno che una parola comune vicina sia più probabile ("cisa" → "cosa"). Il decoder considera, oltre ai tocchi imprecisi, una svista per parola: lettera saltata, doppia, in più o due lettere invertite. Cancella subito dopo rimette quello che avevi scritto, e la parola non viene più corretta per la sessione. La parola precedente decide fra candidati vicini ("io vengi" → vengo), ma non se correggere. Misure (italiano e inglese): con un tasto sbagliato prudente corregge circa 85 errori su 100 (2 su 100 male), decisa circa 9 su 10 (2 su 100); con qualsiasi errore, sviste comprese (`evaluate.py --errors 0.3 --autocorrect`), circa 55 e 65 su 100; parole rare fuori dal dizionario scritte apposta cambiate: circa 11 su 100 prudente, 17 decisa. Mancano: ricordare le parole rifiutate e quelle dell'utente (fase 7), contesto nella correzione (fase 5). Il 17/12/2026, parole con più errori: il decodificatore ammette 2 sviste (lettera mancante, in più, invertita) dalle parole di 5 lettere e 3 da quelle di 8, e la correzione si fida di più del candidato migliore nelle parole lunghe (1 nat per lettera oltre la quarta, se è avanti di 1 sul secondo). L'utente preferisce una correzione in più che una in meno: "Prudente" (predefinita) è ora quella che era "Decisa" (corregge se il candidato è fino a 1 nat meno probabile delle lettere scritte, anche a pari merito col secondo), e "Decisa" va oltre (1,5). Misura su frasi Tatoeba con errori più duri (`sentences.py --hard`: anche tasti vicini, fino a una svista ogni tre lettere): parole giuste dopo lo spazio da 78,5 a 82 su 100; con 2 sviste da 28 a 56, con 3 o più da 15 a 50; nella striscia da 53 a 68 e da 35 a 60; le parole scritte giuste restano giuste. Il prezzo: le parole rare fuori dal dizionario scritte apposta vengono cambiate più spesso (un tocco annulla, e la parola resta). | autocorrezione |
| 5 (in corso, 16/12/2026) | N-grammi: previsione della parola successiva e scelta col contesto. Fatto: `build.py` scrive anche `<lingua>.next`, le 16 parole che più spesso seguono ognuna delle 47.000 parole più frequenti (e l'inizio frase), con la probabilità; 4,8 MB per l'italiano, letto in memory-map. Dopo uno spazio la striscia propone le parole successive ("ti" → amo, ho, voglio; inizio frase → Il, La, Nel; dopo "l'" → anno, album, opera); mentre scrivi la parola prima dà un vantaggio alle parole che la seguono spesso. Mancano: testo parlato (Tatoeba) perché le previsioni da Wikipedia sono enciclopediche, contesto per le parole dopo cui ne vengono migliaia ("l'"), contesto nella correzione automatica, taratura sul Mac | previsioni |
| 6 (in corso, 16/12/2026) | Due lingue insieme, tarate con frasi miste. Fatto: le lingue di scrittura scelte lavorano insieme senza cambiare tastiera; suggerimenti, previsioni e correzioni prendono da tutti i dizionari, e una parola valida in una delle lingue non viene mai corretta ("i" resta minuscolo perché è un articolo italiano). Correzione delle maiuscole dei nomi ("london" → "London"), apostrofi inglesi ("dont" → "don't"). Il 17/12/2026, lingua della frase in corso (`ime/SentenceLanguage.kt`): le ultime 8 parole della frase contano per ogni lingua che le conosce (di più se comuni), e le parole delle altre lingue pagano fino a 2,5 nat in completamenti, correzioni e parole successive. Manca: taratura con frasi miste | it+en senza cambiare lingua |
| 7 | Apprendimento locale e pagina "cosa ho imparato" | personalizzazione |
| 8 | Swipe | scrittura a gesti |
| 9 | Emoji, appunti, temi, impostazioni, accessibilità, rifiniture. Già fatto: pagina delle emoji (tasto accanto alla virgola; griglia che scorre per categorie, recenti in cima, pressione lunga per il colore della pelle; dati da `emoji-test.txt` di Unicode, solo le emoji che il telefono sa disegnare; le recenti non vengono salvate nei campi password né dove l'app chiede di non imparare), tastiera a una mano (80% della larghezza, da un lato, con i pulsanti per spostarla o tornare a tutta larghezza), tastiera divisa in orizzontale, schermata "Licenze e fonti". Il 17/12/2026: riga dei numeri opzionale sopra le lettere (cifre della lingua, ١ ٢ ٣ per l'arabo; spegne le cifre piccole sui tasti), voce "Voce" nel menu ⋯ che passa alla tastiera vocale del telefono se ce n'è una attiva (noi non abbiamo rete), impostazioni rifinite (icone delle sezioni, pulsanti uguali dappertutto, pagina Privacy e info con i punti della privacy, link all'informativa, al codice e alle segnalazioni su GitHub, licenze su una pagina a sé, margini giusti in orizzontale), nell'elenco delle lingue solo quelle con un dizionario. TalkBack: i tasti si leggono esplorando col dito (c'era già), da provare a mano. Il 17/12/2026: ricerca delle emoji (la lente nella barra delle emoji: le lettere vanno alla ricerca, la striscia mostra le emoji trovate, nomi e parole chiave di Unicode CLDR in tutte le lingue delle tastiere, `keyboard/EmojiSearch.kt`); ordine delle tastiere scelto dall'utente (freccia su nella pagina Tastiere: è l'ordine della lista sulla barra spaziatrice, e la prima è quella usata quando non ce n'è una usata per ultima); coreano e vietnamita con suggerimenti e parole successive (in coreano anche con l'ultima consonante letta come inizio della sillaba dopo, 한 → 하나). Il 17/12/2026: correttore ortografico di sistema (`spell/SpellChecker.kt`): le altre app sottolineano le parole che nessun dizionario delle lingue scelte conosce (né le parole dell'utente) e propongono i candidati del decodificatore, con le distanze tra i tasti della tastiera dell'utente; si sceglie nelle impostazioni di Android (Lingue → Correttore ortografico). Non impara dalle parole controllate. Il 17/12/2026: tastiera flottante (`ime/FloatingFrame.kt`, voce "Flottante" nel menu ⋯): la finestra copre lo schermo ma prende i tocchi solo sui tasti e sulla maniglia, l'app non viene spinta in su; la maniglia la sposta, le prese ai due angoli la ingrandiscono o rimpiccioliscono (larghezza e altezza insieme, il lato opposto resta fermo); posto e misura restano nelle impostazioni. La ricerca emoji usa il colore della pelle dell'ultima emoji scelta con un colore. Una parola scritta in minuscolo non viene corretta con la maiuscola di un'altra lingua ("restaurant", non "Restaurant"). Le lettere senza apostrofo diventano un pronome eliso solo nelle coppie che i testi hanno (t', m', c' e simili: "tel" non diventa più "t'el"); articoli e preposizioni vanno davanti a ogni parola ("lamico" → "l'amico"). La misura sulle frasi italiane non cambia. Formato dei temi: `strip.selected` per il suggerimento che scriverà lo spazio, `handle` e `handle.mark` per la maniglia della tastiera flottante, colori brevi `#RGB`. Tastierino del telefono a pressioni ripetute e T9 (vedi lingue.md, B7); le scritte troppo lunghe per il tasto si rimpiccioliscono | uso quotidiano |
| 10 | Pubblicazione: test chiuso sul Play Store, poi produzione | sul Play Store |

Le fasi 0-4 sono il minimo per usarla davvero al posto di FUTO; dopo la 5 dovrebbe già prevedere meglio. Lo swipe è alla fase 8 perché si appoggia su decodificatore e modello di lingua: fatto prima, verrebbe peggio.

## Scelte tecniche da confermare

- **Solo Kotlin, niente codice nativo (NDK)** all'inizio. Il decodificatore in Kotlin su un telefono moderno è abbastanza veloce; si passa a C++ solo se le misure lo chiedono.
- **minSdk 29** (Android 10): copre quasi tutti i telefoni in uso e semplifica la gestione delle finestre e dei bordi. targetSdk all'ultima versione richiesta dal Play Store.
- **Formati binari nostri** per dizionario e n-grammi, versionati, letti con memory-map.

**Revisione del codice (16/12/2026).** Obiettivi: semplicità, fluidità, prestazioni, sicurezza.
- *Sicurezza.* Annulla/ripeti non tiene niente nei campi password, neanche le cancellazioni. L'importazione di un backup legge al massimo 64 MB, sia il file sia ogni parte che contiene.
- *A ogni tasto.* La mappa dei tasti si costruisce solo quando cambia la tastiera. I tocchi si decodificano una volta per tasto, non due (barra e correzione). Le ultime liste di parole successive restano in memoria. I tasti che crescono non chiedono la parola all'app. Il modello dei tocchi si salva su un altro thread.
- *Altro.* Lingue e disposizioni scelte vengono ricalcolate solo quando cambiano. Le parole imparate si contano senza creare liste e, per lo swipe, sono indicizzate per prima e ultima lettera. Il registro dei gesti (solo nelle build di prova) tiene al massimo 3 MB.
- *Test.* `app/src/test` contiene 30 test, che girano con `./gradlew testDebugUnitTest`. Coprono telex, coreano, annulla/ripeti (password comprese) e, sui dizionari veri, decodifica, parole successive e apostrofi. Dal 17/12/2026 anche Tamil99 e singalese, la lingua della frase, la ricerca delle emoji e le finali coreane.
- *File.* Da `ime/AlfaglyphIme.kt` sono usciti `EditHistory.kt` (annulla/ripeti), `Elision.kt` (apostrofi), `AutofillBar.kt` (password manager) e `Scores.kt` (peso della parola prima). Da `keyboard/KeyboardView.kt` è uscito `SuggestionStrip.kt` (le tre parole o la frase della barra).
