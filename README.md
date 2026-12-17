# Traduttore Simultaneo

App Android che ascolta dal microfono, **riconosce da sola la lingua** parlata tra due lingue scelte
(es. Italiano ⇄ English) e mostra/legge la traduzione quasi in tempo reale.

Usa **Azure AI Speech** (Speech Translation con rilevamento continuo della lingua) in streaming.

## Come funziona
1. Scegli Lingua A e Lingua B.
2. Premi **Avvia traduzione** e parla: l'app capisce se stai parlando A o B e traduce nell'altra.
3. Il testo parziale compare mentre parli, quello finale viene aggiunto al registro e (se attivo) letto ad alta voce.

## 1. Creare la risorsa Azure (una volta sola)
1. Account su <https://portal.azure.com> → *Crea una risorsa* → **Speech**.
2. Piano **Free F0** (ore mensili gratuite, controlla i limiti attuali) oppure Standard S0 a consumo.
3. Dopo la creazione: *Chiavi ed endpoint* → copia **Chiave 1** e la **Regione** (es. `westeurope`).

La chiave si inserisce nell'app (pulsante *Impostazioni Azure*) e resta solo sul telefono: **non è nel codice**,
quindi il repository può stare su GitHub senza problemi.

## 2. Ottenere l'APK con GitHub (senza installare nulla)
1. Carica tutto il contenuto di questa cartella in un repository GitHub (branch `main`).
2. Vai nella scheda **Actions** → workflow **Build APK** (parte da solo a ogni push, oppure *Run workflow*).
3. A fine build, in fondo alla pagina del run, trovi due **Artifacts**:
   - **Traduttore-COMPLETA-apk** (`app-full-debug.apk`): versione normale
   - **Traduttore-PROVA-30s-apk** (`app-trial-debug.apk`): versione di prova, **si chiude da sola dopo 30 secondi** dall'apertura (con conto alla rovescia in alto). Si installa accanto alla completa perché ha un identificativo diverso.
4. Scarica lo zip, estrai l'APK, copialo sul telefono e installalo (abilita *origini sconosciute*).

## 3. Oppure con Android Studio
*File → Open* sulla cartella, attendi la sincronizzazione Gradle, poi *Run* (o *Build → Build APK*).

## Limiti noti
- Serve connessione internet; il rilevamento funziona meglio con **solo due lingue** candidate.
- Mentre la voce di sintesi parla, l'app ignora il microfono per non tradurre la propria voce:
  con le **cuffie** il risultato è migliore.
- Lingue incluse: it, en, es, fr, de, pt, ro, ru, zh, ja, ar (si aggiungono in `MainActivity.kt`, lista `LANGS`).
- Build debug (firmata con chiave di debug), adatta all'uso personale.

## Pubblicazione su Google Play (file AAB firmato)
1. Crea la chiave di upload (una volta sola, **conservala e fanne copie**):
   `keytool -genkey -v -keystore upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload`
2. Convertila in testo: Linux/Mac `base64 -w0 upload.jks` — Windows PowerShell
   `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload.jks"))`
3. Su GitHub: *Settings → Secrets and variables → Actions → New repository secret*:
   `KEYSTORE_BASE64` (il testo sopra), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (es. `upload`), `KEY_PASSWORD`.
4. *Actions → Release AAB (Google Play) → Run workflow*, indicando un `versionCode` più alto a ogni caricamento.
5. Scarica `app-full-release.aab` dagli Artifacts e caricalo in Play Console (test chiuso → produzione).
   Attiva *Play App Signing* quando Play Console lo propone.

Il progetto punta ad Android 16 (`targetSdk 36`), come richiesto da Google Play per le nuove app.

## Protezione anti-copia (Play Integrity)
La versione **completa** controlla a ogni avvio, tramite Google Play Integrity, che l'app sia quella
pubblicata su Play (non modificata) e che l'account che la usa l'abbia davvero acquistata. Il controllo
vero avviene su un piccolo server, perché il token è cifrato e il telefono da solo non può leggerlo:
le istruzioni sono in `server/README.md`. Senza configurare `CLOUD_PROJECT_NUMBER` e
`INTEGRITY_VERIFY_URL` in `app/build.gradle.kts`, la versione completa non si avvia.
La versione di prova da 30 secondi non fa questo controllo.

**Per i tuoi test** il controllo è spento di default (`INTEGRITY_CHECK_ENABLED=false`), quindi la versione
completa si avvia subito, senza bisogno del server. Prima di pubblicare su Play, nel workflow GitHub
*Release AAB*, imposta la variabile d'ambiente `INTEGRITY_CHECK_ENABLED=true` (nel file
`.github/workflows/release-aab.yml`, dove ci sono già `KEYSTORE_FILE` e gli altri) per riaccenderlo.
