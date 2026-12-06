package com.jarvis.assistant

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun IntroScreen(onFinish: () -> Unit) {
    val blue = Color(0xFF00CFFF)
    val progress = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(durationMillis = 3000, easing = LinearEasing))
        delay(400)
        onFinish()
    }

    val p = progress.value
    val titleAlpha = ((p - 0.35f) / 0.3f).coerceIn(0f, 1f)
    val status = when {
        p < 0.33f -> "INICIANDO NÚCLEO..."
        p < 0.66f -> "CARGANDO MÓDULOS DE VOZ..."
        p < 1f -> "CONECTANDO INTELIGENCIA..."
        else -> "SISTEMA EN LÍNEA"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF02050B))
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.size(240.dp)) {
            val radius = size.minDimension / 2

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(blue.copy(alpha = 0.35f * p), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius
            )

            val rings = listOf(0.95f to 0f, 0.78f to 0.2f, 0.60f to 0.4f, 0.42f to 0.55f)
            rings.forEachIndexed { index, (scale, start) ->
                val local = ((p - start) / 0.45f).coerceIn(0f, 1f)
                val r = radius * scale
                drawArc(
                    color = blue,
                    startAngle = -90f + index * 40f,
                    sweepAngle = 360f * local,
                    useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r),
                    size = Size(r * 2, r * 2),
                    style = Stroke(width = (4f - index * 0.7f).dp.toPx(), cap = StrokeCap.Round)
                )
            }

            drawCircle(color = blue.copy(alpha = 0.25f * p), radius = radius * 0.3f)
        }

        Spacer(Modifier.height(32.dp))

        Text(
            text = "J.A.R.V.I.S.",
            color = blue.copy(alpha = titleAlpha),
            fontSize = 32.sp,
            letterSpacing = 8.sp
        )

        Spacer(Modifier.height(24.dp))

        LinearProgressIndicator(
            progress = { p },
            modifier = Modifier.width(220.dp),
            color = blue,
            trackColor = Color(0xFF0B2A3D)
        )

        Spacer(Modifier.height(12.dp))

        Text(
            text = status,
            color = blue.copy(alpha = 0.8f),
            fontSize = 12.sp,
            letterSpacing = 2.sp
        )
    }
}
