# Alfaglyph: l'idea

Progetto nato il 15/12/2026. Nome scelto il 15/12/2026.

Stato: **passo B1** della tastiera base (16/12/2026). B0 funziona su un telefono Android 16+ (lettere, accenti, maiuscole, simboli, doppio spazio, temi, altezza). B1: lingue attive scelte nelle impostazioni e cambio con la pressione lunga sulla barra spaziatrice; disposizioni latine principali (vedi [lingue.md](lingue.md)). Non ancora provati: orizzontale, tablet/schermo diviso.

## Perché

FUTO Keyboard, provata per qualche giorno, è risultata scomoda: impostazioni confuse e previsioni scarse. Le alternative aperte esistenti sono fork di AOSP LatinIME (HeliBoard, OpenBoard, ...) e si portano dietro dieci e più anni di codice altrui. Vogliamo una tastiera che:

1. **non tracci niente**: nessuna rete, nessuna telemetria, tutto sul telefono;
2. **preveda e corregga bene** in italiano e inglese **insieme**, senza cambiare lingua a mano;
3. abbia **lo swipe** (scrittura a gesti) fatto bene;
4. abbia **poche impostazioni, chiare**, con buone scelte predefinite.

## Decisioni (15/12/2026)

- **Da zero**: niente fork di HeliBoard, AOSP LatinIME, FUTO o altre. Si può studiare il loro funzionamento (e gli articoli scientifici), non copiarne il codice.
- **Swipe**: sì, fa parte della tastiera classica.
- **Progetto pubblico**, separato dal progetto privato da cui nasce (che non va citato nei dettagli).
- **Licenza GPLv3**.
- **Play Store**: sì, è la destinazione (oltre eventualmente a F-Droid).
- **Modelli e dizionari aperti**: solo se la licenza lo permette e solo se servono davvero. Licenza verificata sulla fonte.
- **Nessun permesso internet.** L'unico permesso è `VIBRATE`, per la vibrazione dei tasti.
- **Apprendimento solo locale.** Niente apprendimento dai campi password né da quelli che chiedono di non registrare (modalità incognito delle app).
- **Lingue**: italiano e inglese insieme, nella stessa tastiera.
- **Prima la tastiera classica**, poi le funzioni nuove e i metodi di inserimento alternativi.

## Decisioni (15/12/2026, seconda parte)

- **Tutte le lingue, non solo italiano e inglese.** Si parte dalla tastiera "base" (scrivere in qualunque lingua, senza ancora previsioni) che deve coprire un po' tutte le lingue del mondo. Piano in [lingue.md](lingue.md). Italiano e inglese restano le prime lingue per cui si fanno dizionari e previsioni, e il caso di prova per l'uso misto.
- **Repository su GitHub**, account personale dell'utente: il repository lo crea l'utente.
- **Play Store con l'account sviluppatore personale** dell'utente, dove ha già gli altri progetti.
- **Gratuita**, licenza **GPLv3**.
- **Nome: Alfaglyph** (alfabeto + glifo: le lettere di tutte le scritture). Libero su Play Store, F-Droid, GitHub (utente), Companies House UK e web al 15/12/2026. Marchi registrati verificati il 17/12/2026 su TMview e WIPO: nessuno uguale o vicino nel software. Pacchetto Android `app.alfaglyph`, come le altre app dell'utente. Ricerca in [decisioni.md](decisioni.md).

## Requisiti di esperienza (15/12/2026)

- **Veloce**: nessun ritardo percepibile fra tocco e risposta, apertura istantanea, swipe con risultato immediato.
- **Intuitiva**: si usa senza leggere istruzioni; impostazioni poche e chiare.
- **Bel feedback**: risposta al tocco curata (vibrazione fine, suono facoltativo, animazione e anteprima del tasto).
- **Si adatta a ogni schermo**: telefoni piccoli e grandi, orizzontale, tablet, pieghevoli (aperti e chiusi), finestre divise.
- **Personalizzabile**, con **un buon numero di temi già pronti**, e l'utente deve poter **creare i propri temi con un semplice file di stile**. Dettagli in [architettura.md](architettura.md), sezione "Temi, feedback e velocità".

## Ambiente

- Mac Apple Silicon, Android Studio, adb.
- Kotlin senza dipendenze AndroidX.
- Prove sul telefono di laboratorio; il telefono principale solo in lettura salvo richiesta esplicita.

## Documenti

- [architettura.md](architettura.md): la tastiera classica, pezzo per pezzo, e l'ordine di sviluppo.
- [fonti.md](fonti.md): dizionari, frequenze, corpora e modelli, con licenza verificata.
- [innovazione.md](innovazione.md): funzioni nuove e metodi di inserimento alternativi, per dopo.
- [decisioni.md](decisioni.md): le decisioni aperte per l'utente.
