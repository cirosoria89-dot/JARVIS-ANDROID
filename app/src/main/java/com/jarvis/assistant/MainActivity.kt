package com.jarvis.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
    var active by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    val messages = remember {
        mutableStateListOf(Message("Sistema en línea. Escribí un comando.", false))
    }
    val listState = rememberLazyListState()

    fun send() {
        val command = input.trim()
        if (command.isEmpty()) return
        messages.add(Message(command, true))
        input = ""
        messages.add(Message(CommandProcessor.process(context, command), false))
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
            JarvisCore(active)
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
