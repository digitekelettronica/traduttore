'use strict';
/**
 * Funzione "verify": riceve { token, nonce } dall'app Android, chiede a Google Play
 * di decifrare il token Play Integrity e risponde { allowed: true|false, reason }.
 *
 * Nessun dato personale viene conservato qui: la funzione non ha memoria, controlla
 * solo il token ricevuto e risponde. Non serve un database.
 *
 * Variabili d'ambiente richieste:
 *   PACKAGE_NAME  es. it.digitek.traduttore
 * Credenziali: l'account di servizio del progetto Google Cloud collegato all'app
 * (vedi README server/, sezione "Distribuzione").
 */
const { google } = require('googleapis');
const functions = require('@google-cloud/functions-framework');

const PACKAGE_NAME = process.env.PACKAGE_NAME || 'it.digitek.traduttore';

async function playIntegrityClient() {
  const auth = new google.auth.GoogleAuth({
    scopes: ['https://www.googleapis.com/auth/playintegrity'],
  });
  return google.playintegrity({ version: 'v1', auth });
}

functions.http('verify', async (req, res) => {
  res.set('Access-Control-Allow-Origin', '*'); // l'app non è un sito web: non serve restringere il CORS
  if (req.method !== 'POST') {
    res.status(405).json({ allowed: false, reason: 'Metodo non consentito' });
    return;
  }

  const { token, nonce } = req.body || {};
  if (!token || typeof token !== 'string') {
    res.status(400).json({ allowed: false, reason: 'Token mancante' });
    return;
  }

  try {
    const client = await playIntegrityClient();
    const { data } = await client.v1.decodeIntegrityToken({
      packageName: PACKAGE_NAME,
      requestBody: { integrityToken: token },
    });

    const payload = data.tokenPayloadExternal || {};
    const appIntegrity = payload.appIntegrity || {};
    const accountDetails = payload.accountDetails || {};
    const requestDetails = payload.requestDetails || {};

    // 1) il nonce deve coincidere con quello generato dall'app in questa stessa richiesta
    if (nonce && requestDetails.requestHash && requestDetails.requestHash !== nonce) {
      res.status(200).json({ allowed: false, reason: 'Richiesta non corrispondente (possibile riuso di un token)' });
      return;
    }

    // 2) l'APK deve essere quello pubblicato su Play, non modificato
    if (appIntegrity.appRecognitionVerdict !== 'PLAY_RECOGNIZED') {
      res.status(200).json({ allowed: false, reason: 'App non riconosciuta da Google Play (possibile copia modificata)' });
      return;
    }

    // 3) l'account che la usa deve averla davvero acquistata su Play
    if (accountDetails.appLicensingVerdict !== 'LICENSED') {
      res.status(200).json({ allowed: false, reason: 'Nessuna licenza valida trovata per questo account Google Play' });
      return;
    }

    res.status(200).json({ allowed: true });
  } catch (err) {
    console.error('Errore verifica Play Integrity:', err);
    res.status(200).json({ allowed: false, reason: 'Errore del server durante la verifica' });
  }
});
