package com.jarvis.assistant

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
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

    val prefs = rem
