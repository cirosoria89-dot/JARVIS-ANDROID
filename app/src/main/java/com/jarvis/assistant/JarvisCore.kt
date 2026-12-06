package com.jarvis.assistant

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun JarvisCore(active: Boolean) {
    val blue = Color(0xFF00CFFF)
    var angle by remember { mutableFloatStateOf(0f) }
    val speed by rememberUpdatedState(if (active) 120f else 35f)

    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val seconds = (now - last) / 1_000_000_000f
                last = now
                angle = (angle + seconds * speed) % 720f
            }
        }
    }

    Box(modifier = Modifier.size(260.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2
            val pulse = sin(angle * 2 * PI.toFloat() / 180f)

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(blue.copy(alpha = 0.45f), Color.Transparent),
                    center = center,
                    radius = radius
                ),
                radius = radius
            )

            fun ring(scale: Float, turn: Float, segments: Int, sweep: Float, width: Float) {
                val r = radius * scale
                rotate(turn) {
                    repeat(segments) { i ->
                        drawArc(
                            color = blue,
                            startAngle = i * 360f / segments,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = Offset(center.x - r, center.y - r),
                            size = Size(r * 2, r * 2),
                            style = Stroke(width.dp.toPx())
                        )
                    }
                }
            }

            ring(0.95f, angle, 3, 80f, 3f)
            ring(0.82f, -angle * 1.5f, 36, 4f, 8f)
            ring(0.68f, angle * 2f, 2, 130f, 2f)
            ring(0.54f, -angle * 0.5f, 6, 35f, 5f)

            drawCircle(
                color = blue.copy(alpha = 0.20f),
                radius = radius * (0.40f + 0.03f * pulse)
            )
        }
        Text(text = "J", color = Color.White, fontSize = 64.sp)
    }
}
