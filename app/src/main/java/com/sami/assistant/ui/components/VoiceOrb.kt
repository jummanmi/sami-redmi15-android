package com.sami.assistant.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sami.assistant.ui.SamiColors

fun bengaliStatusLabel(status: String): String = when (status) {
    "Listening" -> "শুনছে (Listening)"
    "Thinking" -> "ভাবছে (Thinking)"
    "Working" -> "কাজ করছে (Working)"
    "Speaking" -> "কথা বলছে (Speaking)"
    else -> "বিশ্রামে (Sleeping)"
}

@Composable
fun VoiceOrb(
    status: String,
    modifier: Modifier = Modifier,
    orbSize: Dp = 192.dp,
    onClick: (() -> Unit)? = null
) {
    val isActive = status != "Sleeping"
    val infiniteTransition = rememberInfiniteTransition(label = "sami_orb")

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (status) {
                    "Speaking" -> 750
                    "Thinking", "Working" -> 950
                    "Listening" -> 1150
                    else -> 2600
                },
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    val outerRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 7000 else 20000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "outer_rot"
    )

    val innerRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (isActive) 5000 else 14000,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "inner_rot"
    )

    val barHeights = listOf(0, 1, 2, 3, 4, 5).map { idx ->
        infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = if (status == "Speaking" || status == "Listening") 1.0f else if (isActive) 0.6f else 0.28f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (status == "Speaking") 420 else 650,
                    delayMillis = idx * 80,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "eq_$idx"
        )
    }

    val accentColor = when (status) {
        "Listening" -> SamiColors.CyanGlow
        "Thinking" -> Color(0xFF818CF8)
        "Working" -> SamiColors.SuccessGreen
        "Speaking" -> SamiColors.SoftBlue
        else -> SamiColors.SoftBlue
    }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(orbSize)
                .clip(CircleShape)
                .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val minDim = size.minDimension
                val center = Offset(size.width / 2f, size.height / 2f)

                // Ambient glow
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isActive) 0.42f else 0.18f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = (minDim / 2f) * pulse
                    ),
                    radius = (minDim / 2f) * pulse,
                    center = center
                )

                // Outer dashed HUD ring
                rotate(degrees = outerRotation, pivot = center) {
                    drawCircle(
                        color = accentColor.copy(alpha = if (isActive) 0.55f else 0.28f),
                        radius = minDim * 0.46f,
                        center = center,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 12f), 0f)
                        )
                    )
                }

                // Counter-rotating dual HUD arc ring
                rotate(degrees = innerRotation, pivot = center) {
                    val arcRadius = minDim * 0.39f
                    drawArc(
                        color = accentColor.copy(alpha = if (isActive) 0.95f else 0.45f),
                        startAngle = 200f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = androidx.compose.ui.geometry.Size(arcRadius * 2, arcRadius * 2),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = accentColor.copy(alpha = if (isActive) 0.65f else 0.30f),
                        startAngle = 20f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                        size = androidx.compose.ui.geometry.Size(arcRadius * 2, arcRadius * 2),
                        style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            // Inner reactor core
            Column(
                modifier = Modifier
                    .size(orbSize * 0.66f)
                    .clip(CircleShape)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF13264A),
                                Color(0xFF0B172E),
                                Color(0xFF060C19)
                            )
                        )
                    )
                    .border(
                        width = 1.5.dp,
                        color = accentColor.copy(alpha = if (isActive) 0.75f else 0.38f),
                        shape = CircleShape
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "সামি",
                    color = SamiColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = status.uppercase(),
                    color = accentColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.height(22.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    barHeights.forEach { state ->
                        val frac = if (isActive) state.value else 0.22f
                        Box(
                            modifier = Modifier
                                .width(4.dp)
                                .height((4 + (frac * 16)).dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(accentColor.copy(alpha = if (isActive) 0.92f else 0.38f))
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Text(
            text = bengaliStatusLabel(status),
            color = SamiColors.TextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
