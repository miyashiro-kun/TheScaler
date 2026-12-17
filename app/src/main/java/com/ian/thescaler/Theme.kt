package com.ian.thescaler

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// ------------------------------------------------------------------ theme

/** Accent colour from the two theme sliders. */
fun accentColor(hue: Float, sat: Float): Color = Color.hsv(hue.coerceIn(0f, 360f), sat.coerceIn(0.2f, 1f), 0.9f)

val LocalDark = staticCompositionLocalOf { false }
val LocalGlass = staticCompositionLocalOf { 0.5f }
val LocalGradient = staticCompositionLocalOf { true }

private val Pink = Color(0xFFFF8FD0)

private fun buildScheme(accent: Color, dark: Boolean): ColorScheme =
    if (!dark) lightColorScheme(
        primary = accent, onPrimary = if (accent.luminance() > 0.45f) Color(0xFF1D1B2E) else Color.White,
        primaryContainer = lerp(accent, Color.White, 0.82f),
        onPrimaryContainer = lerp(accent, Color.Black, 0.55f),
        secondaryContainer = lerp(accent, Color.White, 0.85f),
        onSecondaryContainer = lerp(accent, Color.Black, 0.5f),
        tertiary = lerp(accent, Pink, 0.55f), onTertiary = Color.White,
        background = lerp(accent, Color.White, 0.94f), onBackground = Color(0xFF1D1B2E),
        surface = Color.White, onSurface = Color(0xFF1D1B2E),
        surfaceVariant = lerp(accent, Color.White, 0.88f), onSurfaceVariant = Color(0xFF5B5873),
        outline = lerp(accent, Color.White, 0.55f), outlineVariant = lerp(accent, Color.White, 0.75f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = lerp(accent, Color.White, 0.94f),
        surfaceContainer = lerp(accent, Color.White, 0.91f), surfaceContainerHigh = lerp(accent, Color.White, 0.88f),
        surfaceContainerHighest = lerp(accent, Color.White, 0.85f),
    ) else darkColorScheme(
        primary = lerp(accent, Color.White, 0.3f), onPrimary = Color(0xFF14102B),
        primaryContainer = lerp(accent, Color.Black, 0.55f),
        onPrimaryContainer = lerp(accent, Color.White, 0.8f),
        secondaryContainer = lerp(accent, Color.Black, 0.6f),
        onSecondaryContainer = lerp(accent, Color.White, 0.85f),
        tertiary = lerp(lerp(accent, Color.White, 0.3f), Pink, 0.5f), onTertiary = Color(0xFF14102B),
        background = lerp(accent, Color.Black, 0.88f), onBackground = Color(0xFFECE9FA),
        surface = lerp(accent, Color.Black, 0.82f), onSurface = Color(0xFFECE9FA),
        surfaceVariant = lerp(accent, Color.Black, 0.72f), onSurfaceVariant = Color(0xFFB9B5D0),
        outline = lerp(accent, Color.Black, 0.35f), outlineVariant = lerp(accent, Color.Black, 0.6f),
        surfaceContainerLowest = lerp(accent, Color.Black, 0.9f), surfaceContainerLow = lerp(accent, Color.Black, 0.85f),
        surfaceContainer = lerp(accent, Color.Black, 0.8f), surfaceContainerHigh = lerp(accent, Color.Black, 0.75f),
        surfaceContainerHighest = lerp(accent, Color.Black, 0.7f),
    )

@Composable
fun ScalerTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val dark = when (prefs.mode) { 0 -> sysDark; 2 -> true; else -> false }
    val accent = accentColor(prefs.hue, prefs.sat)
    val cs = if (prefs.dynamic && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else buildScheme(accent, dark)
    CompositionLocalProvider(
        LocalDark provides dark, LocalGlass provides prefs.glass, LocalGradient provides prefs.gradient
    ) { MaterialTheme(colorScheme = cs, content = content) }
}

/** Transparent system bars; icon colour follows the app theme, not the system theme. */
@Composable
fun SystemBarsEffect(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        window.isNavigationBarContrastEnforced = false
        val ctl = WindowCompat.getInsetsController(window, view)
        ctl.isAppearanceLightStatusBars = !dark
        ctl.isAppearanceLightNavigationBars = !dark
    }
}

// ------------------------------------------------------------------ background + glass

@Composable
fun AppBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = LocalDark.current
    val grad = LocalGradient.current
    val brush: Brush = if (grad) Brush.verticalGradient(
        listOf(
            lerp(cs.primary, cs.background, if (dark) 0.80f else 0.55f),
            lerp(cs.primary, cs.background, if (dark) 0.90f else 0.82f),
            cs.background,
        )
    ) else SolidColor(cs.background)
    Box(
        modifier.fillMaxSize().background(brush).drawBehind {
            if (grad) {
                val r = size.width * 0.75f
                val a = Offset(size.width * 0.95f, size.height * 0.10f)
                val b = Offset(size.width * 0.02f, size.height * 0.58f)
                drawCircle(
                    Brush.radialGradient(listOf(cs.tertiary.copy(alpha = if (dark) 0.18f else 0.40f), Color.Transparent), a, r), r, a
                )
                drawCircle(
                    Brush.radialGradient(listOf(cs.primary.copy(alpha = 0.22f), Color.Transparent), b, r), r, b
                )
            }
        },
        content = content
    )
}

/** Frosted-glass look: translucent gradient fill plus a light edge. */
@Composable
fun Modifier.glass(
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color? = null,
    borderColor: Color? = null,
    alphaOverride: Float? = null,
): Modifier {
    val dark = LocalDark.current
    val t = LocalGlass.current
    val top = alphaOverride ?: if (dark) 0.20f - 0.12f * t else 0.92f - 0.50f * t
    val bottom = alphaOverride ?: if (dark) 0.10f - 0.06f * t else 0.72f - 0.46f * t
    val base = tint ?: Color.White
    val line = borderColor ?: if (dark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.85f)
    val brush = Brush.verticalGradient(listOf(base.copy(alpha = top), base.copy(alpha = bottom)))
    return this.clip(shape).background(brush).border(if (borderColor != null) 2.dp else 1.dp, line, shape)
}

/** Springy press feedback, in the spirit of Material 3 Expressive. */
@Composable
fun Modifier.pressScale(src: MutableInteractionSource, to: Float = 0.97f): Modifier {
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) to else 1f, spring(0.55f, 420f), label = "press")
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

private val entered = mutableSetOf<Int>()

/** Fade + slide-up, once per app run. */
@Composable
fun Modifier.enterAnim(delayMs: Int = 0): Modifier {
    val p = remember { Animatable(if (delayMs in entered) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (delayMs !in entered) { delay(delayMs.toLong()); p.animateTo(1f, spring(0.8f, 220f)); entered.add(delayMs) }
    }
    return this.graphicsLayer { alpha = p.value.coerceIn(0f, 1f); translationY = (1f - p.value) * 36.dp.toPx() }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    Column(
        modifier.then(if (onClick != null) Modifier.pressScale(src) else Modifier)
            .glass(shape, tint, borderColor)
            .then(if (onClick != null) Modifier.clickable(interactionSource = src, indication = LocalIndication.current, onClick = onClick) else Modifier),
        content = content
    )
}

// ------------------------------------------------------------------ small components

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
            color = MaterialTheme.colorScheme.onBackground
        )
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SectionTitle(t: String, modifier: Modifier = Modifier) =
    Text(t, modifier, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = MaterialTheme.colorScheme.onBackground)

@Composable
fun SmallLabel(t: String) =
    Text(t, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.height(54.dp).alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(27.dp))
            .background(Brush.horizontalGradient(listOf(cs.primary, lerp(cs.primary, cs.tertiary, 0.6f))))
            .clickable(enabled = enabled, onClick = onClick),
        Alignment.Center
    ) {
        Text(text, color = cs.onPrimary, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
    }
}

@Composable
fun GlassIconButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier.size(44.dp).alpha(if (enabled) 1f else 0.4f).glass(CircleShape).clickable(enabled = enabled, onClick = onClick),
        Alignment.Center
    ) { content() }
}

@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(4.dp)) {
        options.forEachIndexed { i, o ->
            val sel = i == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(18.dp))
                    .background(animateColorAsState(if (sel) cs.primary else Color.Transparent, tween(220), label = "segBg").value)
                    .clickable { onSelect(i) },
                Alignment.Center
            ) {
                Text(
                    o, color = animateColorAsState(if (sel) cs.onPrimary else cs.onSurface, tween(220), label = "segFg").value,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
fun TopRow(title: String, onBack: () -> Unit, backEnabled: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassIconButton(onBack, enabled = backEnabled) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back"), tint = cs.onSurface) }
        Text(
            title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onBackground,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
        )
        actions()
    }
}

/** Full-screen layer (editor, result, viewer) that blocks touches to what is underneath. */
@Composable
fun Overlay(content: @Composable ColumnScope.() -> Unit) {
    AppBackground(Modifier.pointerInput(Unit) {}) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().displayCutoutPadding(), content = content)
    }
}

// ------------------------------------------------------------------ colour slider

/** Slider whose track is a colour gradient (hue rainbow, saturation ramp...). */
@Composable
fun ColorSlider(
    value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>,
    track: Brush, thumbColor: Color, label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val thumb = 30.dp
    val thumbPx = with(density) { thumb.toPx() }
    var widthPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val change by rememberUpdatedState(onChange)
    val frac = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    val thumbScale by animateFloatAsState(if (dragging) 1.25f else 1f, spring(0.5f, 500f), label = "thumb")

    fun pick(x: Float, w: Float) {
        val f = ((x - thumbPx / 2) / (w - thumbPx).coerceAtLeast(1f)).coerceIn(0f, 1f)
        change(range.start + f * (range.endInclusive - range.start))
    }

    Box(
        modifier.fillMaxWidth().height(40.dp).alpha(if (enabled) 1f else 0.4f)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .semantics { contentDescription = label }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = { pick(it.x, size.width.toFloat()); dragging = true; tryAwaitRelease(); dragging = false })
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false }
                ) { ch, _ -> pick(ch.position.x, size.width.toFloat()) }
            },
        Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(8.dp)).background(track))
        Box(
            Modifier.offset { IntOffset(((widthPx - thumbPx) * frac).roundToInt(), 0) }
                .size(thumb).graphicsLayer { scaleX = thumbScale; scaleY = thumbScale }
                .shadow(4.dp, CircleShape).clip(CircleShape).background(Color.White).padding(4.dp).clip(CircleShape).background(thumbColor)
        )
    }
}

/** Hue + intensity picker built from two [ColorSlider]s, with a live preview. */
@Composable
fun AccentPicker(hue: Float, sat: Float, onHue: (Float) -> Unit, onSat: (Float) -> Unit, enabled: Boolean) {
    val cs = MaterialTheme.colorScheme
    val accent = accentColor(hue, sat)
    val rainbow = remember { Brush.horizontalGradient((0..12).map { Color.hsv(it * 30f, 0.75f, 0.92f) }) }
    val satTrack = remember(hue) { Brush.horizontalGradient(listOf(Color.hsv(hue, 0.2f, 0.9f), Color.hsv(hue, 1f, 0.9f))) }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.alpha(if (enabled) 1f else 0.4f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(accent))
            Column {
                Text("#%06X".format(accent.toArgb() and 0xFFFFFF), style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                Text("${hue.roundToInt()}°  ·  ${(sat * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
        SmallLabel(t("Hue"))
        ColorSlider(hue, onHue, 0f..360f, rainbow, Color.hsv(hue, 0.75f, 0.92f), t("Hue"), enabled = enabled)
        SmallLabel(t("Intensity"))
        ColorSlider(sat, onSat, 0.2f..1f, satTrack, accent, t("Intensity"), enabled = enabled)
    }
}

// ------------------------------------------------------------------ animated hero orb

/** Hero decoration: orbiting dots, a pulse ring and a centre that breathes and morphs. */
@Composable
fun Orb(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val tr = rememberInfiniteTransition(label = "orb")
    val spin by tr.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "spin")
    val spinBack by tr.animateFloat(360f, 0f, infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "spinBack")
    val ping by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing)), label = "ping")
    val morph by tr.animateFloat(50f, 34f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "morph")
    val breathe by tr.animateFloat(1f, 1.07f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(Color.White.copy(alpha = 0.75f), r * 0.96f, style = Stroke(2.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.35f), r * 0.80f, style = Stroke(1.dp.toPx()))
            // expanding pulse
            drawCircle(cs.primary.copy(alpha = 0.45f * (1f - ping)), r * (0.62f + 0.34f * ping), style = Stroke(2.dp.toPx()))
            // orbiting dots
            val a1 = (spin - 146f) * (PI / 180.0)
            val a2 = (spinBack + 48f) * (PI / 180.0)
            drawCircle(Color.White, 4.dp.toPx(), Offset(center.x + r * 0.96f * cos(a1).toFloat(), center.y + r * 0.96f * sin(a1).toFloat()))
            drawCircle(Color.White, 3.dp.toPx(), Offset(center.x + r * 0.80f * cos(a2).toFloat(), center.y + r * 0.80f * sin(a2).toFloat()))
        }
        Box(
            Modifier.fillMaxSize(0.62f)
                .graphicsLayer { rotationZ = spin * 0.5f; scaleX = breathe; scaleY = breathe }
                .clip(RoundedCornerShape(percent = morph.toInt()))
                .background(Brush.linearGradient(listOf(cs.primary, cs.tertiary)))
        )
        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

// ------------------------------------------------------------------ bottom bar

@Composable
private fun TabIcon(i: Int, tint: Color, anim: () -> Float) {
    when (i) {
        0 -> Icon(Icons.Filled.Home, null, tint = tint, modifier = Modifier.graphicsLayer {
            translationY = -sin(anim() * PI).toFloat() * 5.dp.toPx()            // little hop
        })
        2 -> Icon(Icons.Filled.Settings, null, tint = tint, modifier = Modifier.graphicsLayer { rotationZ = anim() * 90f })  // gear turns
        1 -> Canvas(Modifier.size(24.dp)) {           // clock = History, hand sweeps a full turn
            val w = 2.2.dp.toPx()
            drawCircle(tint, size.minDimension / 2 - w / 2, style = Stroke(w))
            drawLine(tint, center, Offset(center.x, center.y - size.height * 0.28f), w, StrokeCap.Round)
            val ang = (anim() * 360f + 120f) * (PI / 180.0)
            val len = size.width * 0.22f
            drawLine(tint, center, Offset(center.x + len * cos(ang).toFloat(), center.y + len * sin(ang).toFloat()), w, StrokeCap.Round)
        }
        else -> Canvas(Modifier.size(24.dp).graphicsLayer { rotationZ = anim() * 360f }) {   // half-filled circle = Theme, spins
            val w = 2.2.dp.toPx()
            drawCircle(tint, size.minDimension / 2 - w / 2, style = Stroke(w))
            drawArc(tint, -90f, 180f, true, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w))
        }
    }
}

/** Material 3 style destination: pill indicator that grows from the centre, icon with a bouncy one-shot animation, label. */
@Composable
private fun NavItem(i: Int, selected: Boolean, label: String, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    var trig by remember { mutableIntStateOf(0) }
    val pop = remember { Animatable(1f) }
    val prog = remember { Animatable(0f) }
    LaunchedEffect(selected, trig) {
        if (selected) {
            launch { pop.snapTo(0.65f); pop.animateTo(1f, spring(0.35f, Spring.StiffnessMedium)) }
            launch { prog.snapTo(0f); prog.animateTo(1f, tween(600, easing = FastOutSlowInEasing)) }
        } else { prog.snapTo(0f); pop.snapTo(1f) }
    }
    val ind by animateFloatAsState(if (selected) 1f else 0f, spring(0.75f, Spring.StiffnessMediumLow), label = "ind")
    val pillPress by animateFloatAsState(if (pressed) 0.92f else 1f, spring(0.6f, 500f), label = "pillPress")
    val iconTint by animateColorAsState(if (selected) cs.onSecondaryContainer else cs.onSurfaceVariant, tween(200), label = "tint")
    val labelTint by animateColorAsState(if (selected) cs.onSurface else cs.onSurfaceVariant, tween(200), label = "labelTint")
    Column(
        modifier.fillMaxHeight().semantics { contentDescription = label }
            .clickable(interactionSource = src, indication = null) { trig++; onClick() },
        Arrangement.Center, Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.width(64.dp).height(32.dp).graphicsLayer { scaleX = pillPress; scaleY = pillPress },
            Alignment.Center
        ) {
            Box(
                Modifier.matchParentSize().graphicsLayer { scaleX = ind; alpha = ind }
                    .clip(RoundedCornerShape(16.dp)).background(cs.secondaryContainer)
            )
            if (pressed && !selected) Box(Modifier.matchParentSize().clip(RoundedCornerShape(16.dp)).background(cs.onSurface.copy(alpha = 0.10f)))
            Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) { TabIcon(i, iconTint) { prog.value } }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label, maxLines = 1, color = labelTint,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        )
    }
}

@Composable
private fun AddButton(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.88f else 1f, spring(0.5f, 500f), label = "fabScale")
    val rot by animateFloatAsState(if (pressed) 90f else 0f, spring(0.6f, 300f), label = "fabRot")
    val corner by animateDpAsState(if (pressed) 32.dp else 22.dp, spring(0.7f, 400f), label = "fabCorner")   // squircle -> circle
    val shape = RoundedCornerShape(corner)
    Box(
        modifier.size(64.dp).alpha(if (enabled) 1f else 0.5f).graphicsLayer { scaleX = sc; scaleY = sc }
            .shadow(10.dp, shape, ambientColor = cs.primary, spotColor = cs.primary)
            .clip(shape)
            .background(Brush.linearGradient(listOf(lerp(cs.primary, Color.White, 0.20f), cs.primary, lerp(cs.primary, cs.tertiary, 0.7f))))
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        Alignment.Center
    ) {
        Icon(
            Icons.Filled.Add, t("Choose photos"), tint = cs.onPrimary,
            modifier = Modifier.size(30.dp).graphicsLayer { rotationZ = rot }
        )
    }
}

/** Home, History, [ + ], Settings, Theme. Full-width Material 3 bar, flush with the left, right and bottom edges. */
@Composable
fun BottomBar(tab: Int, onTab: (Int) -> Unit, onAdd: () -> Unit, addEnabled: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val labels = listOf(t("Home"), t("History"), t("Settings"), t("Theme"))
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().shadow(8.dp).background(cs.surfaceContainer)) {
            Row(Modifier.fillMaxWidth().height(80.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in 0..1) NavItem(i, tab == i, labels[i], Modifier.weight(1f)) { onTab(i) }
                Spacer(Modifier.width(80.dp))
                for (i in 2..3) NavItem(i, tab == i, labels[i], Modifier.weight(1f)) { onTab(i) }
            }
            // The bar runs under the system navigation bar instead of floating above it.
            Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
        AddButton(Modifier.align(Alignment.TopCenter).offset(y = (-24).dp), addEnabled, onAdd)
    }
}
