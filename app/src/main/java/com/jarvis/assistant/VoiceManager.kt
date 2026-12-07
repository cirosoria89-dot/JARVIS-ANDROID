
package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class VoiceManager(
    private val context: Context,
    private val onListening: (Boolean) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit = {}
) {
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var conversationMode = false

    private val handler = Handler(Looper.getMainLooper())

    private val retryListening = Runnable {
        if (conversationMode) {
            startListeningInternal()
        }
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
                    }
                }
            }
        }

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    handler.post {
                        onSpeaking(true)
                    }
                }

                override fun onDone(utteranceId: String?) {
                    handler.post {
                        onSpeaking(false)

                        if (conversationMode) {
                            handler.postDelayed(retryListening, 500)
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    handler.post {
                        onSpeaking(false)

                        if (conversationMode) {
                            handler.postDelayed(retryListening, 700)
                        }
                    }
                }

                override fun onError(
                    utteranceId: String?,
                    errorCode: Int
                ) {
                    handler.post {
                        onSpeaking(false)

                        if (conversationMode) {
                            handler.postDelayed(retryListening, 700)
                        }
                    }
                }
            }
        )
    }

    fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(
                text,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "jarvis"
            )
        } else if (conversationMode) {
            handler.postDelayed(retryListening, 1000)
        }
    }

    // Modo de voz de una sola intervención
    fun startListening() {
        conversationMode = false
        handler.removeCallbacks(retryListening)
        startListeningInternal()
    }

    // Activa la conversación continua
    fun startConversation() {
        conversationMode = true
        handler.removeCallbacks(retryListening)
        startListeningInternal()
    }

    // Desactiva la conversación continua
    fun stopConversation() {
        conversationMode = false
        handler.removeCallbacks(retryListening)

        recognizer?.cancel()
        tts?.stop()

        onListening(false)
        onSpeaking(false)
    }

    private fun startListeningInternal() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            conversationMode = false
            onError("Este teléfono no tiene reconocimiento de voz disponible.")
            return
        }

        tts?.stop()
        onSpeaking(false)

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
        }

        recognizer?.startListening(intent)
    }

    fun destroy() {
        conversationMode = false
        handler.removeCallbacksAndMessages(null)

        recognizer?.destroy()
        recognizer = null

        tts?.stop()
        tts?.shutdown()
        tts = null

        onListening(false)
        onSpeaking(false)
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

            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()

            if (text.isNullOrBlank()) {
                onError("No te escuché bien.")

                if (conversationMode) {
                    handler.postDelayed(retryListening, 700)
                }
            } else {
                onResult(text)
            }
        }

        override fun onError(error: Int) {
            onListening(false)

            if (
                conversationMode &&
                (
                    error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                )
            ) {
                handler.postDelayed(retryListening, 700)
                return
            }

            conversationMode = false

            onError(
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "No te escuché. Probá de nuevo."

                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Necesito internet para reconocer la voz."

                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                        "Falta el permiso del micrófono."

                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        "El micrófono está ocupado."

                    else -> "Error de voz (código $error)."
                }
            )
        }
    }
}
