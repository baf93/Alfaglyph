# Decisioni

Aggiornato il 15/12/2026. Le decisioni prese vanno anche in [idea.md](idea.md).

## Prese

- **Nome: Alfaglyph** (15/12/2026). Marchi verificati il 17/12/2026 su TMview (tutti gli uffici aderenti, ricerca "contiene"): nessun marchio per "alfaglyph" né "alphaglyph" (la stessa ricerca con un marchio noto dà oltre 1600 risultati, quindi funziona). Stesso giorno su WIPO Global Brand Database (78 milioni di marchi da 90 fonti): nessun risultato per "alfaglyph" né "alphaglyph"; la ricerca fonetica trova 39 nomi che suonano simili, nessuno vicino nel software (i più vicini sono ALFAGLIP, farmaci in classe 5; in classe 9/42 solo nomi lontani come ALPHACLAW). **Punto chiuso.** Pacchetto Android: **`app.alfaglyph`**, sullo stesso schema delle altre app dell'utente. Prima era stato scelto Alfabix, ritirato perché esiste ALFABIX LIMITED nel Regno Unito.
- **Repository**: GitHub, account personale dell'utente; il repository lo crea l'utente.
- **Play Store**: account sviluppatore personale dell'utente (quello degli altri progetti).
- **Gratuita**, licenza **GPLv3**.
- **Priorità**: prima la tastiera base per tutte le lingue ([lingue.md](lingue.md)), poi previsioni e correzione partendo da italiano e inglese.
- **Dizionari delle lingue** (16/12/2026, confermato il 17/12/2026: Play Asset Delivery a richiesta scartato perché richiede la libreria Play Core; fatto il 17/12/2026, vedi [architettura.md](architettura.md)): niente librerie Google (la consegna a richiesta del Play Store ne richiede una proprietaria) e niente app separate. Due strade insieme:
  - **risorse per lingua nel Play Store**: ogni dizionario completo sta tra le risorse della sua lingua, e il Play Store installa da solo quelli delle lingue del telefono (tutte quelle nell'elenco, non solo la principale). Per una lingua che non è tra quelle del telefono basta aggiungerla come lingua secondaria nelle impostazioni di Android; le impostazioni della tastiera portano lì. Da verificare con una prova vera sul Play Store: dopo quanto arriva il dizionario di una lingua aggiunta. Stima: 350-450 MB per 47 lingue complete, ma ognuno scarica solo le sue (10-12 MB per una lingua grande).
  - **pacchetti completi su GitHub** (nelle release del repository), da scaricare con il browser e importare nelle impostazioni come i temi: per F-Droid, per chi installa l'APK a mano e per le lingue che non si vogliono tra quelle del telefono. L'app resta senza permessi di rete. Il file importato viene controllato (intestazione, lingua, dimensione) come i temi.

## Aperte

### 1. Nome

Deve funzionare in tutte le lingue (corto, facile da pronunciare, niente giochi di parole solo italiani), essere libero sul Play Store, su GitHub e su F-Droid, e non toccare marchi altrui. Proposte:

Controllo del 15/12/2026: ricerca del nome nel Play Store (primi risultati) e sul web. Non esaustivo: mancano marchi registrati, F-Droid, GitHub.

| Nome | Idea | Play Store |
|---|---|---|
| **Kalamos** | il calamo (penna di canna) in greco, κάλαμος | libero (escono solo "Kalam", "Kalaam") |
| **Graphis** | lo stilo per scrivere sulle tavolette, in greco γραφίς; radice di "grafia" in tutte le lingue | libero |
| **Calamaio** | il contenitore dell'inchiostro; italiano, si pronuncia bene | libero |
| **Diteggio** | da "diteggiatura": come si muovono le dita sui tasti (pianoforte e tastiera) | libero |
| **Riserbo** | discrezione, tenere per sé: la privacy | libero; difficile da pronunciare fuori dall'Italia |
| **Alfabia** | da "alfabeto": tutti gli alfabeti | libero; anche F-Droid e GitHub liberi. **Ma** è un luogo di Maiorca (monti e Jardines de Alfabia) e in Spagna ci sono marchi registrati: "ALFABIA" in classe 42 (servizi informatici, dal 1995) e "JARDINES DE ALFABIA" in classe 9 (software, 2024-2025). Rischio basso ma non nullo (TMview, 15/12/2026) |
| **Atramento** | "inchiostro" in latino | libero; lungo |
| **Pugillar** | le tavolette di cera romane da tenere in mano | libero; suona strano |

#### Varianti di Alfabia e Graphis (15/12/2026)

Controllo: Play Store (ricerca del nome), F-Droid, GitHub (utente e repository), marchi registrati in TMview (ricerca "contiene", tutti gli uffici aderenti).

| Nome | Play Store | F-Droid | GitHub | Marchi |
|---|---|---|---|---|
| **Alfabea** | libero | libero | utente `alfabea` libero; repository solo con nomi simili (alfabeat, alfabeauty) | solo "ALFABEAT" (Polonia, consulenza aziendale): nessun conflitto |
| **Alfabix** | libero | libero | utente `alfabix` occupato, nessun repository | **nessuno** |
| Alfabo | libero | libero | utente occupato, molti "alfabot" | "ALFABO" marchio UE di LU-VE (macchinari, classi 7 e 11) e in Danimarca: non software, ma marchio UE identico |
| Graphea | libero | libero | utente occupato, progetto "GraphEA" | "GRAPHEA" francese scaduto (Hachette); poi solo nomi simili |
| Grafema | libero | libero | — | **scartato**: "GRAFEMA" registrato in Italia e Portogallo anche in classe 42 (servizi informatici); è anche una parola comune |
| Grafeo, Graphon | liberi | liberi | **occupati** da progetti software noti (GrafeoDB, langgenius/graphon) | — |
| Alfabeo, Alfabys, Graphia, Graphix | **occupati** (app con lo stesso nome) | | | |
| Alfabit, Alfabis, Alfabika, Alphabia, Grafis, Grafio, Graphiko, Alfagraph, Grafabia | liberi | non controllati | non controllati | non controllati |

Preferenza: **Alfabea** (la più vicina ad Alfabia, suona come un nome, utente GitHub libero) o **Alfabix** (nessun marchio, più "tecnico").

#### Altre varianti (15/12/2026, dopo il ritiro di Alfabix)

Controllo: Play Store, F-Droid, utente e repository GitHub, Companies House (Regno Unito), ricerca web. TMview ha bloccato le ricerche dopo troppe richieste: marchi controllati **solo per Alfabea**.

| Nome | Play Store | F-Droid | GitHub | Regno Unito | Web | Marchi |
|---|---|---|---|---|---|---|
| **Alfabea** | libero | libero | utente libero | nessuna società (solo "Alfa Beauty") | niente | solo "ALFABEAT" (Polonia, consulenza): ok |
| **Alfabira** | libero | libero | utente libero, nessun repository | nessuna | niente | da controllare |
| **Alfabeon** | libero | libero | utente libero, nessun repository | nessuna | niente | da controllare |
| **Alfabeli** | libero | libero | utente libero | nessuna | niente | da controllare |
| **Alfabeya** | libero | libero | utente libero | nessuna | non cercato | da controllare |
| **Alfabelo** | libero | libero | utente libero | nessuna | non cercato | da controllare |
| Alfavia | libero | libero | utente occupato | "ALF AVIATION" | — | — |
| Alfabina | **occupato** nel Play Store | | | | | |

**Correzione**: Alfabyx, Alfabiko, Alfabim, Alfabry, Alfabula, Alfabesa, Alfabelia, Alfabys erano stati segnati per errore come occupati: il controllo scambiava la frase "Nessun risultato relativo a …" per un'app. In realtà nel Play Store non hanno risultati.

#### Varianti più tecniche (15/12/2026)

Stessi controlli (Play Store, F-Droid, GitHub, Regno Unito, web). Marchi non controllati (TMview bloccato).

| Nome | Idea | Play Store | GitHub (utente) | Regno Unito | Web |
|---|---|---|---|---|---|
| **Alfaglyph** | alfabeto + glifo: tutte le scritture | nessun risultato | libero | nessuna | niente |
| **Alfakern** | "kern" come kerning (spaziatura delle lettere) e kernel (nucleo) | solo simili | libero | nessuna | niente |
| **Alfabeam** | alfabeto + raggio: veloce, luminoso | nessun risultato | libero | nessuna | niente |
| **Alfaboard** | alfabeto + keyboard | solo simili | libero | nessuna | niente |
| **Alfabyx** | variante di Alfabix | nessun risultato | libero | nessuna, ma simile ad ALFABIX LIMITED | niente |
| Alfakey, Alfakeys | | nessun risultato | **occupato**, progetti "AlfaKey" | nessuna | — |
| Alfatype | | solo simili | libero | nessuna | **AlfaType** è una fonderia di caratteri tipografici: scartato |
| Alfabyte | | solo simili | occupato | **ALFABYTE CONSULTING LIMITED**: scartato |
| Alfabytes, Alfakode, Alfeon | | | **occupati** | | |

Scartati: Alfabix (società nel Regno Unito), Tacet, Glifo, Calamo (esistono, segnalati dall'utente), Tessera (tastiera esistente), Clavis (tastiera esistente, ClaviRom), Stilo (marchio di interfoni), Litera (azienda di software), Verba (app di traduzione), e nel Play Store: Glossa, Koine, Segno, Runa, Sigillo, Sussurro, Velato, Pennino, Babelia, Inchiostro, Muta, Quieta, Silente, Sottovoce, Tacita.

Preferenza: **Kalamos** o **Graphis**. Per il nome scelto: ricerca dei marchi registrati (EUIPO e WIPO) e controllo su F-Droid e GitHub.

**Identificativo del pacchetto** (non si cambia più dopo la pubblicazione): proposta `io.github.<utente>.<nome>`, legato all'account GitHub e quindi sicuramente nostro, senza dover comprare un dominio. Alternativa: un dominio tuo, se ne hai uno da usare.

### 2. Approvare architettura e lingue

- [architettura.md](architettura.md) e [lingue.md](lingue.md), in particolare: solo Kotlin senza codice nativo all'inizio; minSdk 29 (Android 10); un modulo "strumenti" sul Mac; JUnit solo per i test (non entra nell'APK).
- Quali gruppi di scritture nella prima versione pubblicata. Proposta: latine, cirillico/greco/armeno/georgiano, destra a sinistra, coreano; poi le scritture indiane e del sud-est asiatico; cinese e giapponese come progetto a parte.

### 3. Fonti

Approvare [fonti.md](fonti.md): frequenze calcolate da noi su Wikipedia, liste ortografiche con licenza verificata lingua per lingua, dati distribuiti come file separati con licenza e attribuzioni proprie.

### 4. F-Droid

Pubblicare anche lì? È il pubblico più interessato a una tastiera senza rete, e senza dipendenze la build riproducibile è semplice. Proposta: sì, dopo il Play Store.

### Più avanti

- Priorità fra le idee di [innovazione.md](innovazione.md).
- Dettatura: modelli da 40-150 MB senza internet (APK grande, pacchetto separato o file importato a mano).
- Livello predefinito della correzione automatica: per ora prudente (16/12/2026), da confermare provandola.
