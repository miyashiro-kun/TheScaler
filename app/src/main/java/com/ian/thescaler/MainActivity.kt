package com.ian.thescaler

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val c = LocalContext.current
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            val colors = if (android.os.Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) { App() }
        }
    }
}

val DESC = mapOf("upscayl-standard-4x" to "General photos", "upscayl-lite-4x" to "Fast and light",
    "digital-art-4x" to "Art and illustration", "high-fidelity-4x" to "Maximum detail",
    "remacri-4x" to "Natural textures", "ultrasharp-4x" to "Crisp edges", "ultramix-balanced-4x" to "Balanced")

fun mimeOf(f: String) = when (f) { "JPG" -> "image/jpeg"; "WEBP" -> "image/webp"; else -> "image/png" }

@Composable
fun Heading(t: String) = Text(t, style = MaterialTheme.typography.titleMedium)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var stage by remember { mutableStateOf("") }          // "", "editor", "result"
    var open by remember { mutableStateOf<Item?>(null) }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var customs by remember { mutableStateOf(customModels(c)) }
    var model by remember { mutableStateOf(BUILTIN[0]) }
    var outScale by remember { mutableIntStateOf(4) }
    var tile by remember { mutableFloatStateOf(100f) }
    var tta by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf("PNG") }
    var quality by remember { mutableFloatStateOf(90f) }
    fun opts() = Opts(model, outScale, tile.toInt(), tta, format, quality.toInt())

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { withContext(Dispatchers.Default) { block() } }
            catch (e: Throwable) { message = e.message ?: "Something went wrong" }
            busy = false
        }
    }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) {
            stage = "editor"; uris = list; after = null; savedUri = null; message = ""
            work { before = decode(c, list[0]) }
        }
    }
    val modelPicker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) work {
            message = if (importModel(c, list)) "Model imported" else "Pick both the .param and .bin files"
            customs = customModels(c)
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    fun share(uri: Uri) = ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mimeOf(format))
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    BackHandler(open != null || stage != "") { if (open != null) open = null else if (!busy) stage = "" }
    val recent = rememberUpscaled(Pair(tab, stage), 120)

    Box(Modifier.fillMaxSize()) {
        // ---------- Main tabs ----------
        Scaffold(
            topBar = { TopAppBar(title = { Text(listOf("The Scaler", "History", "Models", "Settings")[tab]) }) },
            bottomBar = { NavigationBar {
                listOf("Home" to Icons.Filled.Home, "History" to Icons.Filled.DateRange,
                    "Models" to Icons.AutoMirrored.Filled.List, "Settings" to Icons.Filled.Settings)
                    .forEachIndexed { i, (l, ic) -> NavigationBarItem(tab == i, { tab = i }, { Icon(ic, l) }, label = { Text(l) }) }
            } }) { pad ->
            val outline = MaterialTheme.colorScheme.outline
            when (tab) {
                0 -> Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(20.dp)).clickable { pick() }
                        .drawBehind { drawRoundRect(outline, cornerRadius = CornerRadius(20.dp.toPx()),
                            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 16f)))) },
                        contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Add, null, Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(10.dp))
                            Text("Tap to choose photos", style = MaterialTheme.typography.titleMedium)
                            Text("JPG, PNG, WEBP · pick several for a batch", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Heading("Models")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        (BUILTIN + customs).forEach { m ->
                            val sel = m.id == model.id
                            Card({ model = m }, Modifier.width(150.dp), colors = CardDefaults.cardColors(
                                if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(m.label.removeSuffix(" (custom)"), style = MaterialTheme.typography.titleSmall)
                                    Text(DESC[m.id] ?: "Custom model", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Heading("Recent projects")
                    if (recent.isEmpty()) Text("Nothing upscaled yet")
                    recent.take(4).chunked(2).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { (it, th) -> Thumb(it, th, Modifier.weight(1f)) { open = it } }
                            if (row.size < 2) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                1 -> if (recent.isEmpty()) Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { Text("No upscaled images yet") }
                else LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.padding(pad).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(recent.size) { Thumb(recent[it].first, recent[it].second, Modifier) { i -> open = i } }
                }
                2 -> Column(Modifier.padding(pad).verticalScroll(rememberScrollState())) {
                    (BUILTIN + customs).forEach { m ->
                        ListItem({ Text(m.label) }, Modifier.clickable { model = m }, supportingContent = { Text(DESC[m.id] ?: "Custom model, ${m.scale}×") },
                            trailingContent = { RadioButton(m.id == model.id, { model = m }) })
                    }
                    OutlinedButton({ modelPicker.launch(arrayOf("*/*")) }, Modifier.padding(16.dp).fillMaxWidth(), enabled = !busy) { Text("Import custom model (.param + .bin)") }
                    Text("For models that are not 4×, put x2 or 2x in the file name. $message", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                }
                else -> Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading("Tile size: ${tile.toInt()}")
                    Text("Lower values use less memory but are slower.", style = MaterialTheme.typography.bodySmall)
                    Slider(tile, { tile = it }, valueRange = 50f..400f, steps = 6)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(tta, { tta = it }); Spacer(Modifier.width(12.dp)); Text("TTA mode (better quality, about 8× slower)")
                    }
                    HorizontalDivider()
                    Text("Based on Upscayl (AGPL-3.0). Engine: upscayl-ncnn, Real-ESRGAN and ncnn.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        // ---------- Editor ----------
        if (stage == "editor") Surface(Modifier.fillMaxSize()) { Scaffold(topBar = { TopAppBar(
            title = { Text(if (uris.size > 1) "${uris.size} images" else "Edit") },
            navigationIcon = { IconButton({ stage = "" }, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { TextButton({ stage = ""; uris = emptyList(); before = null }, enabled = !busy) { Text("Reset") } }) }) { pad ->
            Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                before?.let { Image(it.asImageBitmap(), "Selected image", Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Fit) }
                    ?: LinearProgressIndicator(Modifier.fillMaxWidth())
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading("Upscale settings")
                    Text("Scale factor")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 3, 4).forEach { FilterChip(outScale == it, { outScale = it }, { Text(if (it == 4) "4× (best)" else "$it×") }, enabled = !busy) }
                    }
                    before?.let { Text("Result: ${it.width * outScale} × ${it.height * outScale}", style = MaterialTheme.typography.bodySmall) }
                    Text("Model")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (BUILTIN + customs).forEach { FilterChip(it.id == model.id, { model = it }, { Text(it.label.removeSuffix(" (custom)")) }, enabled = !busy) }
                    }
                } }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotEmpty()) Text(message)
                Button({
                    val o = opts()
                    work {
                        val batch = uris.size > 1
                        for ((i, u) in uris.withIndex()) {
                            message = "Upscaling ${i + 1} of ${uris.size}… keep the app open"
                            val src = decode(c, u)
                            val out = upscale(c, src, o)
                            savedUri = if (batch) save(c, out, o, src) else null
                            before = src; after = out
                        }
                        message = if (batch) "Saved ${uris.size} images to Pictures/TheScaler" else ""
                        stage = "result"
                    }
                }, Modifier.fillMaxWidth().height(52.dp), enabled = !busy && before != null) { Text("Upscale now") }
            }
        } }

        // ---------- Result ----------
        val a = after
        val b = before
        if (stage == "result" && a != null && b != null) Surface(Modifier.fillMaxSize()) { Scaffold(topBar = { TopAppBar(
            title = { Text("Result ready") },
            navigationIcon = { IconButton({ stage = "" }, enabled = !busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton({ work {
                if (savedUri == null) savedUri = save(c, a, opts(), b)
                withContext(Dispatchers.Main) { share(savedUri!!) }
            } }, enabled = !busy) { Icon(Icons.Filled.Share, "Share") } }) }) { pad ->
            Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Compare(b, a)
                Text("Drag the line to compare", style = MaterialTheme.typography.bodySmall)
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Resolution upgrade", style = MaterialTheme.typography.labelLarge)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${b.width} × ${b.height}")
                        Text("→")
                        Text("${a.width} × ${a.height}", style = MaterialTheme.typography.titleLarge)
                    }
                    Text("%.1f MP → %.1f MP".format(b.width * b.height / 1e6, a.width * a.height / 1e6), style = MaterialTheme.typography.bodySmall)
                } }
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Format and quality", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("PNG", "JPG", "WEBP").forEach { FilterChip(format == it, { format = it; savedUri = null }, { Text(if (it == "PNG") "PNG (lossless)" else it) }) }
                    }
                    if (format != "PNG") { Text("Quality: ${quality.toInt()}%"); Slider(quality, { quality = it; savedUri = null }, valueRange = 50f..100f) }
                } }
                if (message.isNotEmpty()) Text(message)
                Button({ work { savedUri = save(c, a, opts(), b); message = "Saved to Pictures/TheScaler" } },
                    Modifier.fillMaxWidth().height(52.dp), enabled = !busy && savedUri == null) { Text(if (savedUri == null) "Save to gallery" else "Saved") }
            }
        } }

        open?.let { item -> Surface(Modifier.fillMaxSize()) { Viewer(item) { open = null } } }
    }
}
