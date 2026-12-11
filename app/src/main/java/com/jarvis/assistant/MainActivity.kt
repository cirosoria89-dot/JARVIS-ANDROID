package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalTime

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        AppState.visible = true
    }

    override fun onStop() {
        AppState.visible = false
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF020711.toInt()
        window.navigationBarColor = 0xFF020711.toInt()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF00CFFF),
                    background = Color(0xFF020711),
                    surface = Color(0xFF0A1928)
                )
            ) {
                JarvisApp()
            }
        }
    }
}

data class Message(val text: String, val fromUser: Boolean)

private val NAME_REGEX = Regex(
    "J\\.\\s?A\\.\\s?R\\.\\s?V\\.\\s?I\\.\\s?S(?:\\.(?=,))?|JARVIS",
    RegexOption.IGNORE_CASE
)

private val NAME_INTRO = Regex(
    "^(?:hola )?(?:jarvis )?(?:me llamo|mi nombre es|llamame|soy|yo soy)\\s+(.+)$",
    RegexOption.IGNORE_CASE
)

private val NAME_CHANGE = Regex(
    "^(?:me llamo|mi nombre es|llamame)\\s+(.+)$",
    RegexOption.IGNORE_CASE
)

private val GREETINGS_ONLY = setOf(
    "hola", "hola jarvis", "jarvis", "buenas", "buen dia",
    "buenos dias", "buenas tardes", "buenas noches"
)

private fun cleanName(raw: String): String? {
    val words = raw.replace(Regex("[^\\p{L}' -]"), " ")
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }

    if (words.isEmpty() || words.size > 3) return null

    return words.joinToString(" ") { w ->
        w.lowercase().replaceFirstChar { it.uppercase() }
    }.take(30)
}

private fun parseName(text: String, firstRun: Boolean): String? {
    val t = text.replace(Regex("[,.;:!¡¿?]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    val match = (if (firstRun) NAME_INTRO else NAME_CHANGE).find(t)

    val candidate = when {
        match != null -> match.groupValues[1]
        firstRun -> t
        else -> return null
    }

    return cleanName(candidate)
}

private fun greeting(name: String): String {
    val hour = LocalTime.now().hour

    val hello = when (hour) {
        in 6..11 -> "Buenos días"
        in 12..19 -> "Buenas tardes"
        else -> "Buenas noches"
    }

    return if (name.isEmpty()) {
        "$hello. Soy J.A.R.V.I.S., su asistente personal. ¿Con quién tengo el honor de hablar?"
    } else {
        "$hello, $name. Todos los sistemas están en línea. ¿En qué puedo asistirle?"
    }
}

@Composable
fun JarvisApp() {
    var showIntro by rememberSaveable { mutableStateOf(true) }

    Crossfade(
        targetState = showIntro,
        animationSpec = tween(600),
        label = "intro"
    ) { intro ->
        if (intro) {
            IntroScreen(onFinish = { showIntro = false })
        } else {
            JarvisScreen()
        }
    }
}

@Composable
fun ChatBubble(message: Message) {
    val blue = Color(0xFF00CFFF)
    val user = message.fromUser

    val shape = RoundedCornerShape(
        topStart = 18.dp,
        topEnd = 18.dp,
        bottomStart = if (user) 18.dp else 4.dp,
        bottomEnd = if (user) 4.dp else 18.dp
    )

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (user) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .background(
                    if (user) Color(0xFF0B3A5C)
                    else Color(0xFF07121F),
                    shape
                )
                .border(
                    1.dp,
                    blue.copy(alpha = if (user) 0.6f else 0.3f),
                    shape
                )
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (!user) {
                Text(
                    text = "JARVIS",
                    color = blue.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    letterSpacing = 2.sp
                )
            }

            Text(
                text = message.text,
                color = if (user) Color.White else Color(0xFFBFEFFF),
                fontSize = 15.sp
            )
        }
    }
}

@Composable
fun DashboardPanel(
    title: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier
) {
    val blue = Color(0xFF00CFFF)

    Column(
        modifier = modifier
            .background(
                Color(0xFF0A1928),
                RoundedCornerShape(14.dp)
            )
            .border(
                1.dp,
                blue.copy(alpha = 0.30f),
                RoundedCornerShape(14.dp)
            )
            .padding(12.dp)
    ) {
        Text(
            title,
            color = blue,
            fontSize = 10.sp,
            letterSpacing = 1.5.sp
        )

        Spacer(Modifier.height(5.dp))

        Text(
            value,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            detail,
            color = Color(0xFF8BAFC2),
            fontSize = 10.sp
        )
    }
}

@Composable
fun JarvisScreen() {
    val blue = Color(0xFF00CFFF)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs = remember {
        context.getSharedPreferences("jarvis", Context.MODE_PRIVATE)
    }

    var userName by remember {
        mutableStateOf(prefs.getString("user_name", "") ?: "")
    }

    var active by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var thinking by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var voice by remember { mutableStateOf<VoiceManager?>(null) }
    var conversationMode by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var awakeUntil by remember { mutableStateOf(0L) }
    var restarts by remember { mutableStateOf(0) }
    var musicHold by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf(JarvisService.running) }

    val messages = remember {
        mutableStateListOf(Message(greeting(userName), false))
    }

    val listState = rememberLazyListState()

    fun reply(text: String) {
        messages.add(Message(text, false))
        voice?.speak(text.replace(NAME_REGEX, "Jarvis"))
    }

    val flow = remember { MessageFlow(context) }
    flow.reply = { text -> reply(text) }

    val messagePermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        flow.onPermissionsResult()
    }

    flow.requestPermissions = { perms ->
        messagePermissions.launch(perms)
    }

    var pendingCall by remember { mutableStateOf<String?>(null) }

    val callPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val command = pendingCall
        pendingCall = null

        if (command != null) {
            val answer = CommandProcessor.process(context, command)

            if (answer == CallHelper.NEEDS_PERMISSION) {
                reply("Sin esos permisos no puedo llamar a sus contactos.")
            } else {
                reply(answer)
            }
        }
    }

    // Prueba una orden con los comandos locales. Devuelve true si la resolvió.
    fun tryLocal(candidate: String): Boolean {
        if (flow.handle(candidate)) return true

        val local = CommandProcessor.process(context, candidate)

        if (local == CallHelper.NEEDS_PERMISSION) {
            pendingCall = candidate

            callPermissions.launch(
                arrayOf(
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                )
            )
            return true
        }

        if (local != CommandProcessor.UNKNOWN) {
            reply(local)
            return true
        }

        return false
    }

    val handle: (String) -> Unit = handle@{ raw ->
        val text = raw.trim()

        if (text.startsWith("clave ", ignoreCase = true)) {
            val key = text.substring(6).trim()

            if (key.startsWith("gsk_")) {
                prefs.edit().putString("groq_key", key).apply()
                messages.add(Message("Clave guardada en este teléfono.", false))
            } else {
                messages.add(
                    Message("Esa clave no parece válida. Debe empezar con gsk_.", false)
                )
            }
            return@handle
        }

        if (text.equals("borrar clave", ignoreCase = true)) {
            prefs.edit().remove("groq_key").apply()
            messages.add(Message("Clave borrada.", false))
            return@handle
        }

        messages.add(Message(text, true))

        if (userName.isEmpty()) {
            val simple = text
                .replace(Regex("[,.;:!¡¿?]"), "")
                .lowercase()
                .trim()

            val name = if (simple in GREETINGS_ONLY) {
                null
            } else {
                parseName(text, true)
            }

            if (name == null) {
                reply(
                    "Disculpe, necesito saber su nombre para poder asistirle. ¿Cómo debo llamarle?"
                )
            } else {
                prefs.edit().putString("user_name", name).apply()
                userName = name

                reply(
                    "Un placer, $name. Estoy a su servicio. " +
                        "Puede pedirme que abra una aplicación o consultarme lo que necesite."
                )
            }
            return@handle
        }

        if (text.equals("cambiar nombre", ignoreCase = true)) {
            prefs.edit().remove("user_name").apply()
            userName = ""
            reply("Por supuesto. ¿Cómo debo llamarle?")
            return@handle
        }

        val newName = parseName(text, false)

        if (newName != null) {
            prefs.edit().putString("user_name", newName).apply()
            userName = newName
            reply("Entendido. A partir de ahora me dirigiré a usted como $newName.")
            return@handle
        }

        if (tryLocal(text)) return@handle

        // Formas más naturales de pedir lo mismo ("poneme música", "podrías abrir...").
        val alternative = Understanding.rewrite(text)
        if (alternative != null && tryLocal(alternative)) return@handle

        val key = prefs.getString("groq_key", "") ?: ""

        if (key.isEmpty()) {
            reply(
                "Para conversar necesito su clave de Groq. " +
                    "Escriba: clave gsk_... con su clave."
            )
            return@handle
        }

        val history = messages.takeLast(10).map {
            (if (it.fromUser) "user" else "assistant") to it.text
        }

        thinking = true

        scope.launch {
            val answer = GroqClient.ask(key, history, userName)
            thinking = false

            // La IA tradujo la frase a una orden que Jarvis sabe ejecutar.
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

    val latestHandle by rememberUpdatedState(handle)

    // Qué hacer con lo que se escucha: en modo manos libres solo se obedece
    // si empieza con "Jarvis" (o si habla justo después de que Jarvis respondió).
    val onHeard: (String) -> Unit = heard@{ heardText ->
        restarts = 0

        if (!conversationMode) {
            latestHandle(heardText)
            return@heard
        }

        val now = System.currentTimeMillis()
        val wake = WakeWord.extract(heardText)

        if (wake == null && now > awakeUntil) {
            // Ruido o conversación ajena: se ignora y se sigue escuchando.
            voice?.continueListening()
            return@heard
        }

        val command = wake ?: heardText

        if (WakeWord.isStop(command)) {
            conversationMode = false
            voice?.stopConversation()
            reply("Escucha continua desactivada.")
            return@heard
        }

        if (command.isEmpty()) {
            reply("Dígame.")
            return@heard
        }

        latestHandle(command)
    }
    val latestHeard by rememberUpdatedState(onHeard)

    DisposableEffect(Unit) {
        val manager = VoiceManager(
            context = context,
            onListening = {
                listening = it
                if (it) restarts = 0
            },
            onResult = { latestHeard(it) },
            onError = { messages.add(Message(it, false)) },
            onSpeaking = {
                speaking = it
                if (!it) awakeUntil = System.currentTimeMillis() + 8000
            },
            onMusicHold = { musicHold = it }
        )

        voice = manager

        onDispose {
            manager.destroy()
            voice = null
        }
    }

    LaunchedEffect(voice) {
        if (voice != null) {
            delay(1500)
            voice?.speak(messages.first().text.replace(NAME_REGEX, "Jarvis"))
        }
    }

    fun startConversationMode() {
        if (JarvisService.running) {
            JarvisService.stop(context)
            background = false
        }
        conversationMode = true
        restarts = 0
        awakeUntil = 0L
        messages.add(
            Message(
                "Escucha continua activada. Diga \"Jarvis\" seguido de su orden. " +
                    "Para terminar diga \"Jarvis, deja de escuchar\".",
                false
            )
        )
        voice?.startConversation()
    }

    val conversationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startConversationMode()
        } else {
            messages.add(
                Message("Sin permiso de micrófono no puedo escucharle.", false)
            )
        }
    }

    fun toggleConversation() {
        if (conversationMode) {
            conversationMode = false
            musicHold = false
            voice?.stopConversation()
            messages.add(Message("Escucha continua desactivada.", false))
            return
        }

        val allowed = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (allowed) {
            startConversationMode()
        } else {
            conversationPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Mantiene al día el estado del servicio de segundo plano.
    LaunchedEffect(Unit) {
        while (true) {
            background = JarvisService.running
            delay(1500)
        }
    }

    fun startBackground() {
        if (conversationMode) {
            conversationMode = false
            musicHold = false
            voice?.stopConversation()
        }

        JarvisService.start(context)
        background = true
        messages.add(
            Message(
                "Escucha en segundo plano activada. Diga \"Jarvis\" seguido de su orden, " +
                    "incluso con la pantalla apagada. Para detenerla, use el botón Detener " +
                    "de la notificación o toque 2.º PLANO aquí.",
                false
            )
        )

        if (!prefs.getBoolean("background_setup", false)) {
            prefs.edit().putBoolean("background_setup", true).apply()
            messages.add(
                Message(
                    "Dos ajustes para que funcione bien. Primero, en la pantalla que se abre, " +
                        "active \"Permitir sobre otras apps\" para J.A.R.V.I.S.; sin eso no puedo " +
                        "abrir aplicaciones desde segundo plano. Segundo, en Ajustes, Aplicaciones, " +
                        "J.A.R.V.I.S., Ahorro de batería, elija \"Sin restricciones\" para que el " +
                        "sistema no me cierre.",
                    false
                )
            )
            if (!Settings.canDrawOverlays(context)) {
                try {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + context.packageName)
                        )
                    )
                } catch (e: Exception) {
                    // Si la pantalla no existe en este teléfono, se sigue igual.
                }
            }
        }
    }

    val backgroundPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val microphone = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (microphone) {
            startBackground()
        } else {
            messages.add(Message("Sin permiso de micrófono no puedo escucharle.", false))
        }
    }

    fun toggleBackground() {
        if (background) {
            JarvisService.stop(context)
            background = false
            messages.add(Message("Escucha en segundo plano desactivada.", false))
            return
        }

        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        val allGranted = needed.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

        if (allGranted) {
            startBackground()
        } else {
            backgroundPermissions.launch(needed.toTypedArray())
        }
    }

    // Red de seguridad: si la escucha se detiene sola, se reactiva.
    LaunchedEffect(conversationMode, listening, speaking, thinking, musicHold) {
        if (conversationMode && !listening && !speaking && !thinking && !musicHold) {
            delay(2500)
            restarts += 1
            if (restarts > 8) {
                conversationMode = false
                voice?.stopConversation()
                messages.add(
                    Message(
                        "Desactivé la escucha continua porque no logro mantener el micrófono.",
                        false
                    )
                )
            } else {
                voice?.continueListening()
            }
        }
    }

    // La pantalla no se apaga mientras escucha.
    val view = LocalView.current
    DisposableEffect(conversationMode) {
        view.keepScreenOn = conversationMode
        onDispose { view.keepScreenOn = false }
    }

    // Si la app sale de pantalla, la escucha continua se apaga (Android no permite el micrófono atrás).
    DisposableEffect(Unit) {
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && conversationMode) {
                conversationMode = false
                voice?.stopConversation()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }

    fun send() {
        val command = input.trim()
        if (command.isEmpty()) return

        input = ""
        handle(command)
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val status = when {
        thinking -> "PROCESANDO..."
        listening -> "ESCUCHANDO..."
        speaking -> "HABLANDO..."
        conversationMode && musicHold -> "MÚSICA SONANDO"
        conversationMode -> "MODO CONVERSACIÓN"
        else -> "SISTEMA EN LÍNEA"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF020711))
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {

        // CABECERA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    "J.A.R.V.I.S.",
                    color = blue,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp
                )

                Text(
                    "PERSONAL AI SYSTEM",
                    color = Color(0xFF648BA5),
                    fontSize = 9.sp,
                    letterSpacing = 2.sp
                )
            }

            Text(
                "● ONLINE",
                color = Color(0xFF36E6B0),
                fontSize = 11.sp,
                letterSpacing = 1.sp
            )
        }

        Spacer(Modifier.height(10.dp))

        // ESTADO DEL SISTEMA
        SystemStatusPanel()

        Spacer(Modifier.height(8.dp))

        // PANELES SUPERIORES
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DashboardPanel(
                "RECONOCIMIENTO",
                when {
                    listening -> "ESCUCHANDO"
                    speaking -> "HABLANDO"
                    conversationMode -> "CONVERSANDO"
                    else -> "EN ESPERA"
                },
                "Sistema de voz",
                Modifier.weight(1f)
            )

            DashboardPanel(
                "INTELIGENCIA",
                if (thinking) "PROCESANDO" else "DISPONIBLE",
                "Motor de respuestas",
                Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(4.dp))

        // NÚCLEO CENTRAL
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clickable { active = !active },
            contentAlignment = Alignment.Center
        ) {
            JarvisCore(active || listening || thinking)
        }

        Text(
            status,
            color = blue,
            fontSize = 11.sp,
            letterSpacing = 3.sp
        )

        Spacer(Modifier.height(12.dp))

        // CONSOLA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "CONSOLA DE COMUNICACIÓN",
                color = blue,
                fontSize = 10.sp,
                letterSpacing = 1.5.sp
            )

            val chipColor = if (background) Color(0xFF36E6B0) else Color(0xFF648BA5)

            Text(
                if (background) "🛰 2.º PLANO: ACTIVO" else "🛰 2.º PLANO: APAGADO",
                color = chipColor,
                fontSize = 10.sp,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .clickable { toggleBackground() }
                    .border(1.dp, chipColor.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        Spacer(Modifier.height(6.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { message ->
                ChatBubble(message)
            }
        }

        Spacer(Modifier.height(8.dp))

        // BOTÓN DEL MODO CONVERSACIÓN
        if (conversationMode && musicHold) {
            // Con música sonando no se escucha sola (pausaría la música): se toca para hablar.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        awakeUntil = System.currentTimeMillis() + 15000
                        voice?.listenOnce()
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF00A9D6),
                        contentColor = Color.White
                    )
                ) {
                    Text("🎤  HABLAR", letterSpacing = 1.sp)
                }

                Button(
                    onClick = { toggleConversation() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFB83232),
                        contentColor = Color.White
                    )
                ) {
                    Text("⏹  DETENER", letterSpacing = 1.sp)
                }
            }
        } else {
            Button(
                onClick = { toggleConversation() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (conversationMode) {
                        Color(0xFFB83232)
                    } else {
                        Color(0xFF00A9D6)
                    },
                    contentColor = Color.White
                )
            ) {
                Text(
                    if (conversationMode) {
                        "⏹  DETENER ESCUCHA"
                    } else {
                        "🎤  ACTIVAR MODO CONVERSACIÓN"
                    },
                    letterSpacing = 1.sp
                )
            }
        }

        Spacer(Modifier.height(7.dp))

        // CAMPO DE TEXTO
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text("Escriba un comando...")
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = blue,
                    focusedBorderColor = blue,
                    unfocusedBorderColor = blue.copy(alpha = 0.4f)
                ),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(
                    onSend = { send() }
                )
            )

            Spacer(Modifier.width(7.dp))

            Button(
                onClick = { send() },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF07547B)
                )
            ) {
                Text("Enviar")
            }
        }
    }
}
