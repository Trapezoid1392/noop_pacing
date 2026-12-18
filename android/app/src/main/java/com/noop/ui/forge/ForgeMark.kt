package com.noop.ui.forge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The restful Noop-Pacing emblem: an open calm energy-envelope crescent arc, a serene sage leaf,
 * a gentle slow-rhythm pacing wave, and a warm resting pebble dot — matching the adaptive app icon.
 */
@Composable
fun ForgeMark(height: Dp, modifier: Modifier = Modifier) {
    val dark = Forge.colors.dark
    val arcColor = if (dark) Color(0xFFA7DACB) else Color(0xFF355E5A)
    val leafColor = if (dark) Color(0xFFCDECE1) else Color(0xFF497A73)
    val waveColor = Forge.sceneInk.text
    val pebbleColor = if (dark) Color(0xFFE9D8A6) else Color(0xFFC8A858)

    Canvas(modifier.size(height)) {
        val w = size.width
        val h = size.height
        val sx = w / 108f
        val sy = h / 108f
        val strokeScale = minOf(sx, sy)

        // Open calm energy-envelope arc (matching launcher icon crescent)
        val arcRadius = 38f * strokeScale
        drawArc(
            color = arcColor,
            startAngle = -35f,
            sweepAngle = 250f,
            useCenter = false,
            topLeft = Offset(w / 2f - arcRadius, h / 2f - arcRadius),
            size = Size(arcRadius * 2f, arcRadius * 2f),
            style = Stroke(width = 6.5f * strokeScale, cap = StrokeCap.Round),
        )

        // Resting botanical sage leaf at top
        val leaf = Path().apply {
            moveTo(54f * sx, 14f * sy)
            cubicTo(66f * sx, 18f * sy, 70f * sx, 30f * sy, 54f * sx, 39f * sy)
            cubicTo(38f * sx, 30f * sy, 42f * sx, 18f * sy, 54f * sx, 14f * sy)
            close()
        }
        drawPath(leaf, color = leafColor, style = Fill)

        // Gentle slow-rhythm pacing wave across the center
        val wave = Path().apply {
            moveTo(22f * sx, 58f * sy)
            cubicTo(31f * sx, 58f * sy, 35f * sx, 48f * sy, 42f * sx, 48f * sy)
            cubicTo(49f * sx, 48f * sy, 51f * sx, 68f * sy, 58f * sx, 68f * sy)
            cubicTo(65f * sx, 68f * sy, 69f * sx, 53f * sy, 76f * sx, 53f * sy)
            cubicTo(81f * sx, 53f * sy, 83f * sx, 58f * sy, 86f * sx, 58f * sy)
        }
        drawPath(
            wave,
            color = waveColor,
            style = Stroke(width = 6.5f * strokeScale, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Subtle warm resting pebble dot below the wave
        drawCircle(color = pebbleColor, radius = 4.2f * strokeScale, center = Offset(54f * sx, 81f * sy))
    }
}

/** The header wordmark: the letters of NOOP spaced apart alongside the restful Noop-Pacing emblem. */
@Composable
fun ForgeWordmark(modifier: Modifier = Modifier) {
    Row(
        modifier.semantics(mergeDescendants = true) { contentDescription = BRAND },
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BRAND_LETTERS.forEach { ch ->
            Text(
                ch.toString(),
                style = Forge.type.title2.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = Forge.sceneInk.text.copy(alpha = 0.9f),
            )
        }
        ForgeMark(18.dp)
    }
}

/** The brand name is not translated. */
internal const val BRAND = "Noop-Pacing"
private const val BRAND_LETTERS = "NOOP"
