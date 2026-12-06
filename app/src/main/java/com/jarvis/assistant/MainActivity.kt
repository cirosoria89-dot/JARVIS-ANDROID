
package com.jarvis.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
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

        setContent {
            JarvisScreen()
        }
    }
}

@Composable
fun JarvisScreen() {
    val background = Color(0xFF050B16)
    val blue = Color(0xFF00CFFF)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "J.A.R.V.I.S.",
            color = blue,
            fontSize = 30.sp
        )

        Spacer(modifier = Modifier.height(50.dp))

        Box(
            modifier = Modifier
                .size(190.dp)
                .background(Color(0xFF092A45), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "J",
                color = blue,
                fontSize = 90.sp
            )
        }

        Spacer(modifier = Modifier.height(35.dp))

        Text(
            text = "SYSTEM ONLINE",
            color = blue,
            fontSize = 16.sp
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Esperando comandos...",
            color = Color.White,
            fontSize = 14.sp
        )

        Spacer(modifier = Modifier.height(40.dp))

        Button(
            onClick = { },
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF006B99)
            )
        ) {
            Text("ACTIVAR JARVIS")
        }
    }
}
