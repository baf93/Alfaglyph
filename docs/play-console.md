# Play Console: primi test di Alfaglyph

Tutto quello che serve per mettere Alfaglyph in **test chiuso** sul Play Store. Risposte ricavate dal codice al 16/12/2026: vanno riviste se cambiano permessi, backup o librerie.

## 0. Cosa è già pronto nel repository

- **Build firmata:** `signing/release.sh` chiede la password e ricava la chiave di caricamento, come negli altri progetti: su disco non resta niente. Produce `app/build/outputs/bundle/release/app-release.aab` (da caricare) e un APK. Alla prima esecuzione chiede la password due volte e salva l'impronta in `signing/upload-cert.sha256`: quel file va nel repository, non è segreto. Per le build successive basta alzare `versionCode` in `app/build.gradle.kts`.
- **R8** (codice ridotto e ottimizzato) è acceso nella release. La build `fast` è identica ma firmata con la chiave di debug, e si installa accanto alle altre: `./gradlew assembleFast`.
- **Le build di prova ora si chiamano `app.alfaglyph.debug`**, e quindi stanno accanto a quella di Play.
- **I dizionari restano non compressi anche nel bundle** (`BundleConfig` ha `**dict` e `**next`): l'app li legge direttamente dall'APK installato da Play.
- **Dizionari per lingua (17/12/2026):** ogni dizionario è una risorsa della sua lingua (`res/raw-b+<lingua>/`), quindi il bundle ha uno split per lingua e Play installa solo quelli delle lingue del telefono; l'inglese sta nella parte base. Da verificare con il primo test chiuso: che un telefono riceva solo le sue lingue, e dopo quanto arriva il dizionario di una lingua aggiunta nelle impostazioni di Android.
- **Testi e grafica della scheda** sono in `fastlane/metadata/android/{it-IT,en-US}`:
  - titolo, descrizione breve e descrizione completa;
  - icona 512×512;
  - grafica in evidenza 1024×500;
  - schermate in `images/phoneScreenshots`: **ancora da fare**, ne servono almeno 2, in verticale, da un telefono.

  Si rigenerano con `tools/store/render.sh`.
- **Informativa sulla privacy:** `PRIVACY.md`, in inglese e italiano.

## 1. Creare l'app

Play Console → **Crea app**:
- Nome: **Alfaglyph Keyboard** (in italiano la scheda si chiamerà "Alfaglyph Tastiera");
- Lingua predefinita: **English (United States) – en-US**;
- Tipo: **App**; **Gratuita**.

Accetta le dichiarazioni. Il nome del pacchetto si fissa al primo caricamento ed è `app.alfaglyph`.

## 2. Norme sulla privacy

URL: `https://github.com/baf93/Alfaglyph/blob/main/PRIVACY.md`

## 3. Accesso all'app

"Parti della tua app sono soggette a limitazioni?" **No**: non ci sono account, pagamenti né codici.

## 4. Annunci

**No, la mia app non contiene annunci.**

## 5. Classificazione dei contenuti

- Categoria: **Tutte le altre tipologie di app**.
- Rispondi **No** a tutto: violenza, sessualità, linguaggio, sostanze, gioco d'azzardo.
- Interazione fra utenti e contenuti condivisi: **No**. La tastiera scrive nelle altre app, ma non fa comunicare gli utenti tra loro.
- Condivisione della posizione: **No**. Acquisti digitali: **No**.
- Esito atteso: PEGI 3 / Everyone.

## 6. Pubblico di destinazione

- Fasce d'età: **18 anni e oltre**. Le fasce sotto i 13 anni farebbero scattare le norme Famiglie.
- "Potrebbe attrarre i bambini?" **No**.

## 7. Altre dichiarazioni

- App di notizie: **No**.
- App governativa: **No**.
- Funzionalità finanziarie: **nessuna**.
- App per la salute: **nessuna**.
- Tracciamento contatti COVID: **No**.

## 8. Sicurezza dei dati (Data safety)

**La tua app raccoglie o condivide i tipi di dati utente richiesti?** **No.**

Perché:
- **Nessun accesso alla rete:** il manifest ha solo `VIBRATE`, senza `INTERNET`, e non ci sono librerie. Niente può lasciare il telefono dall'app.
- **Testo scritto, parole imparate, appunti e modello dei tocchi** restano sul telefono. Per Play non sono "raccolti", perché non lasciano il dispositivo.
- **Backup di Android:** è spento finché l'utente non lo accende. Anche acceso, l'app dà i dati solo se il backup è cifrato end-to-end con il blocco schermo, o va a un telefono nuovo via cavo. Lo gestisce il sistema e lo sviluppatore non lo riceve: di solito non si dichiara. Se un revisore la pensa diversamente, si aggiunge "Impostazioni app".
- **Esportazione su file:** la sceglie l'utente, il file è cifrato con una sua password e va dove decide lui.

Non avendo account, non serve un URL per eliminare l'account.

## 9. Categoria e contatti della scheda

- Categoria: **Strumenti**. Tag: tastiera, privacy, lingue.
- Email: quella dello sviluppatore. Sito web: `https://github.com/baf93/Alfaglyph`.

## 10. Scheda dello store

Da `fastlane/metadata/android`, per **en-US** e poi **it-IT** (Scheda principale → Gestisci traduzioni → italiano):

| Campo | File |
|---|---|
| Nome dell'app (max 30) | `title.txt` |
| Descrizione breve (max 80) | `short_description.txt` |
| Descrizione completa (max 4000) | `full_description.txt` |
| Icona 512×512 | `images/icon.png` |
| Grafica in evidenza 1024×500 | `images/featureGraphic.png` |
| Screenshot del telefono (da 2 a 8) | `images/phoneScreenshots/*.png` |

Le parti in `<b>…</b>` della descrizione Play le mostra in grassetto.

## 11. Dichiarazione delle autorizzazioni

Non serve nessun modulo: `VIBRATE` non richiede dichiarazioni, e un metodo di input (`BIND_INPUT_METHOD`) è un servizio di sistema, non un permesso da giustificare.

## 12. Il test chiuso

1. **Test → Test chiuso → Crea canale** (o usa "Alpha").
2. **Tester:** una lista email (Google Group o elenco) con **almeno 12 persone**.
3. **Crea release:**
   - carica `app-release.aab`;
   - accetta la **firma dell'app di Play** (Google tiene la chiave di firma, noi la chiave di caricamento);
   - note di rilascio, it/en, max 500 caratteri, per esempio: "Prima versione di prova: tastiera, suggerimenti e correzione in italiano, inglese e spagnolo, scrittura a gesti, più di 40 disposizioni".
4. **Paesi:** tutti, o quelli dei tester.
5. **Invia per revisione.** La prima revisione può richiedere qualche giorno.
6. Ai tester va mandato il **link di adesione** (Test chiuso → Tester → "Partecipa sul Web"). Devono accettare con lo stesso account Google del telefono, e poi installare dal Play Store.

**Account personali creati dopo novembre 2023:** prima di chiedere la produzione servono **almeno 12 tester iscritti per 14 giorni di fila**. Il test interno non conta. Conviene partire presto, anche con una versione incompleta.

## 13. Sul tuo telefono

La versione di Play e quella di prova installata oggi (`app.alfaglyph`, firmata con la chiave di debug) hanno lo stesso nome di pacchetto ma firme diverse. Play non può aggiornarla sopra. Per passare a quella di Play:

1. Alfaglyph → Privacy, backup e licenze → **Esporta in un file** (con password);
2. disinstalla la versione di prova;
3. installa da Play, attivala nelle tastiere, **Importa** il file.

Da ora le build di prova sono `app.alfaglyph.debug` e convivono con quella di Play.

## 14. Prima di ogni nuova versione

- alzare `versionCode`, e `versionName` se serve, in `app/build.gradle.kts`;
- `./gradlew testDebugUnitTest`;
- provare la build `fast` su un telefono (R8 può togliere cose che servono);
- `signing/release.sh`, poi caricare l'AAB nel canale.
