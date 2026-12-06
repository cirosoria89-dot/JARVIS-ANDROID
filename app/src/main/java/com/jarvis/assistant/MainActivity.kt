package com.jarvis.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF000000.toInt()

        setContent {
            JarvisScreen()
        }
    }
}

@Composable
fun JarvisScreen() {
    val blue = Color(0xFF00CFFF)
    var active by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF02050B))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("J.A.R.V.I.S.", color = blue, fontSize = 30.sp)
        Spacer(Modifier.height(40.dp))
        JarvisCore(active)
        Spacer(Modifier.height(30.dp))
        Text(if (active) "MODO ACTIVO" else "SYSTEM ONLINE", color = blue, fontSize = 16.sp)
        Spacer(Modifier.height(12.dp))
        Text("Esperando comandos...", color = Color.White, fontSize = 14.sp)
        Spacer(Modifier.height(36.dp))
        Button(
            onClick = { active = !active },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF006B99))
        ) {
            Text(if (active) "DESACTIVAR" else "ACTIVAR JARVIS")
        }
    }
}
