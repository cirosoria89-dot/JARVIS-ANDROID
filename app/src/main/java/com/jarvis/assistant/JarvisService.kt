package com.jarvis.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Locale

/** Indica si la pantalla de la app está visible (en segundo plano Android limita la ubicación). */
object AppState {
    @Volatile
    var visible = false
}

// Desde un servicio, abrir pantallas exige la bandera NEW_TASK: este envoltorio la agrega.
private class TaskContext(base: Context) : ContextWrapper(base) {
    override fun startActivity(intent: Intent?) {
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        super.startActivity(intent)
    }

    override fun startActivity(intent: Intent?, options: Bundle?) {
        intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        super.startActivity(intent, options)
    }
}

private val SPOKEN_NAME = Regex(
    "J\\.\\s?A\\.\\s?R\\.\\s?V\\.\\s?I\\.\\s?S(?:\\.(?=,))?|JARVIS",
    RegexOption.IGNORE_CASE
)

/**
 * Escucha "Jarvis" en segundo plano. Un motor sin internet (Vosk) vigila la palabra de
 * activación; al oírla, Jarvis ejecuta la orden y responde en voz alta.
 */
class JarvisService : Service() {

    companion object {
        @Volatile
        var running = false

        private const val ACTION_STOP = "com.jarvis.assistant.STOP"
        private const val CHANNEL_ID = "jarvis_listen"
        private const val NOTIFICATION_ID = 7
        private const val MODEL_FOLDER = "model-es"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, JarvisService::class.java)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, JarvisService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var started = false
    private var model: Model? = null
    private var vosk: Recognizer? = null
    private var speech: SpeechService? = null
    private var voskActive = false

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var afterSpeech: (() -> Unit)? = null

    private var google: SpeechRecognizer? = null
    private var googleActive = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var resumeMusic = false
    private var awaitingUntil = 0L
    private var lastHeard = ""
    private var statusLine = "Preparando el reconocimiento de voz..."

    private lateinit var audio: AudioManager
    private lateinit var flow: MessageFlow
    private lateinit var taskContext: Context

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()

        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        taskContext = TaskContext(this)

        flow = MessageFlow(taskContext)
        flow.reply = { text -> reply(text) }
        flow.requestPermissions = {
            reply(
                "Me faltan permisos para eso. " +
                    "Abra la aplicación y pídamelo una vez para concederlos."
            )
        }

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                if (engine != null) {
                    val language = engine.setLanguage(Locale("es", "ES"))
                    if (language >= TextToSpeech.LANG_AVAILABLE) {
                        engine.setPitch(0.82f)
                        engine.setSpeechRate(0.88f)
                        engine.setOnUtteranceProgressListener(
                            object : UtteranceProgressListener() {
                                override fun onStart(utteranceId: String?) {}

                                override fun onDone(utteranceId: String?) {
                                    handler.post { speechFinished() }
                                }

                                @Deprecated("Deprecated in Java")
                                override fun onError(utteranceId: String?) {
                                    handler.post { speechFinished() }
                                }
                            }
                        )
                        ttsReady = true
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        started = true

        createChannel()
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            started = false
            stopSelf()
            return START_NOT_STICKY
        }

        running = true

        val power = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:escucha").apply {
            setReferenceCounted(false)
            acquire()
        }

        loadModel()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        started = false
        handler.removeCallbacksAndMessages(null)
        stopVosk()
        try {
            model?.close()
        } catch (e: Exception) {
            // Nada que hacer.
        }
        model = null
        google?.destroy()
        google = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        try {
            wakeLock?.release()
        } catch (e: Exception) {
            // Nada que hacer.
        }
        wakeLock = null
        scope.cancel()
        super.onDestroy()
    }

    // ---------- Notificación ----------

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Escucha de Jarvis",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): android.app.Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            flags
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisService::class.java).setAction(ACTION_STOP),
            flags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("J.A.R.V.I.S. escuchando")
            .setContentText(statusLine)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusLine))
            .setContentIntent(open)
            .addAction(0, "Detener", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun updateStatus(text: String) {
        statusLine = text
        if (!running) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun idleStatus(): String =
        if (lastHeard.isEmpty()) {
            "Diga \"Jarvis\" seguido de su orden."
        } else {
            "Diga \"Jarvis\" seguido de su orden. Último audio: $lastHeard"
        }

    // ---------- Modelo de voz (Vosk) ----------

    private fun loadModel() {
        Thread {
            try {
                val dir = File(filesDir, MODEL_FOLDER)

                // Se comprueba que el modelo esté de verdad copiado (no solo una carpeta vacía).
                if (!File(dir, "am").isDirectory) {
                    handler.post { updateStatus("Preparando el modelo de voz (solo la primera vez)...") }
                    dir.deleteRecursively()
                    copyAssets(MODEL_FOLDER, dir)
                }
                if (!File(dir, "am").isDirectory) {
                    dir.deleteRecursively()
                    throw IOException("Este APK no trae el modelo de voz")
                }

                handler.post { updateStatus("Cargando el modelo de voz...") }
                val loaded = Model(dir.absolutePath)
                handler.post {
                    if (running) {
                        model = loaded
                        startVosk()
                    } else {
                        loaded.close()
                    }
                }
            } catch (e: Throwable) {
                val reason = (e.message ?: e.javaClass.simpleName).take(160)
                handler.post {
                    showError("No pude cargar el modelo de voz: $reason")
                    stopSelf()
                }
            }
        }.start()
    }

    // Aviso que queda visible aunque el servicio se cierre, para saber qué pasó.
    private fun showError(text: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("J.A.R.V.I.S. no pudo iniciar")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        manager.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun copyAssets(path: String, target: File) {
        val names = assets.list(path)
        if (names != null && names.isNotEmpty()) {
            target.mkdirs()
            for (name in names) {
                copyAssets("$path/$name", File(target, name))
            }
        } else {
            try {
                assets.open(path).use { input ->
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            } catch (e: IOException) {
                // Carpeta vacía: no hay nada que copiar.
                target.mkdirs()
            }
        }
    }

    private val voskListener = object : org.vosk.android.RecognitionListener {
        override fun onPartialResult(hypothesis: String?) {}

        override fun onResult(hypothesis: String?) {
            if (!voskActive || hypothesis == null) return
            val text = try {
                JSONObject(hypothesis).optString("text")
            } catch (e: Exception) {
                ""
            }
            if (text.isNotBlank()) heard(text)
        }

        override fun onFinalResult(hypothesis: String?) {}

        override fun onError(exception: Exception?) {
            if (!voskActive) return
            stopVosk()
            handler.postDelayed({ startVosk() }, 3000)
        }

        override fun onTimeout() {}
    }

    private fun startVosk() {
        if (!running || voskActive) return
        val loaded = model ?: return
        try {
            val recognizer = Recognizer(loaded, 16000.0f)
            val service = SpeechService(recognizer, 16000.0f)
            vosk = recognizer
            speech = service
            voskActive = true
            service.startListening(voskListener)
            updateStatus(idleStatus())
        } catch (e: Exception) {
            stopVosk()
            handler.postDelayed({ startVosk() }, 3000)
        }
    }

    private fun stopVosk() {
        voskActive = false
        try {
            speech?.stop()
            speech?.shutdown()
        } catch (e: Exception) {
            // Nada que hacer.
        }
        speech = null
        try {
            vosk?.close()
        } catch (e: Exception) {
            // Nada que hacer.
        }
        vosk = null
    }

    // ---------- Qué hacer con lo que se oyó ----------

    // Vosk a veces separa la palabra: "jar vis", "ya vis". Se prueba también pegada.
    private fun wakeCommand(text: String): String? {
        WakeWord.extract(text)?.let { return it }

        val words = text.trim().split(Regex("\\s+"))
        for (i in 0..1) {
            if (i + 1 < words.size && WakeWord.extract(words[i] + words[i + 1]) != null) {
                return words.drop(i + 2).joinToString(" ")
            }
        }
        return null
    }

    private fun heard(text: String) {
        lastHeard = text.take(60)

        var command = wakeCommand(text)
        if (command == null && System.currentTimeMillis() < awaitingUntil) {
            command = text
        }

        if (command == null) {
            updateStatus(idleStatus())
            return
        }

        awaitingUntil = 0L
        resumeMusic = audio.isMusicActive && !MusicState.userPaused
        stopVosk()

        if (WakeWord.isStop(command)) {
            say("Escucha en segundo plano desactivada.") { stopSelf() }
            return
        }

        if (command.isEmpty()) {
            say("Dígame.") { listenGoogle() }
            return
        }

        handleCommand(command)
    }

    private fun tryLocal(candidate: String): Boolean {
        if (flow.handle(candidate)) return true

        val local = CommandProcessor.process(taskContext, candidate)

        if (local == CallHelper.NEEDS_PERMISSION) {
            reply(
                "Necesito permiso para llamar. " +
                    "Abra la aplicación y pídame la llamada una vez."
            )
            return true
        }

        if (local != CommandProcessor.UNKNOWN) {
            reply(local)
            return true
        }

        return false
    }

    private fun handleCommand(text: String) {
        if (tryLocal(text)) return

        val alternative = Understanding.rewrite(text)
        if (alternative != null && tryLocal(alternative)) return

        val prefs = getSharedPreferences("jarvis", Context.MODE_PRIVATE)
        val key = prefs.getString("groq_key", "") ?: ""
        val name = prefs.getString("user_name", "") ?: ""

        if (key.isEmpty()) {
            reply("No entendí esa orden.")
            return
        }

        scope.launch {
            val answer = GroqClient.ask(key, listOf("user" to text), name)
            handler.post {
                if (answer.trimStart().startsWith("CMD:")) {
                    val command = answer.trimStart().removePrefix("CMD:").trim()
                    if (!tryLocal(command)) {
                        reply("Entendí su pedido, pero todavía no sé hacerlo.")
                    }
                } else {
                    reply(answer)
                }
            }
        }
    }

    // ---------- Voz de respuesta ----------

    private fun reply(text: String) {
        val needsAnswer = text.trimEnd().endsWith("?") ||
            text.contains("sí o no", ignoreCase = true) ||
            text.contains("Indíqueme", ignoreCase = true)

        say(text) {
            if (needsAnswer) listenGoogle() else finishCycle()
        }
    }

    private fun say(text: String, then: () -> Unit) {
        stopVosk()
        afterSpeech = then

        if (!ttsReady) {
            speechFinished()
            return
        }

        tts?.speak(
            text.replace(SPOKEN_NAME, "Jarvis"),
            TextToSpeech.QUEUE_FLUSH,
            null,
            "jarvis"
        )
    }

    private fun speechFinished() {
        val next = afterSpeech
        afterSpeech = null
        next?.invoke()
    }

    // ---------- Escucha puntual con el reconocedor de Google (más preciso) ----------

    private val googleTimeout = Runnable {
        if (googleActive) {
            google?.cancel()
            googleFinish(null)
        }
    }

    private fun listenGoogle() {
        if (!running) return

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            awaitingUntil = System.currentTimeMillis() + 6000
            finishCycle()
            return
        }

        stopVosk()
        googleActive = true

        val recognizer = google ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            google = it
        }

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                googleFinish(text)
            }

            override fun onError(error: Int) {
                googleFinish(null)
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }

        try {
            recognizer.startListening(intent)
            handler.postDelayed(googleTimeout, 12000)
        } catch (e: Exception) {
            googleFinish(null)
        }
    }

    private fun googleFinish(text: String?) {
        if (!googleActive) return
        googleActive = false
        handler.removeCallbacks(googleTimeout)

        if (text.isNullOrBlank()) {
            // Si Google no oyó nada, la próxima frase de Vosk se toma como orden.
            awaitingUntil = System.currentTimeMillis() + 5000
            finishCycle()
            return
        }

        val stripped = WakeWord.extract(text)
        handleCommand(if (stripped.isNullOrEmpty()) text else stripped)
    }

    // ---------- Volver a vigilar ----------

    private fun finishCycle() {
        if (!running) return

        handler.postDelayed({
            if (!running) return@postDelayed

            if (resumeMusic) {
                resumeMusic = false
                if (!MusicState.userPaused && !audio.isMusicActive) {
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
                    MusicState.requestedAt = System.currentTimeMillis()
                }
            }

            startVosk()
        }, 500)
    }
}
