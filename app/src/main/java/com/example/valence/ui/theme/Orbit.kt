package com.example.valence.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Blue = Color(0xFF63A9FF)
private val Indigo = Color(0xFF5B4BFF)
private val Violet = Color(0xFF8A35FF)
private val Orchid = Color(0xFFC77DFF)

/** Outline for things that are live, such as a note with an active reminder. */
val OrbitBrush = Brush.linearGradient(listOf(Blue, Indigo, Violet))

/** Deep enough for white text to stay readable across the whole button. */
private val ButtonBrush = Brush.linearGradient(listOf(Color(0xFF3566F0), Color(0xFF7A2FF5)))

/** Faint blue and violet light in opposite corners, as in the icon. */
fun Modifier.spaceGlow(strength: Float = 1f) = drawBehind {
    fun glow(color: Color, center: Offset, radius: Float) = drawRect(
        Brush.radialGradient(listOf(color, Color.Transparent), center, radius),
    )
    glow(Violet.copy(alpha = 0.20f * strength), Offset(size.width, 0f), size.width * 0.9f)
    glow(Blue.copy(alpha = 0.12f * strength), Offset(0f, size.height), size.width * 0.9f)
}

/** The main action on a screen. */
@Composable
fun OrbitButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Row(
            modifier.clip(CircleShape).background(ButtonBrush).clickable(role = Role.Button, onClick = onClick),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** The icon's orbit with its three nodes slowly circling. Holds still when system animations are off. */
@Composable
fun Orbit(modifier: Modifier = Modifier) {
    val turn by rememberInfiniteTransition(label = "orbit").animateFloat(
        0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "turn",
    )
    Canvas(modifier) {
        rotate(-32f) {
            val steps = 180
            for (i in 0 until steps) {
                val from = i * 360f / steps
                // Two tapered strokes, thick in the middle and fading out at the ends.
                val swell = sin((from % 180f) / 180f * PI).toFloat()
                drawLine(
                    orbitColor(from).copy(alpha = 0.15f + 0.85f * swell),
                    orbitPoint(from + turn), orbitPoint(from + turn + 360f / steps),
                    strokeWidth = (1f + 5f * swell).dp.toPx(), cap = StrokeCap.Round,
                )
            }
            node(turn, 12.dp.toPx(), Indigo)
            node(turn + 150f, 9.dp.toPx(), Blue)
            node(turn + 235f, 7.dp.toPx(), Orchid)
        }
    }
}

private fun DrawScope.orbitPoint(degrees: Float): Offset {
    val angle = degrees * PI / 180
    return Offset(
        center.x + size.width * 0.46f * cos(angle).toFloat(),
        center.y + size.height * 0.33f * sin(angle).toFloat(),
    )
}

private fun orbitColor(degrees: Float): Color =
    if (degrees < 180f) lerp(Violet, Indigo, degrees / 180f) else lerp(Blue, Violet, (degrees - 180f) / 180f)

private fun DrawScope.node(degrees: Float, radius: Float, color: Color) {
    val at = orbitPoint(degrees)
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), at, radius * 3), radius * 3, at)
    drawCircle(
        Brush.linearGradient(listOf(lerp(color, Color.White, 0.45f), color), at - Offset(radius, radius), at + Offset(radius, radius)),
        radius, at,
    )
}
