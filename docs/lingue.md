# Tutte le lingue: la tastiera base

Proposta del 15/12/2026, da approvare. La "tastiera base" è quella che permette di **scrivere correttamente** in una lingua: tasti giusti, accenti, maiuscole, direzione del testo. Previsioni e correzione arrivano dopo, lingua per lingua, quando ci sono i dati.

## Perché non è solo "cambiare le lettere sui tasti"

Le scritture del mondo funzionano in modi diversi, e ognuna chiede qualcosa in più alla tastiera. Le raggruppo per difficoltà:

| Gruppo | Lingue (esempi) | Cosa serve in più | Difficoltà |
|---|---|---|---|
| **A. Alfabeti latini** | italiano, inglese, francese, tedesco, spagnolo, portoghese, polacco, ceco, turco, rumeno, ungherese, nordiche, baltiche, vietnamita, indonesiano, swahili, ... | disposizioni diverse (QWERTY, AZERTY, QWERTZ), accenti sulla pressione lunga, regole di maiuscola per lingua (turco: i/İ, ı/I), vietnamita con molti accenti sovrapposti | bassa |
| **B. Altri alfabeti** | russo, ucraino, bulgaro, serbo (cirillico), greco, armeno, georgiano | più tasti per riga (il russo ne ha 11-12), alcune lingue in due alfabeti (serbo) | bassa |
| **C. Da destra a sinistra** | arabo, persiano, urdu, ebraico | la tastiera si limita a scrivere i caratteri: la forma delle lettere arabe la gestisce il sistema; servono però il cursore e la cancellazione corretti, numeri e punteggiatura giusti, disposizione speculare di alcuni tasti | media |
| **D. Scritture indiane e simili** | hindi, marathi, nepalese (devanagari), bengali, tamil, telugu, kannada, malayalam, gujarati, punjabi, singalese | molti caratteri: vocali che si attaccano alla consonante, consonanti legate; servono disposizioni a più livelli o fonetiche, e la cancellazione "per pezzo" | media-alta |
| **E. Senza spazi fra le parole** | thai, lao, khmer, birmano | per la base poco in più (molti tasti); per le previsioni servirà dividere le parole | media (base), alta (previsioni) |
| **F. Coreano** | coreano (hangul) | le lettere si **compongono** in sillabe mentre scrivi: serve un piccolo "compositore" | media |
| **G. Cinese e giapponese** | cinese (pinyin, zhuyin, cangjie), giapponese (kana → kanji) | si scrive la pronuncia e si sceglie l'ideogramma da un elenco: è un **motore di conversione** con dizionari enormi, quasi una tastiera a sé | molto alta |

**Proposta**: la tastiera base copre **A, B, C, F** subito, poi **D** ed **E**. Il gruppo **G** è un progetto a parte, da valutare dopo (ci sono motori aperti, ma le licenze e le dimensioni vanno studiate). Con A+B+C+D si arriva già alla grande maggioranza delle persone che usano una tastiera a lettere.

## Cosa cambia nell'architettura

Rispetto all'impostazione per italiano e inglese ([architettura.md](architettura.md)):

1. **Le disposizioni dei tasti diventano dati, non codice.** Ogni lingua è un file che dice: righe di tasti, cosa esce con la pressione lunga, cosa fa il tasto maiuscole, direzione, tasti speciali. Aggiungere una lingua = aggiungere un file (anche per chi contribuisce senza saper programmare).
2. **Un "compositore" opzionale per le lingue che lo chiedono** (coreano, accenti morti per il vietnamita, eventualmente alcune scritture indiane): un pezzo piccolo che trasforma la sequenza di tasti in testo. Le lingue semplici non lo usano.
3. **Testo trattato per "caratteri visibili", non per lettere singole**: cancellare un'emoji, un carattere con accento composto o una sillaba devanagari deve togliere quello che l'utente vede come un carattere. Per questo usiamo le funzioni Unicode già presenti in Android (`android.icu`: divisione in caratteri e parole, maiuscole per lingua, normalizzazione). Non sono una dipendenza esterna: sono parte del sistema.
4. **Lingue attive scelte dall'utente**, più di due: il tasto globo (o lo scorrimento sulla barra spaziatrice) passa da una disposizione all'altra. Le lingue con la stessa disposizione (italiano, inglese, spagnolo...) restano insieme senza cambiare tastiera, come già previsto per it+en.
5. **Dizionari per lingua costruiti allo stesso modo**: lo strumento sul Mac conta le parole dalla Wikipedia di quella lingua (esiste per oltre 300 lingue, stessa licenza CC BY-SA 4.0). Le liste ortografiche, dove servono, vanno verificate lingua per lingua: le licenze dei dizionari Hunspell cambiano da lingua a lingua.
6. **Caratteri da mostrare**: i tasti si disegnano con i font del sistema; Android li ha per quasi tutte le scritture. Niente font nell'APK.

## Da dove prendere le disposizioni dei tasti

- **Unicode CLDR** contiene descrizioni di tastiere per molte lingue (formato "Keyboard 3.0"), con la stessa licenza già verificata per CLDR (Unicode License v3, compatibile con GPL). **Da verificare** quante lingue copre e se descrive tastiere da telefono o solo da computer: in ogni caso è un buon punto di partenza per non sbagliare l'ordine delle lettere.
- Le disposizioni nazionali standard (AZERTY, QWERTZ, ЙЦУКЕН, InScript per le lingue indiane) sono fatti, non opere protette: le possiamo riscrivere nel nostro formato.
- Le altre tastiere aperte **non** le copiamo (scelta del progetto), ma possiamo confrontarci per controllare.

## Ordine di sviluppo della tastiera base

| Passo | Contenuto |
|---|---|
| B0 (fatto il 15/12/2026, da provare) | Servizio IME, vista disegnata, formato dei file di disposizione, una disposizione (italiano/inglese QWERTY), simboli e numeri, maiuscole, cancella, invio secondo il tipo di campo |
| B1 (in gran parte fatto il 16/12/2026) | Scelta delle lingue attive e cambio di disposizione; gruppo A (latine, con le varianti AZERTY/QWERTZ e le regole di maiuscola). Fatto: **lingue e tastiere sono due scelte distinte** nelle impostazioni: le *lingue* sono quelle in cui si scrive (serviranno a previsioni e correzione; ora danno le regole delle maiuscole e il nome sulla barra spaziatrice), le *tastiere* sono le disposizioni dei tasti, ognuna adatta ad alcune lingue ma usabile con tutte. Cambio di tastiera con la pressione lunga sulla barra spaziatrice (il globo apre l'elenco delle tastiere del sistema). Tastiere: QWERTY (accenti di inglese, italiano, portoghese, polacco, olandese, rumeno, ...), QWERTY ñ, AZERTY, QWERTZ, QWERTY å ä ö, QWERTY å æ ø, Q turca (i/İ e ı/I giuste). All'inizio: lingua del telefono più inglese, e le tastiere adatte. Mancano: altre lingue latine (ceco, ungherese, baltiche, ...), ordine delle tastiere scelto dall'utente |
| B2 (fatto il 16/12/2026) | Gruppo B: russo (ЙЦУКЕН), ucraino, bulgaro (fonetica ЯВЕРТЪ), serbo e macedone in cirillico, serbo/croato/bosniaco/sloveno in latino (QWERTZ con š đ č ć ž), greco, armeno (fonetica, da far controllare a chi parla armeno), georgiano (fonetica, senza maiuscole: `case = none`) |
| B3 (in gran parte fatto il 16/12/2026) | Gruppo C: arabo, persiano (con le loro cifre sui numerini e nella pagina dei simboli, le cifre occidentali sulla pressione lunga), ebraico. Il testo da destra a sinistra lo gestisce Android (provato: "سلام" esce unito e allineato a destra). Manca: urdu (le disposizioni sui telefoni sono diverse fra loro: da scegliere con chi lo parla), scelta delle cifre arabe o occidentali |
| B4 (fatto il 16/12/2026) | Coreano: disposizione a due serie (두벌식) e compositore che unisce le lettere in sillabe mentre scrivi (ㅎ ㅏ ㄴ → 한; una vocale dopo la consonante finale la sposta nella sillaba dopo; cancella toglie una lettera alla volta), provato sul telefono. Vietnamita: QWERTY con tutte le vocali e i toni sulla pressione lunga e la đ. Manca: il metodo Telex per il vietnamita (si scrivono i toni con lettere, "aa" → â), da valutare |
| B5 (iniziato il 16/12/2026) | Gruppi D ed E. Fatto: hindi/marathi/nepalese (InScript, Maiusc dà le vocali piene e le aspirate), thai (Kedmanee); i segni che si attaccano alla lettera prima si vedono su un cerchietto tratteggiato. Bengali/assamese, punjabi (gurmukhi), gujarati, oriya, tamil, telugu, kannada, malayalam: InScript ricavato dalla disposizione hindi da `tools/layouts/inscript.py` (InScript mette la stessa lettera di ogni scrittura indiana sullo stesso tasto). Mancano: Tamil99 (la disposizione che usa chi scrive in tamil), singalese; lao, khmer, birmano; controllo di chi parla queste lingue. Il 17/12/2026: nelle scritture dell'India e del Sud-est asiatico (U+0900–U+109F) i segni che si attaccano alla lettera sono vocali con il loro tasto, non accenti: la normalizzazione delle parole (`Dictionary.fold` e `build.py`) li tiene, così "मैं" trova मैं, में, मैंने; provato su un telefono con un dizionario hindi. |
| poi | Previsioni e correzione: prima italiano e inglese (fasi 1-8 di [architettura.md](architettura.md)), poi le altre lingue una alla volta |

Le prove nelle lingue che non conosciamo: testi di esempio da Tatoeba (CC0) e controllo con chi parla la lingua, se troviamo volontari una volta pubblicato.
