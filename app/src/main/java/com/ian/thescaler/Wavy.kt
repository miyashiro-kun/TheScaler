package com.ian.thescaler

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/** Indeterminate wavy progress bar: a rippling segment slides over a flat track that ends in a dot. */
@Composable
fun WavyProgress(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val tr = rememberInfiniteTransition(label = "wavy")
    val phase by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    val slide by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "slide")
    val color = cs.primary
    val track = cs.onSurface.copy(alpha = 0.12f)
    Canvas(modifier.fillMaxWidth().height(18.dp)) {
        val w = size.width
        val cy = size.height / 2
        val stroke = 4.dp.toPx()
        val amp = 4.dp.toPx()
        val wave = 26.dp.toPx()
        drawLine(track, Offset(stroke / 2, cy), Offset(w - stroke / 2, cy), stroke, StrokeCap.Round)
        drawCircle(color, 2.dp.toPx(), Offset(w - stroke / 2, cy))
        val seg = w * 0.5f
        val x0 = (w + seg) * slide - seg
        val from = maxOf(stroke / 2, x0)
        val to = minOf(w - stroke / 2, x0 + seg)
        if (to > from) {
            val path = Path()
            var x = from
            var first = true
            while (x <= to) {
                // Fade the wave in/out at the ends of the segment so it never "pops".
                val edge = minOf((x - x0) / (seg * 0.2f), (x0 + seg - x) / (seg * 0.2f)).coerceIn(0f, 1f)
                val y = cy + amp * edge * sin((x / wave - phase) * 2 * PI).toFloat()
                if (first) { path.moveTo(x, y); first = false } else path.lineTo(x, y)
                x += 2f
            }
            drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}
