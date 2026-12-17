# Alfaglyph

**Alfaglyph**: tastiera Android nostra, scritta da zero: niente fork di HeliBoard, AOSP LatinIME, FUTO o altre, per non ereditare debito tecnico altrui. Deve coprire le lingue di tutto il mondo; previsioni prima per italiano e inglese. Progetto **pubblico** su GitHub: https://github.com/baf93/Alfaglyph (remoto `origin`), licenza **GPLv3**, **gratuita**, sul Play Store con l'account sviluppatore personale dell'utente. Iniziato il 15/12/2026. Stato e ripresa del lavoro: [docs/stato.md](docs/stato.md) (tastiere per quasi tutte le scritture, previsioni per it/en/es, dizionari delle altre lingue in costruzione).

Decisioni, principi e stato sono in [docs/idea.md](docs/idea.md): leggilo prima di lavorare al progetto e aggiornalo quando cambia una decisione. Architettura in [docs/architettura.md](docs/architettura.md), supporto di tutte le lingue in [docs/lingue.md](docs/lingue.md), fonti e licenze in [docs/fonti.md](docs/fonti.md), idee per dopo in [docs/innovazione.md](docs/innovazione.md), decisioni aperte in [docs/decisioni.md](docs/decisioni.md).

Regole che non si discutono:
- **Nessun permesso INTERNET** (né altri permessi di rete) nel manifest. Mai.
- **Apprendimento solo locale**, mai dai campi password o con il flag "non registrare" (`IME_FLAG_NO_PERSONALIZED_LEARNING`, tipi di input password, campi numerici sensibili).
- **Dati aperti solo se la licenza lo permette davvero** (compatibile con GPLv3 e con la distribuzione sul Play Store) **e solo se servono**. Licenza verificata sulla fonte, annotata in `docs/fonti.md`. Niente testi protetti (sottotitoli tipo OpenSubtitles) né licenze "source available" (tipo quella di FUTO).
- Il progetto pubblico **non cita il progetto privato da cui nasce** né i dettagli dei telefoni dell'utente.

Pacchetto Android: `app.alfaglyph`. App in `app/`: servizio in `ime/`, vista disegnata a mano in `keyboard/`, formato e lettura delle disposizioni in `layout/` (file in `assets/layouts`, formato nel README lì), temi in `theme/` (file in `assets/themes`, formato nel README lì), impostazioni in `settings/`. Codice, commenti e formati dei file in inglese (progetto pubblico internazionale); documenti in `docs/` in italiano. Stile del codice: Kotlin, **nessuna dipendenza AndroidX** né librerie esterne nell'app. Compilazione: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew assembleDebug`. Gli strumenti che costruiscono i dizionari girano sul Mac e non finiscono nell'APK.

Telefoni per le prove: dettagli (seriali, ruoli) in `CLAUDE.local.md`, che non va nel repository pubblico.

Git: ramo `main`, remoto `origin` su GitHub. Commit e push solo quando l'utente lo chiede.

Lingua di lavoro con l'utente: italiano.
