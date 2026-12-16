package com.ian.thescaler

import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Transparent bars: the app background (gradient) shows through the status bar.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        val prefs = Prefs(applicationContext)
        setContent { ScalerTheme(prefs) { App(prefs) } }
    }

    /** App went to the background: free the cached engine (waits for a running upscale to finish first). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) appScope.launch { nativeLock.withLock { EngineCache.release() } }
    }
}

val DESC = mapOf("upscayl-standard-4x" to "General photos", "upscayl-lite-4x" to "Fast and light",
    "digital-art-4x" to "Art and illustration", "high-fidelity-4x" to "Maximum detail",
    "remacri-4x" to "Natural textures", "ultrasharp-4x" to "Crisp edges", "ultramix-balanced-4x" to "Balanced")

fun mimeOf(f: String) = when (f) { "JPG" -> "image/jpeg"; "WEBP" -> "image/webp"; else -> "image/png" }

@Composable
fun App(prefs: Prefs) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val scope = rememberCoroutineScope()
    SystemBarsEffect(LocalDark.current)

    var tab by remember { mutableIntStateOf(0) }                 // 0 Home, 1 History, 2 Settings, 3 Theme
    var stage by remember { mutableStateOf("") }                 // "", "editor", "result"
    var open by remember { mutableStateOf<Item?>(null) }
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        UpdateManager.checkForUpdate(c)
        val i = UpdateManager.info
        if (i != null && i.build != prefs.ignoredBuild && UpdateManager.stage != UpStage.UpToDate) showUpdate = true
    }
    var upscaling by remember { mutableStateOf(false) }
    val runId = remember { intArrayOf(0) }                       // bumped on cancel; stale runs stop touching the UI
    var message by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var customs by remember { mutableStateOf(customModels(c)) }
    var model by remember { mutableStateOf((BUILTIN + customs).firstOrNull { it.id == prefs.modelId } ?: BUILTIN[0]) }

    fun selectModel(m: Model) { model = m; prefs.updateModelId(m.id) }
    fun opts() = Opts(model, prefs.outScale, prefs.tile.toInt(), prefs.tta, prefs.format, prefs.quality.toInt())

    fun work(block: suspend () -> Unit) {
        busy = true
        scope.launch {
            try { withContext(Dispatchers.Default) { block() } }
            catch (e: Throwable) { message = e.message ?: t("Something went wrong") }
            busy = false
        }
    }
    fun deleteModel(m: Model) {
        val d = File(c.filesDir, "custom")
        File(d, "${m.id}.param").delete(); File(d, "${m.id}.bin").delete()
        customs = customModels(c)
        if (model.id == m.id) selectModel(BUILTIN[0])
        message = t("Model removed")
    }

    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) {
            stage = "editor"; uris = list; after = null; savedUri = null; message = ""
            work { before = decode(c, list[0]) }
        }
    }
    val modelPicker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) work {
            message = if (importModel(c, list)) t("Model imported") else t("Pick both the .param and .bin files")
            customs = customModels(c)
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    fun share(uri: Uri) = ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mimeOf(prefs.format))
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    BackHandler(tab != 0 && stage == "" && open == null) { tab = 0 }
    BackHandler(open != null || stage != "") {
        if (open != null) { open = null; refresh++ } else if (!busy) stage = ""
    }

    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = 112.dp + navPad
    val allModels = BUILTIN + customs

    AppBackground {
        // ---------- Main tabs ----------
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Crossfade(tab, label = "tab") { t ->
                when (t) {
                    0 -> HomeScreen(prefs, allModels, model, { selectModel(it) }, { pick() }, { open = it }, { tab = 1 }, refresh, bottomSpace)
                    1 -> HistoryScreen({ open = it }, refresh, bottomSpace)
                    2 -> SettingsScreen(prefs, allModels, model, { selectModel(it) }, { modelPicker.launch(arrayOf("*/*")) },
                        { deleteModel(it) }, message, busy, bottomSpace)
                    else -> ThemeScreen(prefs, bottomSpace)
                }
            }
        }
        BottomBar(tab, { tab = it }, { pick() }, !busy, Modifier.align(Alignment.BottomCenter))

        // ---------- Editor ----------
        if (stage == "editor") Overlay {
            EditorScreen(
                count = uris.size, before = before, models = allModels, model = model, onModel = { selectModel(it) },
                outScale = prefs.outScale, onScale = { prefs.updateOutScale(it) }, busy = busy, message = message,
                onBack = { stage = "" },
                onReset = { stage = ""; uris = emptyList(); before = null },
                upscaling = upscaling,
                onCancel = { runId[0]++; Native.setCancel(true); busy = false; upscaling = false; message = t("Cancelled") },
                onUpscale = {
                    val o = opts()
                    val run = ++runId[0]
                    val list = uris
                    busy = true; upscaling = true
                    message = t("Upscaling %d of %d… keep the app open", 1, list.size)
                    scope.launch {
                        try {
                            withContext(Dispatchers.Default) {
                                nativeLock.withLock {
                                    try {
                                        Native.setCancel(false)          // clear a previous cancel, then re-check ours
                                        if (runId[0] != run) return@withContext
                                        val batch = list.size > 1
                                        for ((i, u) in list.withIndex()) {
                                            if (runId[0] != run) return@withContext
                                            message = t("Upscaling %d of %d… keep the app open", i + 1, list.size)
                                            val src = decode(c, u)
                                            if (runId[0] != run) return@withContext
                                            // The engine stays loaded for the whole batch; on GPU memory errors the tile is halved and retried.
                                            val out = upscale(c, src, o) { tile ->
                                                message = t("Retrying with a smaller tile (%d)…", tile)
                                            }
                                            if (runId[0] != run) return@withContext
                                            savedUri = if (batch) save(c, out, o, src) else null
                                            before = src; after = out
                                        }
                                        if (runId[0] != run) return@withContext
                                        message = if (batch) t("Saved %d images to Pictures/TheScaler", list.size) else ""
                                        refresh++
                                        stage = "result"
                                    } finally { EngineCache.scheduleIdleRelease() }
                                }
                            }
                        } catch (e: Throwable) {
                            if (runId[0] == run) message = e.message ?: t("Something went wrong")
                        }
                        if (runId[0] == run) { busy = false; upscaling = false }
                    }
                }
            )
        }

        // ---------- Result ----------
        val a = after
        val b = before
        if (stage == "result" && a != null && b != null) Overlay {
            ResultScreen(
                before = b, after = a, format = prefs.format, onFormat = { prefs.updateFormat(it); savedUri = null },
                quality = prefs.quality, onQuality = { prefs.updateQuality(it); savedUri = null },
                busy = busy, message = message, saved = savedUri != null,
                onBack = { stage = "" },
                onShare = {
                    work {
                        if (savedUri == null) { savedUri = save(c, a, opts(), b); refresh++ }
                        withContext(Dispatchers.Main) { share(savedUri!!) }
                    }
                },
                onSave = { work { savedUri = save(c, a, opts(), b); message = t("Saved to Pictures/TheScaler"); refresh++ } }
            )
        }

        // ---------- New build modal (home screen only) ----------
        // Closing it never stops a download; follow it in Settings > Update.
        if (showUpdate && tab == 0 && stage == "" && open == null) UpdateDialog(installedBuild(c)) { ignore ->
            if (ignore) UpdateManager.info?.let { prefs.updateIgnoredBuild(it.build) }
            showUpdate = false
        }

        // ---------- Viewer ----------
        open?.let { item -> Overlay { Viewer(item) { open = null; refresh++ } } }
    }
}
