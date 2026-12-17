package com.ian.thescaler

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

/** Tab-to-tab transitions. [label] is the English translation key. RANDOM must stay last. */
enum class PageFx(val label: String, val ms: Int) {
    LIQUID("Liquid wave", 800), PORTAL("Neon portal", 700), CUBE("3D cube", 650), FLIP("Card flip", 700),
    WARP("Hyperspace warp", 650), VORTEX("Vortex", 750), GENIE("Magic lamp", 700), JELLY("Jelly swipe", 650),
    SLASH("Blade slash", 750), BLINDS("Wave blinds", 750), DIAMONDS("Diamond burst", 850), GLITCH("Cyber glitch", 600),
    SUPERNOVA("Supernova blast", 1000),
    FIREWORKS("Fireworks", 1100),
    DUST("Stardust dissolve", 1000),
    STARFIELD("Star jump", 900),
    FIRE("Wall of fire", 950),
    LIGHTNING("Lightning rift", 800),
    SAKURA("Sakura storm", 1100),
    MATRIX("Digital rain", 950),
    BUBBLES("Bubble rush", 1000),
    GALAXY("Galaxy spiral", 1000),
    FADE("Classic fade", 300), RANDOM("Random surprise", 700),
}

/** Horizontal centre of each bottom bar item, as a fraction of the width. */
private val TabX = floatArrayOf(0.1f, 0.3f, 0.7f, 0.9f)


/**
 * Before switching, the page on screen is captured into a bitmap, exactly as it looks (scrolled or not).
 * That still picture is what animates out, so the leaving page can never jump or reload mid-transition.
 */
@Composable
fun TabTransition(tab: Int, fx: PageFx, content: @Composable (Int) -> Unit) {
    val layer = rememberGraphicsLayer()
    var shownTab by remember { mutableIntStateOf(tab) }
    var fromTab by remember { mutableIntStateOf(tab) }
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var style by remember { mutableStateOf(fx) }
    val anim = remember { Animatable(1f) }
    val progress = remember { { anim.value } }
    val running by remember { derivedStateOf { anim.value < 1f } }

    LaunchedEffect(tab) {
        if (tab != shownTab) {
            style = if (fx == PageFx.RANDOM) PageFx.entries.dropLast(2).random() else fx
            // The old page stays on screen until its picture is ready.
            snapshot = runCatching { layer.toImageBitmap() }.getOrNull()
            anim.snapTo(0f)
            fromTab = shownTab
            shownTab = tab
            anim.animateTo(1f, tween(style.ms, easing = LinearEasing))
        } else anim.snapTo(1f)
        snapshot = null
    }

    val accent = MaterialTheme.colorScheme.primary
    val glow = MaterialTheme.colorScheme.tertiary
    val dir = if (shownTab > fromTab) 1f else -1f
    fun effect(incoming: Boolean): Modifier =
        if (running) Modifier.pageFx(style, incoming, dir, TabX[shownTab], accent, glow, progress) else Modifier

    Box(Modifier.fillMaxSize()) {
        val old = snapshot
        if (running && old != null) Box(Modifier.fillMaxSize().then(effect(false)).drawBehind { drawImage(old) })
        key(shownTab) {
            Box(
                Modifier.fillMaxSize().then(effect(true)).drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }
            ) { content(shownTab) }
        }
    }
}

/** Incoming page is drawn inside [shape], outgoing page outside it, so see-through pages never overlap. */
internal fun Modifier.reveal(incoming: Boolean, shape: DrawScope.() -> Path, deco: DrawScope.() -> Unit = {}) =
    drawWithContent {
        clipPath(shape(), if (incoming) ClipOp.Intersect else ClipOp.Difference) { this@drawWithContent.drawContent() }
        if (incoming) deco()
    }

internal fun polygon(a: Offset, b: Offset, c: Offset, d: Offset) = Path().apply {
    moveTo(a.x, a.y)
    lineTo(b.x, b.y)
    lineTo(c.x, c.y)
    lineTo(d.x, d.y)
    close()
}

private fun Modifier.pageFx(
    fx: PageFx, incoming: Boolean, dir: Float, tabX: Float, accent: Color, glow: Color, progress: () -> Float,
): Modifier {
    fun eased() = FastOutSlowInEasing.transform(progress())
    fun arc() = sin(PI * progress()).toFloat().coerceAtLeast(0f)      // 0 -> 1 -> 0

    return when (fx) {
        PageFx.LIQUID -> {
            fun DrawScope.wave(): Path {
                val e = eased()
                val amp = 56.dp.toPx()
                val level = (size.height + 2 * amp) * (1f - e) - amp
                return Path().apply {
                    for (i in 0..48) {
                        val x = size.width * i / 48f
                        val s = 0.65f * sin(i / 48f * 2f * PI.toFloat() + e * 9f) + 0.35f * sin(i / 48f * 5f * PI.toFloat() - e * 13f)
                        if (i == 0) moveTo(x, level + amp * s) else lineTo(x, level + amp * s)
                    }
                }
            }
            reveal(incoming, {
                wave().apply { lineTo(size.width, size.height * 2); lineTo(0f, size.height * 2); close() }
            }) {
                val edge = wave()
                drawPath(edge, glow.copy(alpha = 0.35f * arc()), style = Stroke(22.dp.toPx()))
                drawPath(edge, accent.copy(alpha = arc()), style = Stroke(4.dp.toPx()))
            }
        }

        PageFx.PORTAL -> {
            fun DrawScope.origin() = Offset(size.width * tabX, size.height - 40.dp.toPx())
            fun DrawScope.radius() = hypot(size.width, size.height) * 1.05f * eased()
            reveal(incoming, { Path().apply { addOval(Rect(origin(), radius())) } }) {
                val o = origin()
                val r = radius()
                drawCircle(glow.copy(alpha = 0.3f * arc()), r, o, style = Stroke(36.dp.toPx()))
                drawCircle(accent.copy(alpha = arc()), r, o, style = Stroke(6.dp.toPx()))
                drawCircle(Color.White.copy(alpha = arc()), r * 0.9f, o, style = Stroke(2.dp.toPx()))
            }
        }

        PageFx.CUBE -> graphicsLayer {
            val e = eased()
            val q = if (incoming) 1f - e else -e
            cameraDistance = 16f * density
            transformOrigin = TransformOrigin(if ((dir > 0) == incoming) 0f else 1f, 0.5f)
            rotationY = dir * 90f * q
            translationX = dir * size.width * q
            alpha = 1f - 0.5f * if (incoming) 1f - e else e
        }

        PageFx.FLIP -> graphicsLayer {
            val e = eased()
            cameraDistance = 18f * density
            rotationY = dir * 180f * if (incoming) e - 1f else e
            alpha = if ((e >= 0.5f) == incoming) 1f else 0f
            scaleX = 1f - 0.25f * arc(); scaleY = scaleX
        }

        PageFx.WARP -> graphicsLayer {
            val e = eased()
            scaleX = if (incoming) 0.4f + 0.6f * e else 1f + 1.6f * e; scaleY = scaleX
            alpha = if (incoming) e else (1f - e) * (1f - e)
            val blur = 14.dp.toPx() * if (incoming) 1f - e else e
            renderEffect = if (Build.VERSION.SDK_INT >= 31 && blur > 0.5f) BlurEffect(blur, blur, TileMode.Decal) else null
        }

        PageFx.VORTEX -> graphicsLayer {
            val e = eased()
            val v = if (incoming) e else 1f - e
            rotationZ = dir * 220f * if (incoming) e - 1f else e
            scaleX = v; scaleY = v
            alpha = v
        }

        PageFx.GENIE -> graphicsLayer {
            val e = eased()
            if (incoming) {
                alpha = e
                translationY = -(1f - e) * 80.dp.toPx()
                scaleX = 0.9f + 0.1f * e; scaleY = scaleX
            } else {
                transformOrigin = TransformOrigin(tabX, 1f)      // sucked into the tapped icon
                scaleX = 1f - (e * 1.5f).coerceAtMost(1f) * 0.98f
                scaleY = 1f - e * e
                alpha = 1f - e * e * e
            }
        }

        PageFx.JELLY -> graphicsLayer {
            val x = progress() - 1f
            val back = 1f + 2.7f * x * x * x + 1.7f * x * x           // overshoot
            if (incoming) {
                translationX = dir * size.width * (1f - back)
                scaleX = 1f + 0.2f * arc(); scaleY = 1f - 0.1f * arc()
            } else {
                translationX = -dir * size.width * 0.5f * eased()
                scaleX = 1f - 0.15f * eased(); scaleY = scaleX
                alpha = (1f - 2f * progress()).coerceAtLeast(0f)
            }
        }

        PageFx.SLASH -> drawWithContent {
            val w = size.width
            val h = size.height
            val gap = h * 0.75f * eased()
            val l = h * 0.65f
            val r = h * 0.35f
            if (incoming) {
                clipPath(polygon(Offset(0f, l - gap), Offset(w, r - gap), Offset(w, r + gap), Offset(0f, l + gap))) {
                    this@drawWithContent.drawContent()
                }
                for (s in floatArrayOf(-gap, gap)) {
                    drawLine(glow.copy(alpha = 0.4f * arc()), Offset(0f, l + s), Offset(w, r + s), 20.dp.toPx())
                    drawLine(Color.White.copy(alpha = arc()), Offset(0f, l + s), Offset(w, r + s), 3.dp.toPx())
                }
            } else {
                translate(top = -gap) {
                    clipPath(polygon(Offset.Zero, Offset(w, 0f), Offset(w, r), Offset(0f, l))) { this@drawWithContent.drawContent() }
                }
                translate(top = gap) {
                    clipPath(polygon(Offset(0f, l), Offset(w, r), Offset(w, h), Offset(0f, h))) { this@drawWithContent.drawContent() }
                }
            }
        }

        PageFx.BLINDS -> reveal(incoming, {
            Path().apply {
                val n = 9
                val w = size.width / n
                for (i in 0 until n) {
                    val k = if (dir > 0) i else n - 1 - i
                    val q = FastOutSlowInEasing.transform((progress() * 1.8f - 0.8f * k / (n - 1)).coerceIn(0f, 1f))
                    val cx = w * (i + 0.5f)
                    val half = (w / 2 + 1f) * q
                    addRect(Rect(cx - half, 0f, cx + half, size.height))
                }
            }
        })

        PageFx.DIAMONDS -> reveal(incoming, {
            Path().apply {
                val cell = size.width / 5
                val rows = (size.height / cell).toInt() + 1
                for (c in 0..5) for (row in 0..rows) {
                    val delay = (c + row).toFloat() / (5 + rows)
                    val q = FastOutSlowInEasing.transform((progress() * 2f - delay).coerceIn(0f, 1f))
                    if (q <= 0f) continue
                    val x = c * cell
                    val y = row * cell
                    val d = cell * 1.15f * q
                    addPath(polygon(Offset(x, y - d), Offset(x + d, y), Offset(x, y + d), Offset(x - d, y)))
                }
            }
        })

        PageFx.GLITCH -> drawWithContent {
            val p = progress()
            if ((p >= 0.5f) != incoming) return@drawWithContent
            val n = 12
            val band = size.height / n
            val step = (p * 16).toInt()
            for (i in 0 until n) {
                val dx = sin(i * 91.7f + step * 37.3f) * 70.dp.toPx() * arc()
                clipRect(top = i * band, bottom = (i + 1) * band) {
                    translate(left = dx) { this@drawWithContent.drawContent() }
                }
                if ((i + step) % 4 == 0) drawRect(
                    (if (i % 2 == 0) accent else glow).copy(alpha = 0.45f * arc()),
                    Offset(dx, i * band), androidx.compose.ui.geometry.Size(size.width, band * 0.18f)
                )
            }
        }

        PageFx.FADE, PageFx.RANDOM -> graphicsLayer { alpha = if (incoming) eased() else 1f - eased() }

        else -> particleFx(fx, incoming, accent, glow, progress)
    }
}
