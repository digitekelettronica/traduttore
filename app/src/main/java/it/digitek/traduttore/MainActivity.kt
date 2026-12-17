package it.digitek.traduttore

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.launch
import com.microsoft.cognitiveservices.speech.AutoDetectSourceLanguageConfig
import com.microsoft.cognitiveservices.speech.AutoDetectSourceLanguageResult
import com.microsoft.cognitiveservices.speech.PropertyId
import com.microsoft.cognitiveservices.speech.ResultReason
import com.microsoft.cognitiveservices.speech.audio.AudioConfig
import com.microsoft.cognitiveservices.speech.translation.SpeechTranslationConfig
import com.microsoft.cognitiveservices.speech.translation.TranslationRecognitionResult
import com.microsoft.cognitiveservices.speech.translation.TranslationRecognizer
import it.digitek.traduttore.databinding.ActivityMainBinding
import java.net.URI
import java.util.Locale
import java.util.concurrent.Executors

/** Lingua supportata: nome, locale per il riconoscimento, codice per la traduzione, locale TTS. */
data class Lang(val name: String, val locale: String, val code: String, val tts: Locale)

private val LANGS = listOf(
    Lang("Italiano", "it-IT", "it", Locale.ITALIAN),
    Lang("English", "en-US", "en", Locale.US),
    Lang("Español", "es-ES", "es", Locale("es", "ES")),
    Lang("Français", "fr-FR", "fr", Locale.FRANCE),
    Lang("Deutsch", "de-DE", "de", Locale.GERMANY),
    Lang("Português", "pt-PT", "pt", Locale("pt", "PT")),
    Lang("Română", "ro-RO", "ro", Locale("ro", "RO")),
    Lang("Русский", "ru-RU", "ru", Locale("ru", "RU")),
    Lang("中文", "zh-CN", "zh-Hans", Locale.SIMPLIFIED_CHINESE),
    Lang("日本語", "ja-JP", "ja", Locale.JAPAN),
    Lang("العربية", "ar-SA", "ar", Locale("ar", "SA")),
)

private class Session(
    val recognizer: TranslationRecognizer,
    val config: SpeechTranslationConfig,
    val autoDetect: AutoDetectSourceLanguageConfig,
    val audio: AudioConfig,
) {
    fun close() {
        recognizer.close()
        autoDetect.close()
        audio.close()
        config.close()
    }
}

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val prefs by lazy { getSharedPreferences("azure", Context.MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()

    private var session: Session? = null
    private var listening = false
    private var trialTimer: CountDownTimer? = null

    private lateinit var tts: TextToSpeech
    private var ttsReady = false

    /** true mentre il TTS parla: i risultati vengono ignorati per evitare il ciclo altoparlante -> microfono. */
    @Volatile
    private var speaking = false

    private val micPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startListening() else toast("Serve il permesso del microfono")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Versione completa: controllo anti-copia Play Integrity, solo se acceso (vedi INTEGRITY_CHECK_ENABLED).
        // Spento di default per poter testare l'app senza aver ancora pubblicato su Play.
        if (BuildConfig.TRIAL_SECONDS == 0 && BuildConfig.INTEGRITY_CHECK_ENABLED) checkIntegrityOrBlock()

        // Con targetSdk 35+ l'app disegna sotto le barre di sistema: aggiungiamo noi i margini.
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val p = (16 * resources.displayMetrics.density).toInt()
            v.setPadding(p + bars.left, p + bars.top, p + bars.right, p + bars.bottom)
            insets
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val names = LANGS.map { it.name }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        binding.spinnerA.adapter = adapter
        binding.spinnerB.adapter = adapter
        binding.spinnerA.setSelection(prefs.getInt("langA", 0))
        binding.spinnerB.setSelection(prefs.getInt("langB", 1))

        tts = TextToSpeech(this) { status -> ttsReady = status == TextToSpeech.SUCCESS }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                speaking = true
            }

            override fun onDone(utteranceId: String?) = releaseSpeaking()

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = releaseSpeaking()
        })

        binding.btnStart.setOnClickListener {
            if (listening) {
                stopListening()
            } else if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED
            ) {
                startListening()
            } else {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        if (BuildConfig.TRIAL_SECONDS > 0) startTrialTimer(BuildConfig.TRIAL_SECONDS)

        binding.btnSettings.setOnClickListener { showSettings() }
        binding.btnClear.setOnClickListener {
            binding.txtLog.text = ""
            binding.txtPartial.text = ""
        }
    }

    // ---------------------------------------------------------------- versione di prova

    private fun startTrialTimer(seconds: Int) {
        binding.txtTrial.visibility = View.VISIBLE
        trialTimer = object : CountDownTimer(seconds * 1000L, 1000L) {
            override fun onTick(msLeft: Long) {
                binding.txtTrial.text = "Versione di prova: l'app si chiude tra ${(msLeft + 999) / 1000} s"
            }

            override fun onFinish() {
                if (listening) stopListening()
                finishAndRemoveTask()
            }
        }.start()
    }

    // ---------------------------------------------------------------- Play Integrity (anti-copia)

    private fun checkIntegrityOrBlock() {
        binding.btnStart.isEnabled = false
        binding.txtPartial.text = "Verifica dell'app in corso…"
        lifecycleScope.launch {
            when (val v = IntegrityGate.check(this@MainActivity)) {
                is IntegrityGate.Verdict.Allowed -> {
                    binding.btnStart.isEnabled = true
                    binding.txtPartial.text = ""
                }
                is IntegrityGate.Verdict.Denied -> {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Impossibile continuare")
                        .setMessage(v.reason + "\n\nScarica l'app da Google Play per usarla.")
                        .setCancelable(false)
                        .setPositiveButton("Chiudi") { _, _ -> finishAndRemoveTask() }
                        .show()
                }
            }
        }
    }

    // ---------------------------------------------------------------- impostazioni

    private fun showSettings() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }
        val key = EditText(this).apply {
            hint = getString(R.string.key_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        val region = EditText(this).apply {
            hint = getString(R.string.region_hint)
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString("region", ""))
        }
        box.addView(key)
        box.addView(region)
        AlertDialog.Builder(this)
            .setTitle(R.string.settings)
            .setView(box)
            .setPositiveButton(R.string.save) { _, _ ->
                prefs.edit()
                    .putString("key", key.text.toString().trim())
                    .putString("region", region.text.toString().trim().lowercase(Locale.ROOT))
                    .apply()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---------------------------------------------------------------- riconoscimento

    private fun startListening() {
        val key = prefs.getString("key", "").orEmpty()
        val region = prefs.getString("region", "").orEmpty()
        if (key.isBlank() || region.isBlank()) {
            toast("Inserisci chiave e regione Azure")
            showSettings()
            return
        }
        val ia = binding.spinnerA.selectedItemPosition
        val ib = binding.spinnerB.selectedItemPosition
        if (ia == ib) {
            toast("Scegli due lingue diverse")
            return
        }
        prefs.edit().putInt("langA", ia).putInt("langB", ib).apply()
        val a = LANGS[ia]
        val b = LANGS[ib]

        setListeningUi(true)
        binding.txtPartial.text = "Connessione…"

        executor.execute {
            try {
                // L'endpoint v2 serve per il rilevamento continuo della lingua in traduzione.
                val endpoint = URI("wss://$region.stt.speech.microsoft.com/speech/universal/v2")
                val cfg = SpeechTranslationConfig.fromEndpoint(endpoint, key)
                cfg.addTargetLanguage(a.code)
                cfg.addTargetLanguage(b.code)
                cfg.setProperty(PropertyId.SpeechServiceConnection_LanguageIdMode, "Continuous")

                val auto = AutoDetectSourceLanguageConfig.fromLanguages(listOf(a.locale, b.locale))
                val audio = AudioConfig.fromDefaultMicrophoneInput()
                val rec = TranslationRecognizer(cfg, auto, audio)
                val s = Session(rec, cfg, auto, audio)

                rec.recognizing.addEventListener { _, e -> handleResult(e.result, a, b, false) }
                rec.recognized.addEventListener { _, e -> handleResult(e.result, a, b, true) }
                rec.canceled.addEventListener { _, e ->
                    if (e.reason == com.microsoft.cognitiveservices.speech.CancellationReason.Error) {
                        ui.post {
                            toast("Errore: ${e.errorDetails}")
                            stopListening()
                        }
                    }
                }

                session = s
                rec.startContinuousRecognitionAsync().get()
                ui.post { binding.txtPartial.text = "In ascolto…" }
            } catch (ex: Exception) {
                ui.post {
                    toast("Impossibile avviare: ${ex.message}")
                    stopListening()
                }
            }
        }
    }

    private fun stopListening() {
        val s = session
        session = null
        setListeningUi(false)
        binding.txtPartial.text = ""
        executor.execute {
            try {
                s?.recognizer?.stopContinuousRecognitionAsync()?.get()
            } catch (_: Exception) {
            }
            try {
                s?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun handleResult(r: TranslationRecognitionResult, a: Lang, b: Lang, final: Boolean) {
        val reasonOk = if (final) r.reason == ResultReason.TranslatedSpeech
        else r.reason == ResultReason.TranslatingSpeech
        if (!reasonOk || speaking) return
        val original = r.text.orEmpty()
        if (original.isBlank()) return

        val detected = try {
            AutoDetectSourceLanguageResult.fromResult(r).language.orEmpty()
        } catch (_: Exception) {
            ""
        }
        val src = LANGS.firstOrNull { it.locale.equals(detected, true) }
            ?: LANGS.firstOrNull { detected.isNotEmpty() && detected.startsWith(it.locale.substringBefore('-'), true) }
        val tgt = when (src) {
            a -> b
            b -> a
            else -> null
        }
        val translated = tgt?.let { r.translations[it.code] }.orEmpty()

        ui.post {
            binding.txtDetected.text = "Lingua rilevata: ${src?.name ?: detected.ifEmpty { "—" }}"
            if (!final) {
                binding.txtPartial.text = if (translated.isNotEmpty()) "$original\n➜ $translated" else original
            } else {
                binding.txtPartial.text = ""
                val sb = StringBuilder()
                sb.append("🎤 [").append(src?.name ?: "?").append("] ").append(original).append('\n')
                if (tgt != null && translated.isNotEmpty()) {
                    sb.append("➜ [").append(tgt.name).append("] ").append(translated).append('\n')
                }
                sb.append('\n')
                binding.txtLog.append(sb)
                binding.scroll.post { binding.scroll.fullScroll(View.FOCUS_DOWN) }
                if (tgt != null && translated.isNotEmpty()) speak(translated, tgt.tts)
            }
        }
    }

    // ---------------------------------------------------------------- voce

    private fun speak(text: String, locale: Locale) {
        if (!ttsReady || !binding.switchVoice.isChecked) return
        tts.language = locale
        speaking = true
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, "u${System.nanoTime()}")
    }

    private fun releaseSpeaking() {
        // piccola pausa dopo la fine della voce, così l'eco non viene riconosciuta
        ui.postDelayed({ if (!tts.isSpeaking) speaking = false }, 700)
    }

    // ---------------------------------------------------------------- UI / ciclo di vita

    private fun setListeningUi(on: Boolean) {
        listening = on
        binding.btnStart.setText(if (on) R.string.stop else R.string.start)
        binding.spinnerA.isEnabled = !on
        binding.spinnerB.isEnabled = !on
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        if (listening) stopListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        trialTimer?.cancel()
        if (::tts.isInitialized) tts.shutdown()
        executor.shutdown()
    }
}
