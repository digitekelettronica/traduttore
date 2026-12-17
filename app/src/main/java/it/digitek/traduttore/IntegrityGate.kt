package it.digitek.traduttore

import android.content.Context
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityManager.PrepareIntegrityTokenRequest
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenProvider
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Controllo anti-copia all'avvio, basato su Google Play Integrity:
 * 1) l'app chiede un token firmato a Google Play (prova che l'APK è quello originale, non modificato);
 * 2) il token viene mandato al nostro piccolo server (cartella /server), l'unico che può decifrarlo;
 * 3) il server dice se l'app è genuina E se l'account Google che la usa l'ha davvero acquistata.
 *
 * Il token non si può leggere né verificare sul telefono: senza un server non c'è nessuna verifica reale.
 */
object IntegrityGate {

    sealed class Verdict {
        object Allowed : Verdict()
        data class Denied(val reason: String) : Verdict()
    }

    suspend fun check(context: Context): Verdict {
        if (BuildConfig.CLOUD_PROJECT_NUMBER == 0L || BuildConfig.INTEGRITY_VERIFY_URL.contains("TUA-FUNZIONE")) {
            return Verdict.Denied("App non configurata (Play Integrity): manca il numero progetto Cloud o l'URL del server")
        }
        return try {
            val provider = prepareProvider(context)
            val nonce = Base64UrlNoPad.encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
            val token = requestToken(provider, nonce)
            verifyOnServer(token, nonce)
        } catch (e: Exception) {
            Verdict.Denied("Verifica non riuscita (${e.message ?: e::class.simpleName})")
        }
    }

    private suspend fun prepareProvider(context: Context): StandardIntegrityTokenProvider =
        suspendCancellableCoroutine { cont ->
            val manager = IntegrityManagerFactory.createStandard(context)
            manager.prepareIntegrityToken(
                PrepareIntegrityTokenRequest.builder()
                    .setCloudProjectNumber(BuildConfig.CLOUD_PROJECT_NUMBER)
                    .build()
            ).addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }

    private suspend fun requestToken(provider: StandardIntegrityTokenProvider, nonce: String): String =
        suspendCancellableCoroutine { cont ->
            provider.request(
                StandardIntegrityTokenRequest.builder().setRequestHash(nonce).build()
            ).addOnSuccessListener { cont.resume(it.token()) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }

    /** POST { token, nonce } al server; risposta attesa: { "allowed": true|false, "reason": "..." }. */
    private fun verifyOnServer(token: String, nonce: String): Verdict {
        val url = URL(BuildConfig.INTEGRITY_VERIFY_URL)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 15000
            setRequestProperty("Content-Type", "application/json")
        }
        conn.outputStream.use {
            it.write(JSONObject().put("token", token).put("nonce", nonce).toString().toByteArray())
        }
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        if (code !in 200..299) return Verdict.Denied("Server non raggiungibile (HTTP $code)")
        val json = JSONObject(body)
        return if (json.optBoolean("allowed", false)) Verdict.Allowed
        else Verdict.Denied(json.optString("reason", "Licenza non valida"))
    }
}

private object Base64UrlNoPad {
    fun encode(bytes: ByteArray): String =
        android.util.Base64.encodeToString(
            bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
        )
}
