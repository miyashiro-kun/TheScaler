package com.ian.thescaler

import android.view.ViewGroup
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class FeedbackPhase { Loading, Success, Failure }

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

private class Spark(val angle: Float, val dist: Float, val size: Float, val kind: Int)

private val SPARKS = List(16) { i ->
    Spark(i * 22.5f + if (i % 2 == 0) 0f else 8f, if (i % 2 == 0) 1f else 0.7f, if (i % 3 == 0) 5f else 3.2f, i % 3)
}

/**
 * A status "toast" in the middle of the screen. While [phase] is Loading a liquid core pulses inside three orbiting
 * arcs. On Success the arcs close into a ring, the core swells to fill it, a check mark is drawn, shock waves
 * and sparks fly out. On Failure the same ring turns red, shakes and a cross is drawn. It closes itself after a
 * moment (or on tap) and then calls [onDismiss]. While loading it blocks touches, like a modal progress indicator.
 */
@Composable
fun StatusToast(
    phase: FeedbackPhase, loadingText: String, successText: String, failureText: String,
    detail: String, onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(0f) }
    val exit = remember { Animatable(1f) }
    val close = remember { Animatable(0f) }      // arcs closing into one ring
    val pop = remember { Animatable(0f) }        // core swelling, springy
    val mark = remember { Animatable(0f) }       // check / cross being drawn
    val waves = remember { Animatable(0f) }      // shock waves
    val burst = remember { Animatable(0f) }      // sparks
    val shake = remember { Animatable(0f) }      // failure wobble
    var closing by remember { mutableStateOf(false) }

    fun finish() {
        if (closing) return
        closing = true
        scope.launch { exit.animateTo(0f, tween(340, easing = FastOutSlowInEasing)); onDismiss() }
    }

    LaunchedEffect(Unit) { enter.animateTo(1f, spring(0.55f, Spring.StiffnessLow)) }
    LaunchedEffect(phase) {
        if (phase == FeedbackPhase.Loading) return@LaunchedEffect
        val ok = phase == FeedbackPhase.Success
        if (ok) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        launch { close.animateTo(1f, tween(460, easing = FastOutSlowInEasing)) }
        launch { delay(260); pop.animateTo(1f, spring(0.42f, Spring.StiffnessMediumLow)) }
        launch { delay(430); mark.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
        if (ok) {
            launch { delay(300); waves.animateTo(1f, tween(1200, easing = LinearOutSlowInEasing)) }
            launch { delay(300); burst.animateTo(1f, tween(950, easing = FastOutSlowInEasing)) }
        } else {
            launch { delay(300); shake.animateTo(1f, tween(560, easing = LinearEasing)) }
        }
        delay(if (ok) 1900 else 2400)
        finish()
    }

    val inf = rememberInfiniteTransition(label = "statusToast")
    val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "spin")
    val breathe by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val flow by inf.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "flow")

    val fail = phase == FeedbackPhase.Failure
    val c1 by animateColorAsState(if (fail) cs.error else cs.primary, tween(350), label = "c1")
    val c2 by animateColorAsState(if (fail) cs.error else cs.tertiary, tween(350), label = "c2")

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setDimAmount(0f)                                   // the scrim below does the dimming
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (phase != FeedbackPhase.Loading) finish()
            },
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = enter.value.coerceIn(0f, 1f) * exit.value }
                    .background(Color.Black.copy(alpha = 0.5f))
            )
            Column(
                Modifier.graphicsLayer {
                    val s = mix(0.55f, 1f, enter.value) * mix(0.88f, 1f, exit.value)
                    scaleX = s; scaleY = s
                    alpha = enter.value.coerceIn(0f, 1f) * exit.value
                    translationX = sin(shake.value * PI.toFloat() * 7f) * (1f - shake.value) * 16.dp.toPx()
                },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Canvas(Modifier.size(240.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val ctr = Offset(cx, cy)
                    val r = 46.dp.toPx()
                    val cl = close.value
                    val pp = pop.value
                    val mk = mark.value

                    // Soft glow that breathes while loading and flares on success.
                    val glowR = r * (2.1f + 0.12f * breathe + 0.5f * pp)
                    drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = 0.30f + 0.2f * pp), Color.Transparent), ctr, glowR), glowR, ctr)

                    // Shock waves.
                    if (!fail) for (k in 0..1) {
                        val w = ((waves.value - k * 0.22f) / (1f - k * 0.22f)).coerceIn(0f, 1f)
                        if (w > 0f && w < 1f)
                            drawCircle(c1.copy(alpha = 0.55f * (1f - w)), r * (1f + 1.1f * w), ctr, style = Stroke(width = (1f + 5f * (1f - w)).dp.toPx()))
                    }

                    // Glass disc.
                    drawCircle(cs.surface.copy(alpha = 0.93f), r * 1.18f, ctr)
                    drawCircle(Color.White.copy(alpha = 0.12f), r * 1.18f, ctr, style = Stroke(1.dp.toPx()))

                    // Liquid core: wobbles while loading, swells and calms down on completion.
                    val core = mix(0.5f, 0.94f, pp) * r
                    val amp = (1f - pp) * 0.09f
                    val blob = Path()
                    val n = 64
                    for (i in 0..n) {
                        val th = i * (2f * PI.toFloat() / n)
                        val rr = core * (1f + amp * sin(3f * th + flow) + amp * 0.7f * sin(5f * th - flow * 1.3f) + 0.05f * breathe * (1f - pp))
                        val x = cx + rr * cos(th)
                        val y = cy + rr * sin(th)
                        if (i == 0) blob.moveTo(x, y) else blob.lineTo(x, y)
                    }
                    blob.close()
                    drawPath(blob, Brush.linearGradient(listOf(c1, c2), Offset(cx - r, cy - r), Offset(cx + r, cy + r)))
                    drawCircle(Color.White.copy(alpha = 0.22f * (1f - 0.5f * pp)), core * 0.33f, Offset(cx - core * 0.3f, cy - core * 0.36f))

                    // Three orbiting arcs; on completion the outer one closes into a ring and the others melt into it.
                    val arcs = listOf(floatArrayOf(1.28f, 1f, 130f), floatArrayOf(1.52f, -1.6f, 90f), floatArrayOf(1.76f, 2.2f, 60f))
                    for ((i, a) in arcs.withIndex()) {
                        val keep = if (i == 0) 1f else 1f - cl
                        if (keep <= 0.02f) continue
                        val sweep = mix(a[2], 360f, cl)
                        val rad = mix(r * a[0], r * 1.28f, cl)
                        val color = (if (i == 1) c2 else c1).copy(alpha = keep)
                        val head = (sweep / 360f).coerceIn(0.02f, 1f)
                        val brush = Brush.sweepGradient(
                            0f to color.copy(alpha = color.alpha * cl * 0.9f), head to color, 1f to color, center = ctr
                        )
                        rotate(spin * a[1] + i * 70f, ctr) {
                            drawArc(
                                brush, 0f, sweep, false, Offset(cx - rad, cy - rad), Size(rad * 2f, rad * 2f),
                                style = Stroke(width = (if (i == 0) 4.5f else 3.5f).dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }

                    // Check mark or cross, drawn stroke by stroke.
                    if (mk > 0f) {
                        val sw = 7.dp.toPx()
                        if (!fail) {
                            val m = Path().apply {
                                moveTo(cx - r * 0.34f, cy + r * 0.02f)
                                lineTo(cx - r * 0.10f, cy + r * 0.28f)
                                lineTo(cx + r * 0.36f, cy - r * 0.24f)
                            }
                            val pm = PathMeasure()
                            pm.setPath(m, false)
                            val seg = Path()
                            pm.getSegment(0f, pm.length * mk, seg, true)
                            drawPath(seg, Color.White, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        } else {
                            val d = r * 0.26f
                            val p1 = (mk * 2f).coerceIn(0f, 1f)
                            val p2 = (mk * 2f - 1f).coerceIn(0f, 1f)
                            drawLine(Color.White, Offset(cx - d, cy - d), Offset(mix(cx - d, cx + d, p1), mix(cy - d, cy + d, p1)), sw, StrokeCap.Round)
                            if (p2 > 0f)
                                drawLine(Color.White, Offset(cx + d, cy - d), Offset(mix(cx + d, cx - d, p2), mix(cy - d, cy + d, p2)), sw, StrokeCap.Round)
                        }
                    }

                    // Sparks flying outwards.
                    val bv = burst.value
                    if (!fail && bv > 0f) for (s in SPARKS) {
                        val ang = (s.angle * PI / 180.0).toFloat()
                        val d = r * (1.45f + 0.95f * s.dist * bv)
                        val col = when (s.kind) { 0 -> c1; 1 -> c2; else -> Color.White }
                        drawCircle(
                            col.copy(alpha = (1f - bv).coerceIn(0f, 1f)), s.size.dp.toPx() * (1f - 0.6f * bv),
                            Offset(cx + d * cos(ang), cy + d * sin(ang))
                        )
                    }
                }

                // Label pill, pulled up under the orb.
                Column(
                    Modifier.offset(y = (-40).dp)
                        .graphicsLayer { translationY = (1f - enter.value.coerceIn(0f, 1f)) * 16.dp.toPx() }
                        .clip(RoundedCornerShape(28.dp)).background(cs.surface.copy(alpha = 0.95f))
                        .padding(horizontal = 28.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Crossfade(phase, label = "statusTitle") { p ->
                        Text(
                            when (p) { FeedbackPhase.Loading -> loadingText; FeedbackPhase.Success -> successText; FeedbackPhase.Failure -> failureText },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface, textAlign = TextAlign.Center
                        )
                    }
                    if (detail.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}
