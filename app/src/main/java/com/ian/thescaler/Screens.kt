package com.ian.thescaler

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val Orbs = listOf(
    0xFFB9ABFFL to 0xFF7B6CF6L, 0xFFFFC3E1L to 0xFFE85D9AL, 0xFF9FE7D8L to 0xFF1FAE95L,
    0xFFFFD2B3L to 0xFFF0794AL, 0xFFA9CCFFL to 0xFF3E8BFFL, 0xFFD9C2FFL to 0xFFA25BEAL,
    0xFFCFD8E6L to 0xFF64748BL,
)

// ------------------------------------------------------------------ Home

@Composable
fun ModelCard(m: Model, index: Int, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dark = LocalDark.current
    val (light, strong) = Orbs[index % Orbs.size]
    GlassCard(
        Modifier.width(170.dp).height(136.dp),
        tint = if (selected) (if (dark) cs.primary else cs.primaryContainer) else null,
        borderColor = if (selected) cs.primary else null,
        onClick = onClick
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.size(64.dp).align(Alignment.TopEnd).offset(x = 14.dp, y = (-14).dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(light), Color(strong))))
            )
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.fillMaxWidth(0.72f)) {
                    Text(
                        m.label.removeSuffix(" (custom)"), maxLines = 2, color = cs.onSurface,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(DESC[m.id]?.let { t(it) } ?: if (m.kind == Kind.ONNX) t("Custom ONNX model") else t("Custom model"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        when (m.kind) { Kind.CLASSIC -> "Auto"; Kind.ONNX -> "ONNX"; else -> "${m.scale}×" }, color = cs.primary, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.background(cs.primary.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    if (selected) Icon(Icons.Filled.CheckCircle, t("Selected"), tint = cs.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Avatar + name. Tap to change the photo or the name. */
@Composable
fun ProfileHeader(prefs: Prefs) {
    val c = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    val has = prefs.profileHasImage
    val rev = prefs.profileRev
    val photo by produceState<Bitmap?>(null, has, rev) {
        value = if (!has) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(profileFile(c).path) }.getOrNull()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { saveProfileImage(c, uri) }
            if (ok) prefs.updateProfileImage(true) else Toast.makeText(c, t("Couldn't use that image"), Toast.LENGTH_SHORT).show()
        }
    }
    val customized = has || prefs.profileName != DEFAULT_PROFILE_NAME

    Box(Modifier.padding(horizontal = 20.dp)) {
        Row(
            Modifier.clip(RoundedCornerShape(24.dp)).clickable { menu = true },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Brush.linearGradient(listOf(cs.primary, cs.tertiary))),
                Alignment.Center
            ) {
                val bmp = photo
                if (bmp != null) Image(
                    remember(bmp) { bmp.asImageBitmap() }, t("Profile photo"),
                    Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop
                ) else Text(
                    if (prefs.profileName == DEFAULT_PROFILE_NAME) "S" else prefs.profileName.firstOrNull()?.uppercase() ?: "S",
                    color = cs.onPrimary, fontWeight = FontWeight.Bold
                )
            }
            Text(
                prefs.profileName, Modifier.padding(end = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium, color = cs.onSurfaceVariant
            )
        }
        DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp)) {
            DropdownMenuItem(
                { Text(t("Change photo")) }, { menu = false; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                leadingIcon = { Icon(Icons.Filled.AccountCircle, null) }
            )
            DropdownMenuItem(
                { Text(t("Change name")) }, { menu = false; rename = true },
                leadingIcon = { Icon(Icons.Filled.Edit, null) }
            )
            if (customized) DropdownMenuItem(
                { Text(t("Reset profile")) },
                { menu = false; deleteProfileImage(c); prefs.updateProfileImage(false); prefs.updateProfileName(DEFAULT_PROFILE_NAME) },
                leadingIcon = { Icon(Icons.Filled.Refresh, null) }
            )
        }
    }

    if (rename) {
        var text by remember { mutableStateOf(prefs.profileName) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text(t("Change name")) },
            text = {
                OutlinedTextField(
                    text, { text = it.take(24) }, singleLine = true, label = { Text(t("Display name")) },
                    supportingText = { Text(t("Leave empty to restore \"%s\"", DEFAULT_PROFILE_NAME)) }
                )
            },
            confirmButton = { TextButton({ prefs.updateProfileName(text); rename = false }) { Text(t("Save")) } },
            dismissButton = { TextButton({ rename = false }) { Text(t("Cancel")) } }
        )
    }
}

@Composable
fun HomeScreen(
    prefs: Prefs, models: List<Model>, selected: Model, onSelect: (Model) -> Unit, onPick: () -> Unit,
    onOpen: (Item) -> Unit, onSeeAll: () -> Unit, refresh: Int, bottomSpace: Dp,
) {
    val cs = MaterialTheme.colorScheme
    val recent = rememberUpscaled(refresh, 10)
    val land = isLandscape()

    // Left side in landscape: who you are and the big "choose photos" card.
    val intro: @Composable ColumnScope.() -> Unit = {
        ProfileHeader(prefs)
        Text(
            t("Make your photos\nsharper"), Modifier.padding(horizontal = 20.dp).enterAnim(0), color = cs.onBackground,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.SemiBold)
        )
        GlassCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth().enterAnim(90), RoundedCornerShape(32.dp), onClick = onPick) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t("Choose photos"), color = cs.onSurface, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold))
                    Text(t("JPG, PNG or WEBP. Pick several for a batch."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    Text(t("Model: %s", selected.label.removeSuffix(" (custom)")), style = MaterialTheme.typography.labelLarge, color = cs.primary)
                }
                Orb(Modifier.size(92.dp))
            }
        }
    }
    // Right side in landscape: models and recent projects.
    val lists: @Composable ColumnScope.() -> Unit = {
        SectionTitle(t("Models"), Modifier.padding(horizontal = 20.dp))
        Row(
            Modifier.enterAnim(180).horizontalScroll(LocalUiState.current.modelScroll).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            models.forEachIndexed { i, m -> ModelCard(m, i, m.id == selected.id) { onSelect(m) } }
        }
        Row(
            Modifier.padding(start = 20.dp, end = 12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            SectionTitle(t("Recent projects"))
            if (recent.isNotEmpty()) TextButton(onSeeAll) { Text(t("See all")) }
        }
        if (recent.isEmpty()) {
            GlassCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                Text(t("Nothing upscaled yet. Tap + to start."), Modifier.padding(20.dp), color = cs.onSurfaceVariant)
            }
        } else {
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(recent) { Thumb(it, Modifier.size(130.dp), onOpen) }
            }
        }
    }

    if (land) {
        Row(Modifier.fillMaxSize().padding(top = 12.dp)) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(18.dp), content = intro
            )
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(LocalUiState.current.homeScroll).padding(bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(18.dp), content = lists
            )
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(LocalUiState.current.homeScroll).padding(top = 12.dp, bottom = bottomSpace),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) { intro(); lists() }
    }
}

// ------------------------------------------------------------------ History

@Composable
fun HistoryScreen(onOpen: (Item) -> Unit, refresh: Int, bottomSpace: Dp, onChanged: () -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val list = rememberUpscaled(refresh, 500)
    var selected by remember { mutableStateOf(setOf<String>()) }       // uri strings of the chosen images
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(list) { val ids = list.map { it.uri.toString() }.toSet(); selected = selected.intersect(ids) }
    val selecting = selected.isNotEmpty()
    val chosen = list.filter { it.uri.toString() in selected }
    BackHandler(selecting) { selected = emptySet() }
    fun toggle(item: Item) {
        val k = item.uri.toString()
        selected = if (k in selected) selected - k else selected + k
    }
    val land = isLandscape()
    val header: @Composable () -> Unit = {
        if (selecting) {
            TopRow(t("%d selected", selected.size), { selected = emptySet() }) {
                GlassIconButton({ selected = list.map { it.uri.toString() }.toSet() }) { Icon(Icons.Filled.CheckCircle, t("Select all"), tint = cs.onSurface) }
                GlassIconButton({ shareItems(ctx, chosen) }) { Icon(Icons.Filled.Share, t("Share"), tint = cs.onSurface) }
                GlassIconButton({ confirm = true }) { Icon(Icons.Filled.Delete, t("Delete"), tint = cs.onSurface) }
            }
        } else ScreenTitle(
            t("History"), t(if (list.size == 1) "%d upscaled image" else "%d upscaled images", list.size),
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp)
        )
    }
    val gridContent: @Composable (Modifier) -> Unit = { mod ->
        if (list.isEmpty()) {
            GlassCard(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                Text(t("No upscaled images yet. Tap + to choose photos."), Modifier.padding(20.dp), color = cs.onSurfaceVariant)
            }
        } else {
            // Masonry: columns of different-height tiles, each following its image's aspect ratio.
            LazyVerticalStaggeredGrid(
                StaggeredGridCells.Adaptive(150.dp), mod, state = LocalUiState.current.historyGrid,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomSpace),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalItemSpacing = 10.dp
            ) {
                items(list.size, key = { list[it].uri.toString() }) { i ->
                    val item = list[i]
                    val ratio = if (item.width > 0 && item.height > 0) (item.width.toFloat() / item.height).coerceIn(0.6f, 1.7f) else 1f
                    Thumb(
                        item, Modifier.fillMaxWidth(), { if (selecting) toggle(it) else onOpen(it) }, ratio, 24.dp,
                        selectMode = selecting, selected = item.uri.toString() in selected, onLongPress = { toggle(item) }
                    )
                }
            }
        }
    }
    if (land) {
        // Landscape: title and selection actions on the left, the picture grid on the right.
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(0.36f).fillMaxHeight()) { header() }
            Box(Modifier.weight(0.64f).fillMaxHeight()) { gridContent(Modifier.fillMaxSize()) }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            header()
            gridContent(Modifier.fillMaxWidth().weight(1f))
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t(if (chosen.size == 1) "Delete this image?" else "Delete %d images?", chosen.size)) },
        text = { Text(t(if (chosen.size == 1) "It will be removed from your gallery and can't be restored." else "They will be removed from your gallery and can't be restored.")) },
        confirmButton = {
            TextButton({
                confirm = false
                val doomed = chosen
                selected = emptySet()
                scope.launch { withContext(Dispatchers.IO) { deleteItems(c, doomed) }; onChanged() }
            }) { Text(t("Delete")) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(t("Cancel")) } }
    )
}

// ------------------------------------------------------------------ Settings

@Composable
fun SettingsScreen(
    prefs: Prefs, models: List<Model>, selected: Model, onSelect: (Model) -> Unit,
    onImport: () -> Unit, onDelete: (Model) -> Unit, message: String, busy: Boolean, bottomSpace: Dp,
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "" }
    val land = isLandscape()
    val left: @Composable ColumnScope.() -> Unit = {

        SectionTitle(t("Models"))
        GlassCard(Modifier.fillMaxWidth()) {
            models.forEach { m ->
                ListItem(
                    headlineContent = { Text(m.label) },
                    supportingContent = { Text(DESC[m.id]?.let { t(it) } ?: if (m.kind == Kind.ONNX) t("Custom ONNX model") else t("Custom model, %d×", m.scale)) },
                    leadingContent = { RadioButton(m.id == selected.id, { onSelect(m) }) },
                    trailingContent = {
                        if (m.custom) IconButton({ onDelete(m) }, enabled = !busy) { Icon(Icons.Filled.Delete, t("Delete model")) }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onSelect(m) }
                )
            }
            FilledTonalButton(onImport, Modifier.padding(16.dp).fillMaxWidth(), enabled = !busy) { Text(t("Import custom model (.param + .bin or .onnx)")) }
            Text(
                t("For models that are not 4×, put x2 or 2x in the file name. %s", message),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
        }

        SectionTitle(t("Performance"))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Tile size: %d", prefs.tile.toInt()), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(t("Lower values use less memory but are slower."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Slider(prefs.tile, { prefs.updateTile(it) }, valueRange = 50f..400f, steps = 6)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("TTA mode"), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(t("Better quality, about 8× slower"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Switch(prefs.tta, { prefs.updateTta(it) })
                }
            }
        }
    }
    val right: @Composable ColumnScope.() -> Unit = {
        SectionTitle(t("Output"))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallLabel(t("Default scale"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4).forEach { FilterChip(prefs.outScale == it, { prefs.updateOutScale(it) }, { Text(if (it == 4) t("4× (best)") else "$it×") }) }
                }
                SmallLabel(t("Default format"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PNG", "JPG", "WEBP").forEach { FilterChip(prefs.format == it, { prefs.updateFormat(it) }, { Text(it) }) }
                }
                if (prefs.format != "PNG") {
                    SmallLabel(t("Quality: %d%%", prefs.quality.toInt()))
                    Slider(prefs.quality, { prefs.updateQuality(it) }, valueRange = 50f..100f)
                }
            }
        }

        SectionTitle(t("Page transition"))
        GlassCard(Modifier.fillMaxWidth()) {
            var menu by remember { mutableStateOf(false) }
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Animation when switching tabs"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                Box {
                    OutlinedButton({ menu = true }, Modifier.fillMaxWidth()) { Text(t(prefs.pageFx.label) + "  ▾") }
                    DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(18.dp)) {
                        PageFx.entries.forEach { fx ->
                            DropdownMenuItem(
                                text = { Text(t(fx.label)) },
                                onClick = { prefs.updatePageFx(fx); menu = false },
                                trailingIcon = { if (fx == prefs.pageFx) Icon(Icons.Filled.Check, t("Selected"), tint = cs.primary) }
                            )
                        }
                    }
                }
            }
        }

        SectionTitle(t("Language"))
        GlassCard(Modifier.fillMaxWidth()) {
            Text(
                t("Choose the app language"), Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
            I18n.languages.forEach { (code, name) ->
                ListItem(
                    headlineContent = { Text(name) },
                    leadingContent = { RadioButton(prefs.lang == code, { prefs.updateLang(code) }) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { prefs.updateLang(code) }
                )
            }
        }

        SectionTitle(t("About"))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t("The Scaler %s", version), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(
                    t("Unofficial port based on Upscayl (AGPL-3.0). Engine: upscayl-ncnn, Real-ESRGAN and ncnn."),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                TextButton({ ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/miyashiro-kun/TheScaler"))) }) {
                    Text(t("Source code"))
                }
            }
        }

        SectionTitle(t("Updates"))
        UpdateCard()
    }
    if (land) {
        // Landscape: models and performance on the left, everything else on the right.
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(LocalUiState.current.settingsScroll)
                    .padding(start = 20.dp, end = 10.dp).padding(top = 12.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ScreenTitle(t("Settings"), t("Models and performance"))
                left()
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 20.dp).padding(top = 12.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(14.dp), content = right
            )
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(LocalUiState.current.settingsScroll).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = bottomSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ScreenTitle(t("Settings"), t("Models and performance"))
            left()
            right()
        }
    }
}

// ------------------------------------------------------------------ Theme

@Composable
fun ThemeScreen(prefs: Prefs, bottomSpace: Dp) {
    val cs = MaterialTheme.colorScheme
    val canDynamic = Build.VERSION.SDK_INT >= 31
    val dyn = prefs.dynamic && canDynamic
    val land = isLandscape()
    val left: @Composable ColumnScope.() -> Unit = {

        SectionTitle(t("Mode"))
        Segmented(listOf(t("System"), t("Light"), t("Dark")), prefs.mode, { prefs.updateMode(it) })

        SectionTitle(t("Accent color"))
        GlassCard(Modifier.fillMaxWidth()) {
            AccentPicker(prefs.hue, prefs.sat, { prefs.updateHue(it) }, { prefs.updateSat(it) }, enabled = !dyn)
            if (canDynamic) Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Material You colors"), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                    Text(t("Use your wallpaper colors (Android 12+)"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                Switch(prefs.dynamic, { prefs.updateDynamic(it) })
            }
        }
    }
    val right: @Composable ColumnScope.() -> Unit = {
        SectionTitle(t("Look"))
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Card transparency"), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Slider(prefs.glass, { prefs.updateGlass(it) }, valueRange = 0f..1f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Gradient background"), style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        Text(t("Turn off for a plain background"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    Switch(prefs.gradient, { prefs.updateGradient(it) })
                }
            }
        }
        TextButton({ prefs.resetTheme() }) { Text(t("Reset theme")) }
    }
    if (land) {
        // Landscape: mode and accent colour on the left, look and reset on the right.
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(LocalUiState.current.themeScroll)
                    .padding(start = 20.dp, end = 10.dp).padding(top = 12.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ScreenTitle(t("Theme"), t("Make it yours"))
                left()
            }
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = 10.dp, end = 20.dp).padding(top = 12.dp, bottom = bottomSpace),
                verticalArrangement = Arrangement.spacedBy(14.dp), content = right
            )
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(LocalUiState.current.themeScroll).padding(horizontal = 20.dp).padding(top = 12.dp, bottom = bottomSpace),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            ScreenTitle(t("Theme"), t("Make it yours"))
            left()
            right()
        }
    }
}

// ------------------------------------------------------------------ Editor and Result

/** True when the screen is wider than tall: screens then split into a left and a right side. */
@Composable
fun isLandscape(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE


@Composable
fun EditorScreen(
    count: Int, before: Bitmap?, srcW: Int, srcH: Int, models: List<Model>, model: Model, onModel: (Model) -> Unit,
    activePresetId: String?, onPreset: (Preset) -> Unit,
    outScale: Int, onScale: (Int) -> Unit,
    targetMode: Int, onTargetMode: (Int) -> Unit, targetPx: Int, onTargetPx: (Int) -> Unit,
    sharp: Float, onSharp: (Float) -> Unit,
    busy: Boolean, message: String,
    upscaling: Boolean, onCancel: () -> Unit,
    onBack: () -> Unit, onReset: () -> Unit, onUpscale: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val land = isLandscape()
    val top: @Composable () -> Unit = {
        TopRow(if (count > 1) t("%d images", count) else t("Edit"), onBack, !busy) {
            TextButton(onReset, enabled = !busy) { Text(t("Reset")) }
        }
    }
    val action: @Composable () -> Unit = {
        PrimaryButton(t("Upscale now"), Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && before != null, onClick = onUpscale)
    }
    // Progress, output size, preset and model: the settings half of the screen.
    val body: @Composable ColumnScope.() -> Unit = {
        // Progress sits right under the preview so it is visible even with a very tall image.
        if (busy) GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (message.isNotEmpty()) Text(message, color = cs.onSurface, style = MaterialTheme.typography.bodyMedium)
                WavyProgress()
                if (upscaling) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    OutlinedButton(onCancel) { Text(t("Cancel")) }
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallLabel(t("Output size"))
                Segmented(listOf(t("Scale"), t("Width"), t("Longest side")), targetMode, { if (!busy) onTargetMode(it) })
                if (targetMode == T_SCALE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 4).forEach { FilterChip(outScale == it, { onScale(it) }, { Text(if (it == 4) t("4× (best)") else "$it×") }, enabled = !busy) }
                    }
                } else {
                    // Typed text is kept locally so the cursor does not jump; only valid numbers reach the settings.
                    var text by remember { mutableStateOf(targetPx.toString()) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1280, 1920, 2560, 3840).forEach {
                            FilterChip(targetPx == it, { text = it.toString(); onTargetPx(it) }, { Text("$it px") }, enabled = !busy)
                        }
                    }
                    OutlinedTextField(
                        text, { v ->
                            text = v.filter(Char::isDigit).take(5)
                            text.toIntOrNull()?.takeIf { it >= 16 }?.let(onTargetPx)
                        },
                        Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                        label = { Text(t("Size in pixels")) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                if (srcW > 0 && srcH > 0) {
                    val r = outputSize(srcW, srcH, targetMode, outScale, targetPx)
                    Text(
                        t("Result: %d × %d", r.w, r.h),
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                    )
                    if (r.limited) Text(
                        t("Limited to 4× the size of the image."),
                        style = MaterialTheme.typography.bodySmall, color = cs.primary
                    )
                    if (r.capped) Text(
                        t("Limited to %d MP to protect memory.", MAX_OUT_PIXELS / 1_000_000),
                        style = MaterialTheme.typography.bodySmall, color = cs.primary
                    )
                }
                SmallLabel(t("Preset"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.forEach { FilterChip(it.id == activePresetId, { onPreset(it) }, { Text(t(it.label)) }, enabled = !busy) }
                }
                PRESETS.firstOrNull { it.id == activePresetId }?.let {
                    Text(t(it.desc), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                SmallLabel(t("Model"))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    models.forEach { FilterChip(it.id == model.id, { onModel(it) }, { Text(it.label.removeSuffix(" (custom)")) }, enabled = !busy) }
                }
                if (model.kind == Kind.CLASSIC) {
                    SmallLabel(t("Sharpness: %d%%", (sharp * 100).toInt()))
                    Slider(sharp, onSharp, valueRange = 0f..2f, enabled = !busy)
                }
            }
        }
        if (!busy && message.isNotEmpty()) Text(message, color = cs.onSurfaceVariant)
    }
    if (land) {
        // Landscape: the picture fills the left side, everything else sits on the right.
        Row(Modifier.fillMaxSize().padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp).glass(RoundedCornerShape(26.dp)).padding(6.dp), Alignment.Center) {
                if (before != null) {
                    Image(
                        remember(before) { before.asImageBitmap() }, t("Selected image"),
                        Modifier.fillMaxSize().clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Fit
                    )
                } else LinearProgressIndicator(Modifier.fillMaxWidth(0.6f))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                top()
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp), content = body
                )
                action()
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            top()
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(26.dp)).padding(6.dp), Alignment.Center) {
                    if (before != null) {
                        Image(
                            remember(before) { before.asImageBitmap() }, t("Selected image"),
                            Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(RoundedCornerShape(20.dp)), contentScale = ContentScale.Fit
                        )
                    } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(40.dp))
                }
                body()
            }
            action()
        }
    }
}

@Composable
fun ResultScreen(
    before: Bitmap, after: Bitmap, beforeSize: Pair<Int, Int>, afterSize: Pair<Int, Int>, batch: Boolean,
    format: String, onFormat: (String) -> Unit, quality: Float, onQuality: (Float) -> Unit,
    busy: Boolean, message: String, saved: Boolean, onBack: () -> Unit, onShare: () -> Unit, onSave: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val land = isLandscape()
    val top: @Composable () -> Unit = {
        TopRow(t("Result ready"), onBack, !busy) {
            GlassIconButton(onShare, enabled = !busy) { Icon(Icons.Filled.Share, t("Share"), tint = cs.onSurface) }
        }
    }
    val action: @Composable () -> Unit = {
        PrimaryButton(if (saved) t("Saved") else t("Save to gallery"), Modifier.fillMaxWidth().padding(16.dp), enabled = !busy && !saved, onClick = onSave)
    }
    // Hint, resolution card, format and quality: the details half of the screen.
    val body: @Composable ColumnScope.() -> Unit = {
        Text(t("Drag the line to compare · pinch to zoom"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallLabel(t("Resolution upgrade"))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${beforeSize.first} × ${beforeSize.second}", color = cs.onSurface)
                    Text("→", color = cs.onSurfaceVariant)
                    Text("${afterSize.first} × ${afterSize.second}", style = MaterialTheme.typography.titleLarge, color = cs.primary)
                }
                Text(
                    "%.1f MP → %.1f MP".format(beforeSize.first.toLong() * beforeSize.second / 1e6, afterSize.first.toLong() * afterSize.second / 1e6),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
            }
        }
        if (!batch) GlassCard(Modifier.fillMaxWidth()) {
            // A transparent result cannot be a JPG: it is saved as PNG in that case.
            val alpha = after.hasAlpha()
            val shown = if (alpha && format == "JPG") "PNG" else format
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallLabel(t("Format and quality"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("PNG", "JPG", "WEBP").filter { !(alpha && it == "JPG") }.forEach {
                        FilterChip(shown == it, { onFormat(it) }, { Text(if (it == "PNG") t("PNG (lossless)") else it) })
                    }
                }
                if (alpha) Text(t("Transparent image: saved as PNG or WEBP"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                if (shown != "PNG") {
                    SmallLabel(t("Quality: %d%%", quality.toInt()))
                    Slider(quality, onQuality, valueRange = 50f..100f)
                }
            }
        }
        if (message.isNotEmpty()) Text(message, color = cs.onSurfaceVariant)
    }
    if (land) {
        // Landscape: before/after comparison on the left, details and the save button on the right.
        Row(Modifier.fillMaxSize().padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp), Alignment.Center) {
                val ratio = after.width.toFloat() / after.height
                Compare(before, after, Modifier.widthIn(max = maxHeight * ratio))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                top()
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = body
                )
                action()
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            top()
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Compare(before, after)
                body()
            }
            action()
        }
    }
}
