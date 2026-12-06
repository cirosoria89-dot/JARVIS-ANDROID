package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF000000.toInt()

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF00CFFF))) {
                JarvisScreen()
            }
        }
    }
}

data class Message(val text: String, val fromUser: Boolean)

@Composable
fun JarvisScreen() {
    val blue = Color(0xFF00CFFF)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("jarvis", Context.MODE_PRIVATE) }

    var active by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var thinking by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    var voice by remember { mutableStateOf<VoiceManager?>(null) }
    val messages = remember {
        mutableStateListOf(Message("Sistema en línea. Escribí o tocá HABLAR.", false))
    }
    val listState = rememberLazyListState()

    fun reply(text: String) {
        messages.add(Message(text, false))
        voice?.speak(text)
    }

    val handle: (String) -> Unit = handle@{ raw ->
        val text = raw.trim()

        if (text.startsWith("clave ", ignoreCase = true)) {
            val key = text.substring(6).trim()
            if (key.startsWith("gsk_")) {
                prefs.edit().putString("groq_key", key).apply()
                messages.add(Message("Clave guardada en este teléfono.", false))
            } else {
                messages.add(Message("Esa clave no parece válida. Debe empezar con gsk_.", false))
            }
            return@handle
        }
        if (text.equals("borrar clave", ignoreCase = true)) {
            prefs.edit().remove("groq_key").apply()
            messages.add(Message("Clave borrada.", false))
            return@handle
        }

        messages.add(Message(text, true))
        val local = CommandProcessor.process(context, text)
        if (local != CommandProcessor.UNKNOWN) {
            reply(local)
            return@handle
        }

        val key = prefs.getString("groq_key", "") ?: ""
        if (key.isEmpty()) {
            reply("Para conversar necesito tu clave de Groq. Escribí: clave gsk_... con tu clave.")
            return@handle
        }

        val history = messages.takeLast(10).map {
            (if (it.fromUser) "user" else "assistant") to it.text
        }
        thinking = true
        scope.launch {
            val answer = GroqClient.ask(key, history)
            thinking = false
            reply(answer)
        }
    }
    val latestHandle by rememberUpdatedState(handle)

    DisposableEffect(Unit) {
        val manager = VoiceManager(
            context = context,
            onListening = { listening = it },
            onResult = { latestHandle(it) },
            onError = { messages.add(Message(it, false)) }
        )
        voice = manager
        onDispose {
            manager.destroy()
            voice = null
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            voice?.startListening()
        } else {
            messages.add(Message("Sin permiso de micrófono no puedo escucharte.", false))
        }
    }

    fun talk() {
        val allowed = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (allowed) voice?.startListening()
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun send() {
        val command = input.trim()
        if (command.isEmpty()) return
        input = ""
        handle(command)
    }

    LaunchedEffect(messages.size) {
        listState.animateScrollToItem(messages.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF02050B))
            .safeDrawingPadding()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("J.A.R.V.I.S.", color = blue, fontSize = 26.sp)
        Spacer(Modifier.height(8.dp))
        Box(Modifier.size(160.dp).clickable { active = !active }) {
            JarvisCore(active || listening || thinking)
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages) { message ->
                Text(
                    text = (if (message.fromUser) "Vos: " else "JARVIS: ") + message.text,
                    color = if (message.fromUser) Color.White else blue,
                    fontSize = 16.sp
                )
            }
        }

        if (thinking) {
            Text("JARVIS está pensando...", color = blue, fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { talk() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (listening) "ESCUCHANDO..." else "🎤 HABLAR")
        }
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ej.: abrí YouTube") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() })
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { send() }) {
                Text("Enviar")
            }
        }
    }
}
