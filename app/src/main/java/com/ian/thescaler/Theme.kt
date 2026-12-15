package com.ian.thescaler

import android.app.Activity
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

val Accents = listOf(
    "Lavender" to Color(0xFF7B6CF6),
    "Ocean" to Color(0xFF3E8BFF),
    "Rose" to Color(0xFFE85D9A),
    "Mint" to Color(0xFF1FAE95),
    "Peach" to Color(0xFFF0794A),
    "Slate" to Color(0xFF64748B),
)

val LocalDark = staticCompositionLocalOf { false }
val LocalGlass = staticCompositionLocalOf { 0.5f }
val LocalGradient = staticCompositionLocalOf { true }

private val Pink = Color(0xFFFF8FD0)

private fun buildScheme(accent: Color, dark: Boolean): ColorScheme =
    if (!dark) lightColorScheme(
        primary = accent, onPrimary = Color.White,
        primaryContainer = lerp(accent, Color.White, 0.82f),
        onPrimaryContainer = lerp(accent, Color.Black, 0.55f),
        secondaryContainer = lerp(accent, Color.White, 0.85f),
        onSecondaryContainer = lerp(accent, Color.Black, 0.5f),
        tertiary = lerp(accent, Pink, 0.55f), onTertiary = Color.White,
        background = lerp(accent, Color.White, 0.94f), onBackground = Color(0xFF1D1B2E),
        surface = Color.White, onSurface = Color(0xFF1D1B2E),
        surfaceVariant = lerp(accent, Color.White, 0.88f), onSurfaceVariant = Color(0xFF5B5873),
        outline = lerp(accent, Color.White, 0.55f), outlineVariant = lerp(accent, Color.White, 0.75f),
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
    )

@Composable
fun ScalerTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val sysDark = isSystemInDarkTheme()
    val dark = when (prefs.mode) { 0 -> sysDark; 2 -> true; else -> false }
    val accent = Accents[prefs.accent.coerceIn(0, Accents.lastIndex)].second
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

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    tint: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.glass(shape, tint, borderColor)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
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
                    .background(if (sel) cs.primary else Color.Transparent)
                    .clickable { onSelect(i) },
                Alignment.Center
            ) { Text(o, color = if (sel) cs.onPrimary else cs.onSurface, style = MaterialTheme.typography.labelLarge) }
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
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), content = content)
    }
}

/** Decorative ring used on the Home hero card. */
@Composable
fun Orb(modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            drawCircle(Brush.linearGradient(listOf(cs.primary, cs.tertiary)), r * 0.62f)
            drawCircle(Color.White.copy(alpha = 0.75f), r * 0.96f, style = Stroke(2.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.35f), r * 0.80f, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, 4.dp.toPx(), Offset(center.x - r * 0.68f, center.y - r * 0.45f))
            drawCircle(Color.White, 3.dp.toPx(), Offset(center.x + r * 0.55f, center.y + r * 0.62f))
        }
        Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

// ------------------------------------------------------------------ bottom bar

@Composable
private fun TabIcon(i: Int, tint: Color) {
    when (i) {
        0 -> Icon(Icons.Filled.Home, null, tint = tint)
        2 -> Icon(Icons.Filled.Settings, null, tint = tint)
        1 -> Canvas(Modifier.size(24.dp)) {           // clock = History
            val w = 2.2.dp.toPx()
            drawCircle(tint, size.minDimension / 2 - w / 2, style = Stroke(w))
            drawLine(tint, center, Offset(center.x, center.y - size.height * 0.28f), w, StrokeCap.Round)
            drawLine(tint, center, Offset(center.x + size.width * 0.20f, center.y + size.height * 0.10f), w, StrokeCap.Round)
        }
        else -> Canvas(Modifier.size(24.dp)) {        // half-filled circle = Theme
            val w = 2.2.dp.toPx()
            drawCircle(tint, size.minDimension / 2 - w / 2, style = Stroke(w))
            drawArc(tint, -90f, 180f, true, Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w))
        }
    }
}

@Composable
private fun NavItem(i: Int, selected: Boolean, label: String, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.fillMaxHeight().semantics { contentDescription = label }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        Alignment.Center
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(if (selected) cs.primaryContainer else Color.Transparent),
            Alignment.Center
        ) { TabIcon(i, if (selected) cs.primary else cs.onSurfaceVariant) }
    }
}

@Composable
private fun AddButton(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier.size(62.dp).alpha(if (enabled) 1f else 0.5f)
            .shadow(14.dp, CircleShape, ambientColor = cs.primary, spotColor = cs.primary)
            .background(Brush.linearGradient(listOf(lerp(cs.primary, Color.White, 0.30f), cs.primary, lerp(cs.primary, cs.tertiary, 0.7f))))
            .border(3.dp, Color.White.copy(alpha = 0.8f), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        Alignment.Center
    ) { Icon(Icons.Filled.Add, t("Choose photos"), tint = Color.White, modifier = Modifier.size(30.dp)) }
}

/** Home, History, [ + ], Settings, Theme. */
@Composable
fun BottomBar(tab: Int, onTab: (Int) -> Unit, onAdd: () -> Unit, addEnabled: Boolean, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val labels = listOf(t("Home"), t("History"), t("Settings"), t("Theme"))
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().height(66.dp).glass(RoundedCornerShape(33.dp), tint = cs.surface, alphaOverride = 0.94f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0..1) NavItem(i, tab == i, labels[i], Modifier.weight(1f)) { onTab(i) }
            Spacer(Modifier.width(76.dp))
            for (i in 2..3) NavItem(i, tab == i, labels[i], Modifier.weight(1f)) { onTab(i) }
        }
        AddButton(Modifier.align(Alignment.TopCenter).offset(y = (-14).dp), addEnabled, onAdd)
    }
}
