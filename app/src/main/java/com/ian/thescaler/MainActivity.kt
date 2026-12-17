package com.ian.thescaler

import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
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
    private val ui: UiState by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Transparent bars: the app background (gradient) shows through the status bar.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        val prefs = Prefs(applicationContext)
        // Only the first launch reads the intent; a recreated activity must not re-open an image the user already closed.
        if (savedInstanceState == null) incoming = imagesFrom(intent)
        setContent { ScalerTheme(prefs) { App(prefs, ui, incoming) { incoming = emptyList() } } }
    }

    /** Images sent by another app (Share / Open with). Compose state, so App reacts as soon as it changes. */
    private var incoming by mutableStateOf<List<Uri>>(emptyList())

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incoming = imagesFrom(intent)
    }

    private fun imagesFrom(i: Intent?): List<Uri> {
        if (i == null) return emptyList()
        val list: List<Uri> = when (i.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            )
            Intent.ACTION_SEND_MULTIPLE ->
                (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            else -> return emptyList()
        }
        // Some apps only attach the images as clip data.
        val clip = i.clipData
        val fromClip = if (list.isEmpty() && clip != null) (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri } else emptyList()
        return (list + fromClip).distinct().take(50)   // same limit as the photo picker
    }

    /** App went to the background: free the cached engine (waits for a running upscale to finish first). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) appScope.launch { nativeLock.withLock { EngineCache.release() } }
    }
}

val DESC = mapOf("upscayl-standard-4x" to "General photos", "upscayl-lite-4x" to "Fast and light",
    "digital-art-4x" to "Art and illustration", "high-fidelity-4x" to "Maximum detail",
    "remacri-4x" to "Natural textures", "ultrasharp-4x" to "Crisp edges", "ultramix-balanced-4x" to "Balanced",
    "classic-lanczos" to "No AI: instant, adds no new detail", "classic-anime" to "No AI: instant, for anime and flat art")

fun mimeOf(f: String) = when (f) { "JPG" -> "image/jpeg"; "WEBP" -> "image/webp"; else -> "image/png" }

@Composable
fun App(prefs: Prefs, ui: UiState, incoming: List<Uri> = emptyList(), onIncomingHandled: () -> Unit = {}) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val scope = rememberCoroutineScope()
    SystemBarsEffect(LocalDark.current)

    var tab by ui::tab                                           // 0 Home, 1 History, 2 Settings, 3 Theme
    var stage by remember { mutableStateOf("") }                 // "", "editor", "result"
    var open by ui::open
    var uris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var after by remember { mutableStateOf<Bitmap?>(null) }                 // reduced copies, for the screen
    var afterFull by remember { mutableStateOf<Bitmap?>(null) }             // the real result, kept for saving (single image only)
    var srcSize by remember { mutableStateOf(0 to 0) }                      // real size of the first picked image
    var outSize by remember { mutableStateOf(0 to 0) }                      // real size of the shown result
    var inSize by remember { mutableStateOf(0 to 0) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var savePhase by remember { mutableStateOf<FeedbackPhase?>(null) }      // spinner + toast while saving the result
    var showUpdate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (ui.updateChecked) return@LaunchedEffect
        ui.updateChecked = true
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
    fun opts() = Opts(model, prefs.outScale, prefs.tile.toInt(), prefs.tta, prefs.format, prefs.quality.toInt(), prefs.targetMode, prefs.targetPx, prefs.sharp)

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
        File(d, "${m.id}.param").delete(); File(d, "${m.id}.bin").delete(); File(d, "${m.id}.onnx").delete()
        customs = customModels(c)
        if (model.id == m.id) selectModel(BUILTIN[0])
        message = t("Model removed")
    }

    /** Opens the editor for these images (from the photo picker or from another app's Share menu). */
    fun startEditor(list: List<Uri>) {
        stage = "editor"; uris = list; before = null; after = null; savedUri = null; message = ""
        afterFull?.recycle(); afterFull = null
        work { val p = decodePreview(c, list[0], 4_000_000); srcSize = p.w to p.h; before = p.bmp }
    }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) { list ->
        if (list.isNotEmpty()) startEditor(list)
    }
    val modelPicker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) work {
            message = if (importModel(c, list)) t("Model imported") else t("Pick both the .param and .bin files, or one .onnx file")
            customs = customModels(c)
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    fun share(uri: Uri) = ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(c.contentResolver.getType(uri) ?: mimeOf(prefs.format))
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    // Images shared from another app. A running upscale is never interrupted.
    LaunchedEffect(incoming) {
        if (incoming.isEmpty()) return@LaunchedEffect
        if (busy) Toast.makeText(c, t("Finish the current job first"), Toast.LENGTH_SHORT).show()
        else { open = null; tab = 0; startEditor(incoming) }
        onIncomingHandled()
    }

    BackHandler(tab != 0 && stage == "" && open == null) { tab = 0 }
    BackHandler(open != null || stage != "") {
        if (open != null) { open = null; refresh++ } else if (!busy) stage = ""
    }

    val navPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomSpace = 112.dp + navPad
    val allModels = BUILTIN + customs

    AppBackground {
        // ---------- Main tabs ----------
        Box(Modifier.fillMaxSize().statusBarsPadding().displayCutoutPadding()) {
            CompositionLocalProvider(LocalUiState provides ui) { TabTransition(tab, prefs.pageFx) { page ->
                when (page) {
                    0 -> HomeScreen(prefs, allModels, model, { selectModel(it) }, { pick() }, { open = it }, { tab = 1 }, refresh, bottomSpace)
                    1 -> HistoryScreen({ open = it }, refresh, bottomSpace) { refresh++ }
                    2 -> SettingsScreen(prefs, allModels, model, { selectModel(it) }, { modelPicker.launch(arrayOf("*/*")) },
                        { deleteModel(it) }, message, busy, bottomSpace)
                    else -> ThemeScreen(prefs, bottomSpace)
                }
            } }
        }
        BottomBar(tab, { tab = it }, { pick() }, !busy, Modifier.align(Alignment.BottomCenter))

        // ---------- Editor ----------
        if (stage == "editor") Overlay {
            EditorScreen(
                count = uris.size, before = before, srcW = srcSize.first, srcH = srcSize.second,
                models = allModels, model = model, onModel = { selectModel(it) },
                activePresetId = activePreset(model.id, prefs.tta, prefs.tile.toInt())?.id,
                onPreset = { p ->
                    BUILTIN.firstOrNull { it.id == p.modelId }?.let { selectModel(it) }
                    prefs.updateTta(p.tta)
                    p.tile?.let { prefs.updateTile(it.toFloat()) }
                },
                outScale = prefs.outScale, onScale = { prefs.updateOutScale(it) },
                targetMode = prefs.targetMode, onTargetMode = { prefs.updateTargetMode(it) },
                targetPx = prefs.targetPx, onTargetPx = { prefs.updateTargetPx(it) },
                sharp = prefs.sharp, onSharp = { prefs.updateSharp(it) }, busy = busy, message = message,
                onBack = { stage = "" },
                onReset = { stage = ""; uris = emptyList(); before = null; afterFull?.recycle(); afterFull = null },
                upscaling = upscaling,
                onCancel = { runId[0]++; Cancel.flag = true; Native.setCancel(true); busy = false; upscaling = false; message = t("Cancelled") },
                onUpscale = {
                    val o = opts()
                    val run = ++runId[0]
                    val list = uris
                    busy = true; upscaling = true
                    afterFull?.recycle(); afterFull = null
                    message = t("Upscaling %d of %d… keep the app open", 1, list.size)
                    scope.launch {
                        try {
                            withContext(Dispatchers.Default) {
                                nativeLock.withLock {
                                    try {
                                        Cancel.flag = false; Native.setCancel(false)          // clear a previous cancel, then re-check ours
                                        if (runId[0] != run) return@withContext
                                        val batch = list.size > 1
                                        for ((i, u) in list.withIndex()) {
                                            if (runId[0] != run) return@withContext
                                            val base = t("Upscaling %d of %d… keep the app open", i + 1, list.size)
                                            message = base
                                            val src = decode(c, u)
                                            if (runId[0] != run) return@withContext
                                            // The engine stays loaded for the whole batch; on GPU memory errors the tile is halved and retried.
                                            // Big photos are done block by block, which is shown as "Part x of y".
                                            val out = upscale(c, src, o,
                                                onProgress = { part, parts -> message = if (parts > 1) base + " · " + t("Part %d of %d", part, parts) else base },
                                                onRetry = { tile -> message = t("Retrying with a smaller tile (%d)…", tile) })
                                            if (runId[0] != run) { out.recycle(); return@withContext }
                                            // The screen only gets reduced copies: Android cannot draw a bitmap above 100 MB.
                                            val shownAfter = previewOf(out)
                                            val shownBefore = previewOf(src)
                                            inSize = src.width to src.height
                                            outSize = out.width to out.height
                                            if (batch) {
                                                savedUri = save(c, out, o, src)
                                                afterFull = null
                                                if (shownAfter !== out) out.recycle()
                                            } else { savedUri = null; afterFull = out }
                                            if (shownBefore !== src) src.recycle()
                                            before = shownBefore; after = shownAfter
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
                before = b, after = a, beforeSize = inSize, afterSize = outSize, batch = afterFull == null,
                format = prefs.format, onFormat = { prefs.updateFormat(it); savedUri = null },
                quality = prefs.quality, onQuality = { prefs.updateQuality(it); savedUri = null },
                busy = busy, message = message, saved = savedUri != null || afterFull == null,
                onBack = { stage = "" },
                onShare = {
                    work {
                        val full = afterFull
                        if (savedUri == null && full != null) { savedUri = save(c, full, opts(), b); refresh++ }
                        val u = savedUri
                        if (u != null) withContext(Dispatchers.Main) { share(u) }
                    }
                },
                onSave = {
                    val full = afterFull
                    if (full != null && !busy && savePhase == null) {
                        val o = opts()
                        busy = true
                        savePhase = FeedbackPhase.Loading
                        scope.launch {
                            val t0 = System.currentTimeMillis()
                            val uri = runCatching { withContext(Dispatchers.IO) { save(c, full, o, b) } }.getOrNull()
                            // Keeps the spinner up long enough to be seen on fast saves.
                            val rest = 800 - (System.currentTimeMillis() - t0)
                            if (rest > 0) delay(rest)
                            if (uri != null) { savedUri = uri; message = t("Saved to Pictures/TheScaler"); refresh++ }
                            busy = false
                            savePhase = if (uri != null) FeedbackPhase.Success else FeedbackPhase.Failure
                        }
                    }
                }
            )
        }

        // ---------- New build modal (home screen only) ----------
        // Closing it never stops a download; follow it in Settings > Update.
        if (showUpdate && tab == 0 && stage == "" && open == null) UpdateDialog(installedBuild(c)) { ignore ->
            if (ignore) UpdateManager.info?.let { prefs.updateIgnoredBuild(it.build) }
            showUpdate = false
        }

        // ---------- Viewer ----------
        open?.let { item -> Overlay { Viewer(item, ui) { open = null; refresh++ } } }

        // ---------- Save status (spinner, then success / failure) ----------
        savePhase?.let { ph ->
            StatusToast(
                phase = ph, loadingText = t("Saving…"), successText = t("Saved"),
                failureText = t("Couldn't save the image"), detail = "Pictures/TheScaler", onDismiss = { savePhase = null }
            )
        }
    }
}
