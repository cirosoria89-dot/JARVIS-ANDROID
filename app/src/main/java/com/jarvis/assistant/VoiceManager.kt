package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import java.util.Locale

class VoiceManager(
    private val context: Context,
    private val onListening: (Boolean) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit = {},
    private val onMusicHold: (Boolean) -> Unit = {}
) {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var conversationMode = false
    private var resumeMusic = false

    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val handler = Handler(Looper.getMainLooper())

    private val listenAgain = Runnable { tryListen() }

    // Escuchar le quita el audio a la música y la pausa. Por eso, mientras suena
    // música, no se escucha sola: hay que tocar el botón para hablarle.
    private fun musicBlocks(): Boolean =
        audio.isMusicActive ||
            System.currentTimeMillis() - MusicState.requestedAt < 4000

    private fun tryListen() {
        if (!conversationMode) return

        if (resumeMusic) {
            resumeMusic = false
            if (!MusicState.userPaused && !audio.isMusicActive) {
                sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                MusicState.requestedAt = System.currentTimeMillis()
            }
        }

        if (musicBlocks()) {
            onMusicHold(true)
            handler.removeCallbacks(listenAgain)
            handler.postDelayed(listenAgain, 1500)
            return
        }

        onMusicHold(false)
        startListeningInternal()
    }

    private fun sendMediaKey(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** Escucha una sola orden aunque suene música, y después la reanuda. */
    fun listenOnce() {
        handler.removeCallbacks(listenAgain)
        // Si suena música, es que el usuario la quiere: se la reanuda después.
        if (audio.isMusicActive) MusicState.userPaused = false
        resumeMusic = audio.isMusicActive
        onMusicHold(false)
        recognizer?.cancel()
        startListeningInternal()
    }

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts

                if (engine != null) {
                    val language = engine.setLanguage(Locale("es", "ES"))

                    if (language >= TextToSpeech.LANG_AVAILABLE) {
                        engine.setPitch(0.82f)
                        engine.setSpeechRate(0.88f)
                        ttsReady = true

                        engine.setOnUtteranceProgressListener(
                            object : UtteranceProgressListener() {
                                override fun onStart(id: String?) {
                                    onSpeaking(true)
                                }

                                override fun onDone(id: String?) {
                                    handler.post {
                                        onSpeaking(false)
                                        scheduleListening(400)
                                    }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(id: String?) {
                                    handler.post {
                                        onSpeaking(false)
                                        scheduleListening(1000)
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    fun speak(text: String) {
        if (!ttsReady) return

        handler.removeCallbacks(listenAgain)
        // Mientras habla no escucha, para no oírse a sí mismo.
        recognizer?.cancel()
        onListening(false)
        onSpeaking(true)

        tts?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "jarvis"
        )
    }

    fun startConversation() {
        conversationMode = true
        startListening()
    }

    fun stopConversation() {
        conversationMode = false
        resumeMusic = false
        handler.removeCallbacks(listenAgain)
        recognizer?.cancel()
        onListening(false)
        onSpeaking(false)
        onMusicHold(false)
    }

    fun continueListening() {
        scheduleListening(400)
    }

    fun startListening() {
        handler.removeCallbacks(listenAgain)

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Este teléfono no tiene reconocimiento de voz disponible.")
            conversationMode = false
            return
        }

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
            }
        }

        if (conversationMode) {
            tryListen()
        } else {
            startListeningInternal()
        }
    }

    private fun startListeningInternal() {
        if (!conversationMode && recognizer == null) return

        if (!SpeechRecognizer.isRecognitionAvailable(context)) return

        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                setRecognitionListener(listener)
            }
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }

        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleListening(1200)
        }
    }

    private fun scheduleListening(delay: Long) {
        handler.removeCallbacks(listenAgain)

        if (conversationMode) {
            handler.postDelayed(listenAgain, delay)
        }
    }

    fun destroy() {
        conversationMode = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            onListening(true)
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            onListening(false)
        }

        override fun onPartialResults(partialResults: Bundle?) {}

        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onResults(results: Bundle?) {
            onListening(false)

            // Entre las alternativas se prefiere la que contiene "Jarvis".
            val options = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val text = options?.firstOrNull { WakeWord.extract(it) != null }
                ?: options?.firstOrNull()

            if (text.isNullOrBlank()) {
                scheduleListening(500)
            } else {
                onResult(text)
            }
        }

        override fun onError(error: Int) {
            onListening(false)

            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    scheduleListening(500)
                }

                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> {
                    scheduleListening(1000)
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    conversationMode = false
                    onError("Falta el permiso del micrófono.")
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    onError("Necesito internet para reconocer la voz.")
                    scheduleListening(2000)
                }

                else -> {
                    onError("Error de voz (código $error).")
                    scheduleListening(1500)
                }
            }
        }
    }
}
