
package com.jarvis.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Composable
fun SystemStatusPanel() {
    val context = LocalContext.current

    var time by remember { mutableStateOf(currentSystemTime()) }
    var battery by remember { mutableIntStateOf(0) }
    var charging by remember { mutableStateOf(false) }
    var network by remember { mutableStateOf("CONSULTANDO") }

    LaunchedEffect(Unit) {
        while (true) {
            time = currentSystemTime()
            delay(1000)
        }
    }

    DisposableEffect(context) {
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent == null) return

                val level = intent.getIntExtra(
                    BatteryManager.EXTRA_LEVEL, -1
                )
                val scale = intent.getIntExtra(
                    BatteryManager.EXTRA_SCALE, -1
                )
                val status = intent.getIntExtra(
                    BatteryManager.EXTRA_STATUS, -1
                )

                if (level >= 0 && scale > 0) {
                    battery = level * 100 / scale
                }

                charging =
                    status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        }

        val initialBattery = ContextCompat.registerReceiver(
            context,
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        batteryReceiver.onReceive(context, initialBattery)

        val connectivity = context.getSystemService(
            Context.CONNECTIVITY_SERVICE
        ) as ConnectivityManager

        fun updateNetwork() {
            val active = connectivity.activeNetwork
            val capabilities =
                connectivity.getNetworkCapabilities(active)

            network = when {
                active == null || capabilities == null ->
                    "SIN CONEXIÓN"

                capabilities.hasTransport(
                    NetworkCapabilities.TRANSPORT_WIFI
                ) -> "WI-FI"

                capabilities.hasTransport(
                    NetworkCapabilities.TRANSPORT_CELLULAR
                ) -> "DATOS MÓVILES"

                else -> "CONECTADO"
            }
        }

        val networkCallback =
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    updateNetwork()
                }

                override fun onLost(network: Network) {
                    updateNetwork()
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities
                ) {
                    updateNetwork()
                }
            }

        connectivity.registerDefaultNetworkCallback(networkCallback)
        updateNetwork()

        onDispose {
            context.unregisterReceiver(batteryReceiver)
            connectivity.unregisterNetworkCallback(networkCallback)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SystemInfoCard(
            "HORA",
            time,
            "HORA LOCAL",
            Modifier.weight(1f)
        )

        SystemInfoCard(
            "BATERÍA",
            "$battery%",
            if (charging) "CARGANDO" else "EN BATERÍA",
            Modifier.weight(1f)
        )

        SystemInfoCard(
            "RED",
            network,
            "CONECTIVIDAD",
            Modifier.weight(1f)
        )
    }
}

private fun currentSystemTime(): String {
    return LocalTime.now().format(
        DateTimeFormatter.ofPattern("HH:mm")
    )
}

@Composable
private fun SystemInfoCard(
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
                RoundedCornerShape(12.dp)
            )
            .border(
                1.dp,
                blue.copy(alpha = 0.3f),
                RoundedCornerShape(12.dp)
            )
            .padding(9.dp)
    ) {
        Text(
            title,
            color = blue,
            fontSize = 9.sp,
            letterSpacing = 1.sp
        )

        Text(
            value,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )

        Text(
            detail,
            color = Color(0xFF8BAFC2),
            fontSize = 8.sp,
            maxLines = 1
        )
    }
}
