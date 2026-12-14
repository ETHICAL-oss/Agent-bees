package com.agentbee.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

object BeePalette {
    val Obsidian = Color(0xFF080A0C)
    val SurfaceDark = Color(0xFF101419)
    val SurfaceElevated = Color(0xFF161C23)
    val BorderHairline = Color(0xFF232C36)
    val NeonGreen = Color(0xFF39FF14)
    val GoldAccent = Color(0xFFFFB800)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextMuted = Color(0xFF94A3B8)
    val Danger = Color(0xFFEF4444)
}

@Composable
fun AgentBeeTheme(
    useGoldPrimary: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = darkColorScheme(
        primary = if (useGoldPrimary) BeePalette.GoldAccent else BeePalette.NeonGreen,
        onPrimary = BeePalette.Obsidian,
        secondary = if (useGoldPrimary) BeePalette.NeonGreen else BeePalette.GoldAccent,
        background = BeePalette.Obsidian,
        onBackground = BeePalette.TextPrimary,
        surface = BeePalette.SurfaceDark,
        onSurface = BeePalette.TextPrimary,
        surfaceVariant = BeePalette.SurfaceElevated,
        outline = BeePalette.BorderHairline,
        error = BeePalette.Danger
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun AnimatedBeeLogo(
    modifier: Modifier = Modifier,
    size: Dp = 72.dp,
    isActive: Boolean = false
) {
    val transition = rememberInfiniteTransition(label = "bee_pulse")
    val wingScale by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = if (isActive) 1.14f else 1.03f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 420 else 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "wing"
    )

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val r = this.size.minDimension * 0.34f

        // Outer hexagonal hive ring
        val hex = Path()
        for (i in 0 until 6) {
            val angle = Math.toRadians((60 * i - 30).toDouble())
            val px = cx + (r * 1.18f * cos(angle)).toFloat()
            val py = cy + (r * 1.18f * sin(angle)).toFloat()
            if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
        }
        hex.close()
        drawPath(hex, color = BeePalette.NeonGreen.copy(alpha = 0.85f), style = Stroke(width = 3.5f))

        // Wings
        val wingOffset = r * 0.65f * wingScale
        drawCircle(
            color = BeePalette.NeonGreen.copy(alpha = 0.18f),
            radius = r * 0.48f,
            center = Offset(cx - wingOffset, cy - r * 0.25f)
        )
        drawCircle(
            color = BeePalette.NeonGreen.copy(alpha = 0.18f),
            radius = r * 0.48f,
            center = Offset(cx + wingOffset, cy - r * 0.25f)
        )

        // Core Bee body (Gold stripes)
        drawCircle(color = BeePalette.GoldAccent, radius = r * 0.42f, center = Offset(cx, cy + r * 0.08f))
        drawLine(
            color = BeePalette.Obsidian,
            start = Offset(cx - r * 0.32f, cy + r * 0.04f),
            end = Offset(cx + r * 0.32f, cy + r * 0.04f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = BeePalette.Obsidian,
            start = Offset(cx - r * 0.26f, cy + r * 0.22f),
            end = Offset(cx + r * 0.26f, cy + r * 0.22f),
            strokeWidth = 5f,
            cap = StrokeCap.Round
        )
    }
}
