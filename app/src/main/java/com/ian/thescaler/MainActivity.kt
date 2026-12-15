package com.ian.thescaler

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val c = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colors = if (android.os.Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(c) else dynamicLightColorScheme(c)
            } else if (dark) darkColorScheme() else lightColorScheme()
            MaterialTheme(colorScheme = colors) {
                var tab by remember { mutableStateOf("main") }
                var open by remember { mutableStateOf<Item?>(null) }
                BackHandler(tab != "main") { if (open != null) open = null else tab = "main" }
                // Main screen stays composed underneath so a running job is not cancelled.
                Box(Modifier.fillMaxSize()) {
                    Screen { tab = "gallery" }
                    if (tab == "gallery") Surface(Modifier.fillMaxSize()) { Gallery({ tab = "main" }) { open = it } }
                    open?.let { item -> Surface(Modifier.fillMaxSize()) { Viewer(item) { open = null } } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(onGallery: () -> Unit) {
    val c = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var uris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Choose one or more images") }
    var customs by remember { mutableStateOf(customModels(c)) }
    var model by remember { mutableStateOf(BUILTIN[0]) }
    var menu by remember { mutableStateOf(false) }
    var outScale by remember { mutableIntStateOf(4) }
    var tile by remember { mutableFloatStateOf(100f) }
    var tta by remember { mutableStateOf(false) }
    var format by remember { mutableStateOf("PNG") }
    var quality by remember { mutableFloatStateOf(90f) }

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { withContext(Dispatchers.Default) { block() } }
            catch (e: Throwable) { message = e.message ?: "Something went wrong" }
            busy = false
        }
    }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) work {
            uris = list; after = null
            before = decode(c, list[0])
            message = "${list.size} image(s) selected"
        }
    }
    val modelPicker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) work {
            message = if (importModel(c, list)) "Model imported" else "Pick both the .param and .bin files"
            customs = customModels(c)
        }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("The Scaler") }, actions = { TextButton(onGallery) { Text("Gallery") } }) }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            before?.let { b ->
                val a = after
                if (a != null) Compare(b, a)
                else Image(b.asImageBitmap(), "Selected image", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
            }
            Text(message)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            ExposedDropdownMenuBox(menu, { menu = it && !busy }) {
                OutlinedTextField(model.label, {}, readOnly = true, label = { Text("Model") },
                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menu) })
                ExposedDropdownMenu(menu, { menu = false }) {
                    (BUILTIN + customs).forEach { m ->
                        DropdownMenuItem({ Text(m.label) }, { model = m; menu = false })
                    }
                }
            }
            OutlinedButton({ modelPicker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Import custom model (.param + .bin)") }

            Text("Output scale")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3, 4).forEach { FilterChip(outScale == it, { outScale = it }, { Text("${it}×") }, enabled = !busy) }
            }
            Text("Format")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("PNG", "JPG", "WEBP").forEach { FilterChip(format == it, { format = it }, { Text(it) }, enabled = !busy) }
            }
            if (format != "PNG") {
                Text("Compression quality: ${quality.toInt()}")
                Slider(quality, { quality = it }, valueRange = 50f..100f)
            }
            Text("Tile size: ${tile.toInt()} (lower uses less memory)")
            Slider(tile, { tile = it }, valueRange = 50f..400f, steps = 6)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(tta, { tta = it }, enabled = !busy)
                Spacer(Modifier.width(8.dp))
                Text("TTA mode (better quality, 8× slower)")
            }

            OutlinedButton({ picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                Modifier.fillMaxWidth(), enabled = !busy) { Text("Choose images") }
            Button({
                val o = Opts(model, outScale, tile.toInt(), tta, format, quality.toInt())
                work {
                    var saved = 0
                    for ((i, u) in uris.withIndex()) {
                        message = "Upscaling ${i + 1} of ${uris.size}… keep the app open"
                        val src = decode(c, u)
                        val out = upscale(c, src, o)
                        save(c, out, o, src)
                        saved++
                        before = src; after = out
                    }
                    message = "Saved $saved image(s) to Pictures/TheScaler"
                }
            }, Modifier.fillMaxWidth(), enabled = !busy && uris.isNotEmpty()) { Text("Upscale and save") }
        }
    }
}
