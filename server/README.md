# Server di verifica Play Integrity

Una sola funzione: riceve il token dall'app, lo fa decifrare da Google (è Google stesso a dire se
l'app è genuina e se l'account l'ha acquistata), risponde sì o no. Nessun database, nessun dato salvato.

## 1. Prerequisiti su Google Cloud
1. Crea un progetto Google Cloud (o usa quello già collegato alla tua app in Play Console:
   *Play Console → Verifica app → Integrità app → Impostazioni API* mostra il **numero progetto Cloud**:
   va incollato in `app/build.gradle.kts`, campo `CLOUD_PROJECT_NUMBER`).
2. Nel progetto Cloud, abilita la **Play Integrity API**.
3. Crea un **account di servizio** con il ruolo minimo necessario e, in Play Console, collegalo come
   utente dell'app con il permesso "Visualizza informazioni sull'app" (serve per leggere i verdetti di integrità).

## 2. Distribuzione (consigliata: Google Cloud Run, piano a consumo)
```
cd server
npm install
gcloud run deploy traduttore-integrity-verify \
  --source . \
  --region europe-west1 \
  --allow-unauthenticated \
  --set-env-vars PACKAGE_NAME=it.digitek.traduttore
```
Il comando stampa l'URL pubblico (es. `https://traduttore-integrity-verify-xxxx.run.app`): va copiato in
`app/build.gradle.kts`, campo `INTEGRITY_VERIFY_URL`, aggiungendo in fondo `/verify`.

Con pochissime richieste al mese (un controllo per ogni avvio dell'app) il costo resta nel piano gratuito
di Cloud Run per la maggior parte degli usi reali; verifica comunque i prezzi aggiornati prima di contarci.

## 3. Prova in locale
```
npm start
curl -X POST http://localhost:8080/verify -H "Content-Type: application/json" \
     -d '{"token":"...","nonce":"..."}'
```
Un token vero si ottiene solo dall'app installata da Play (o da un test chiuso), quindi questa prova
in locale serve solo a controllare che la funzione si avvii senza errori.

## Limiti da sapere
- Se il server non risponde (rete assente, servizio fermo), l'app **non parte**: è una scelta voluta,
  per non lasciare scappatoie, ma significa che se il server va giù nessuno può usare l'app a pagamento.
  Cloud Run è pensato per restare sempre raggiungibile; se preferisci un comportamento più permissivo
  in caso di errore di rete, dimmelo e lo cambiamo.
- Play Integrity funziona solo su dispositivi con Google Play Services. Su telefoni senza i servizi Google
  (rari, ma esistono) l'app a pagamento non potrebbe avviarsi: è un limite dello strumento, non dell'app.
