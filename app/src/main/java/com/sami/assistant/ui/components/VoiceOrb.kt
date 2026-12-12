package com.sami.assistant.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.ui.SamiColors

@Composable
fun VoiceOrb(status: String, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "orb")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (status) {
                    "Listening" -> 900
                    "Thinking", "Working" -> 650
                    "Speaking" -> 500
                    else -> 2200
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val coreColor = when (status) {
        "Listening" -> SamiColors.CyanGlow
        "Thinking", "Working" -> SamiColors.SoftBlue
        "Speaking" -> Color(0xFF60A5FA)
        else -> Color(0xFF334155)
    }

    Box(modifier = modifier.size(168.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(168.dp)) {
            val radius = (size.minDimension / 2f) * 0.72f * pulse
            drawCircle(
                brush = Brush.radialGradient(colors = listOf(coreColor.copy(alpha = 0.45f), Color.Transparent)),
                radius = radius * 1.35f
            )
            drawCircle(
                brush = Brush.radialGradient(colors = listOf(coreColor, SamiColors.DarkNavy)),
                radius = radius
            )
        }
        Text(text = "সামি", color = SamiColors.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
}
