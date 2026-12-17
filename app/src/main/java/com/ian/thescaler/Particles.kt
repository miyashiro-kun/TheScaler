package com.ian.thescaler

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import kotlin.math.*

private val Gold = Color(0xFFFFD166)
private val Fire = Color(0xFFFF6B1A)
private val Cyan = Color(0xFF5CF2FF)
private val Petal = Color(0xFFFF9EC4)
private val Neon = Color(0xFF39FF88)

/** Stable pseudo random 0..1, so particles do not jump between frames. */
private fun rnd(i: Int, salt: Int): Float {
    val v = sin(i * 12.9898f + salt * 78.233f) * 43758.547f
    return v - floor(v)
}

private fun ease(x: Float) = FastOutSlowInEasing.transform(x.coerceIn(0f, 1f))

private fun polar(c: Offset, angle: Float, dist: Float) = Offset(c.x + cos(angle) * dist, c.y + sin(angle) * dist)

private fun DrawScope.spark(at: Offset, r: Float, color: Color, a: Float) {
    val k = a.coerceIn(0f, 1f)
    if (k <= 0f || r <= 0f) return
    drawCircle(color.copy(alpha = k * 0.25f), r * 3f, at)
    drawCircle(color.copy(alpha = k), r, at)
    drawCircle(Color.White.copy(alpha = k), r * 0.4f, at)
}

fun Modifier.particleFx(fx: PageFx, incoming: Boolean, accent: Color, glow: Color, progress: () -> Float): Modifier {
    fun arc() = sin(PI.toFloat() * progress()).coerceAtLeast(0f)
    val palette = listOf(accent, glow, Gold, Cyan, Petal)

    return when (fx) {
        PageFx.SUPERNOVA -> reveal(incoming, {
            val r = hypot(size.width, size.height) * 0.55f * ease((progress() - 0.25f) / 0.75f)
            Path().apply { addOval(Rect(center, r)) }
        }) {
            val p = progress()
            val reach = hypot(size.width, size.height) * 0.65f
            val t = ease((p - 0.25f) / 0.75f)
            for (i in 0 until 90) {
                val a = rnd(i, 1) * 2f * PI.toFloat()
                // first pulled into the core, then blasted out
                val dist = if (p < 0.25f) reach * 0.6f * (1f - p * 4f) * rnd(i, 2) else reach * t * (0.5f + rnd(i, 2))
                spark(polar(center, a, dist), (2f + 4f * rnd(i, 3)).dp.toPx(), palette[i % 5], 1f - t)
            }
            val flash = (1f - abs(p - 0.28f) * 5f).coerceIn(0f, 1f)
            drawRect(Color.White.copy(alpha = 0.7f * flash))
            drawCircle(glow.copy(alpha = 1f - t), reach * 0.85f * t, center, style = Stroke((30f * (1f - t)).dp.toPx()))
        }

        PageFx.FIREWORKS -> {
            fun DrawScope.spot(i: Int) = Offset(size.width * (0.15f + 0.7f * rnd(i, 4)), size.height * (0.1f + 0.75f * rnd(i, 5)))
            reveal(incoming, {
                Path().apply {
                    for (i in 0 until 7) addOval(Rect(spot(i), size.width * 0.5f * ease((progress() - i * 0.08f) / 0.5f)))
                    addOval(Rect(center, hypot(size.width, size.height) * 0.55f * ease((progress() - 0.55f) / 0.45f)))
                }
            }) {
                for (i in 0 until 7) {
                    val t = ((progress() - i * 0.08f) / 0.52f).coerceIn(0f, 1f)
                    if (t <= 0f || t >= 1f) continue
                    val c = spot(i)
                    for (k in 0 until 24) {
                        val a = k * PI.toFloat() / 12f
                        val dist = size.width * (0.25f + 0.2f * rnd(k, i)) * ease(t)
                        val drop = Offset(0f, 90.dp.toPx() * t * t)
                        drawLine(palette[i % 5].copy(alpha = 1f - t), polar(c, a, dist * 0.75f) + drop, polar(c, a, dist) + drop, 2.dp.toPx(), StrokeCap.Round)
                        spark(polar(c, a, dist) + drop, 2.5f.dp.toPx(), palette[i % 5], 1f - t)
                    }
                }
            }
        }

        PageFx.DUST -> {
            fun DrawScope.cell() = size.width / 12f
            fun amount(c: Int, r: Int) = ((progress() * 1.25f - (c / 12f * 0.6f + rnd(c * 97 + r, 6) * 0.35f)) * 4f).coerceIn(0f, 1f)
            reveal(incoming, {
                val s = cell()
                Path().apply {
                    for (c in 0 until 12) for (r in 0..(size.height / s).toInt()) {
                        val q = amount(c, r)
                        if (q > 0f) addRect(Rect(Offset((c + 0.5f) * s, (r + 0.5f) * s), (s / 2f + 1f) * q))
                    }
                }
            }) {
                val s = cell()
                for (c in 0 until 12) for (r in 0..(size.height / s).toInt()) {
                    val q = amount(c, r)
                    if (q <= 0f || q >= 1f) continue
                    for (k in 0..1) spark(
                        Offset((c + rnd(r, k)) * s + 60.dp.toPx() * q * rnd(c, r + k), (r + rnd(c, k)) * s - 80.dp.toPx() * q * rnd(r, c + k)),
                        2.dp.toPx(), if (k == 0) Gold else accent, 1f - q
                    )
                }
            }
        }

        PageFx.STARFIELD -> reveal(incoming, {
            Path().apply { addOval(Rect(center, hypot(size.width, size.height) * 0.55f * ease((progress() - 0.2f) / 0.8f))) }
        }) {
            val reach = hypot(size.width, size.height) * 0.6f
            for (i in 0 until 130) {
                val a = rnd(i, 7) * 2f * PI.toFloat()
                val z = (rnd(i, 8) + progress() * 1.5f) % 1f
                val head = reach * z * z
                val col = if (i % 3 == 0) Cyan else if (i % 3 == 1) accent else Color.White
                drawLine(col.copy(alpha = arc()), polar(center, a, head), polar(center, a, head + 110.dp.toPx() * z * arc()), (1f + 3f * z).dp.toPx(), StrokeCap.Round)
            }
        }

        PageFx.FIRE -> {
            fun DrawScope.front(y: Float): Float {
                val amp = 40.dp.toPx()
                val e = ease(progress())
                val n = 0.6f * sin(y / 23.dp.toPx() + e * 19f) + 0.4f * sin(y / 9.dp.toPx() - e * 31f)
                return (size.width + 2f * amp) * e - amp + amp * n
            }
            fun DrawScope.edge() = Path().apply {
                moveTo(front(0f), 0f)
                for (i in 1..60) lineTo(front(size.height * i / 60f), size.height * i / 60f)
            }
            reveal(incoming, { edge().apply { lineTo(-size.width, size.height); lineTo(-size.width, 0f); close() } }) {
                val line = edge()
                drawPath(line, Fire.copy(alpha = 0.35f * arc()), style = Stroke(36.dp.toPx()))
                drawPath(line, Fire.copy(alpha = arc()), style = Stroke(12.dp.toPx()))
                drawPath(line, Gold.copy(alpha = arc()), style = Stroke(4.dp.toPx()))
                for (i in 0 until 80) {
                    val life = (rnd(i, 9) + progress() * 2f) % 1f
                    val y = size.height * rnd(i, 10) - 130.dp.toPx() * life
                    spark(Offset(front(y) + 70.dp.toPx() * life * rnd(i, 11), y), (3f * (1f - life)).dp.toPx(), if (i % 2 == 0) Gold else Fire, arc())
                }
            }
        }

        PageFx.LIGHTNING -> {
            fun DrawScope.bolt(side: Float, seed: Int): List<Offset> {
                val gap = (size.width / 2f + 40.dp.toPx()) * ease(progress())
                return List(19) { i ->
                    Offset(size.width / 2f + side * gap + (rnd(i, seed) - 0.5f) * 60.dp.toPx(), size.height * i / 18f)
                }
            }
            reveal(incoming, {
                val l = bolt(-1f, 12)
                val r = bolt(1f, 13)
                Path().apply {
                    moveTo(l[0].x, l[0].y)
                    l.forEach { lineTo(it.x, it.y) }
                    r.asReversed().forEach { lineTo(it.x, it.y) }
                    close()
                }
            }) {
                val step = (progress() * 18f).toInt()
                for ((side, seed) in listOf(-1f to 12, 1f to 13)) {
                    val pts = bolt(side, seed)
                    for (i in 0 until pts.lastIndex) {
                        drawLine(Cyan.copy(alpha = 0.4f * arc()), pts[i], pts[i + 1], 18.dp.toPx(), StrokeCap.Round)
                        drawLine(Color.White.copy(alpha = arc()), pts[i], pts[i + 1], 3.dp.toPx(), StrokeCap.Round)
                        if ((i + step) % 4 == 0) {
                            val tip = pts[i] + Offset(side * 70.dp.toPx() * rnd(i, step), 40.dp.toPx() * (rnd(step, i) - 0.5f))
                            drawLine(Cyan.copy(alpha = arc()), pts[i], tip, 2.dp.toPx(), StrokeCap.Round)
                            spark(tip, 3.dp.toPx(), Cyan, arc())
                        }
                    }
                }
                if (step % 5 == 1) drawRect(Color.White.copy(alpha = 0.18f * arc()))
            }
        }

        PageFx.SAKURA -> {
            fun DrawScope.sweep() = (size.width + size.height * 0.5f) * ease(progress())
            reveal(incoming, {
                val s = sweep()
                polygon(Offset.Zero, Offset(s, 0f), Offset(s - size.height * 0.5f, size.height), Offset(0f, size.height))
            }) {
                for (i in 0 until 80) {
                    val y = (rnd(i, 14) * size.height + 220.dp.toPx() * progress()) % size.height
                    val x = sweep() - y * 0.5f + (rnd(i, 15) - 0.5f) * 180.dp.toPx() + 20.dp.toPx() * sin(progress() * 9f + i)
                    val w = (8f + 9f * rnd(i, 16)).dp.toPx()
                    rotate(progress() * 500f * (rnd(i, 17) - 0.5f) + i * 40f, Offset(x, y)) {
                        drawOval((if (i % 4 == 0) Color.White else Petal).copy(alpha = arc()), Offset(x - w / 2f, y - w / 4f), Size(w, w * 0.55f))
                    }
                }
            }
        }

        PageFx.MATRIX -> {
            fun DrawScope.head(c: Int) = size.height * ease((progress() - rnd(c, 18) * 0.4f) / 0.6f)
            reveal(incoming, {
                val w = size.width / 16f
                Path().apply { for (c in 0 until 16) addRect(Rect(c * w, 0f, (c + 1) * w + 1f, head(c))) }
            }) {
                val w = size.width / 16f
                for (c in 0 until 16) {
                    val y = head(c)
                    if (y <= 0f || y >= size.height) continue
                    for (k in 0 until 14) drawRect(
                        (if (k == 0) Color.White else Neon).copy(alpha = 1f - k / 14f),
                        Offset(c * w + w * 0.25f, y - k * 15.dp.toPx()), Size(w * 0.5f, (4f + 8f * rnd(c + k, (progress() * 20f).toInt())).dp.toPx())
                    )
                    spark(Offset((c + 0.5f) * w, y), 4.dp.toPx(), Neon, 1f)
                }
            }
        }

        PageFx.BUBBLES -> {
            fun DrawScope.bubble(c: Int, r: Int): Pair<Offset, Float> {
                val s = size.width / 4f
                val i = c * 31 + r
                val at = Offset((c + 0.5f + (rnd(i, 19) - 0.5f) * 0.3f) * s, (r + 0.5f + (rnd(i, 20) - 0.5f) * 0.3f) * s)
                val delay = (1f - (r * s / size.height).coerceIn(0f, 1f)) * 0.35f + rnd(i, 21) * 0.15f
                return at to s * 1.05f * ease((progress() - delay) / 0.5f)
            }
            reveal(incoming, {
                Path().apply {
                    for (c in 0 until 4) for (r in 0..(size.height / (size.width / 4f)).toInt()) {
                        val (at, rad) = bubble(c, r)
                        addOval(Rect(at, rad))
                    }
                }
            }) {
                for (i in 0 until 40) {
                    val r = (5f + 18f * rnd(i, 22)).dp.toPx()
                    val at = Offset(
                        size.width * rnd(i, 23) + 14.dp.toPx() * sin(progress() * 10f + i),
                        size.height * (1.3f - progress() * (0.6f + rnd(i, 24)))
                    )
                    drawCircle(palette[i % 5].copy(alpha = 0.25f * arc()), r, at)
                    drawCircle(Color.White.copy(alpha = 0.8f * arc()), r, at, style = Stroke(1.5f.dp.toPx()))
                    drawCircle(Color.White.copy(alpha = arc()), r * 0.18f, at - Offset(r * 0.35f, r * 0.35f))
                }
            }
        }

        PageFx.GALAXY -> {
            fun DrawScope.reach() = hypot(size.width, size.height) * 0.6f
            reveal(incoming, {
                Path().apply {
                    moveTo(center.x, center.y)
                    arcTo(Rect(center, reach()), -90f, 359.9f * ease(progress()), false)
                    close()
                }
            }) {
                val lead = (-0.5f + 2f * ease(progress())) * PI.toFloat()
                for (i in 0 until 140) {
                    val f = rnd(i, 25)
                    val a = lead - rnd(i, 26) * 1.2f + (1f - f) * 1.5f * arc()
                    spark(polar(center, a, reach() * f), (1f + 3f * rnd(i, 27)).dp.toPx(), palette[i % 5], arc())
                }
                drawLine(Color.White.copy(alpha = arc()), center, polar(center, lead, reach()), 3.dp.toPx(), StrokeCap.Round)
                spark(center, 14.dp.toPx(), glow, arc())
            }
        }

        else -> this
    }
}
