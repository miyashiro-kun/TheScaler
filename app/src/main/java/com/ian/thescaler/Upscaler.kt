package com.ian.thescaler

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object Native {
    init { System.loadLibrary("upscale") }
    /** true = ask the running upscale to stop at the next tile; false = clear the request. */
    external fun setCancel(v: Boolean)
    /** Loads a model once. Returns an engine handle, or 0 (no Vulkan GPU / model failed to load). */
    external fun create(param: String, bin: String, scale: Int, tile: Int, tta: Boolean): Long
    external fun destroy(handle: Long)
    /** Upscales [input] into [output] (both ARGB_8888, output is scale times larger). 0 = ok, -2 = cancelled, else failure. */
    external fun run(handle: Long, input: Bitmap, output: Bitmap): Int
}

/** App-lifetime scope for work that must outlive any screen (engine clean-up, update download). */
val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** The GPU engine can only run one job; a cancelled job releases it within one tile. */
val nativeLock = Mutex()

/**
 * Keeps the loaded engine alive between images (and between runs for a short while), so the model is read and
 * the GPU pipelines are built once instead of once per image. Every call must happen while holding [nativeLock].
 */
object EngineCache {
    private var key = ""
    private var handle = 0L
    private var idle: Job? = null

    fun acquire(param: String, bin: String, id: String, scale: Int, tile: Int, tta: Boolean): Long {
        idle?.cancel()
        val k = "$id|$scale|$tile|$tta"
        if (handle != 0L && k == key) return handle
        release()
        handle = Native.create(param, bin, scale, tile, tta)
        key = if (handle != 0L) k else ""
        return handle
    }

    fun release() {
        if (handle != 0L) Native.destroy(handle)
        handle = 0L; key = ""
    }

    /** Frees the engine (GPU + RAM) after a minute without use. */
    fun scheduleIdleRelease() {
        idle?.cancel()
        idle = appScope.launch { delay(60_000); nativeLock.withLock { release() } }
    }
}

const val MAX_PIXELS = 1_000_000

class Model(val id: String, val label: String, val custom: Boolean) {
    // Custom models name their scale like "name-x2" or "name-2x"; default is 4.
    val scale = Regex("""x(\d)|(\d)x""").find(id)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt() ?: 4
}

/** How the output size is chosen: by scale factor, by exact width, or by the longest side. */
const val T_SCALE = 0
const val T_WIDTH = 1
const val T_LONG = 2

/** The result is never more than this many times larger than the (possibly shrunk) input. */
const val MAX_FACTOR = 4

class Opts(
    val model: Model, val outScale: Int, val tile: Int, val tta: Boolean, val format: String, val quality: Int,
    val targetMode: Int = T_SCALE, val targetPx: Int = 0,
)

class OutSize(val w: Int, val h: Int, /** true when the wanted size was above [MAX_FACTOR] and got capped */ val limited: Boolean)

/** Final size for an input of [w] x [h]. [scale] is used in T_SCALE mode, [px] in the two target modes. Never smaller than the input. */
fun outputSize(w: Int, h: Int, mode: Int, scale: Int, px: Int): OutSize {
    val want = when (mode) {
        T_WIDTH -> px.toDouble() / w
        T_LONG -> px.toDouble() / maxOf(w, h)
        else -> scale.toDouble()
    }
    val f = want.coerceIn(1.0, MAX_FACTOR.toDouble())
    return OutSize(Math.round(w * f).toInt().coerceAtLeast(1), Math.round(h * f).toInt().coerceAtLeast(1), want > MAX_FACTOR)
}

val BUILTIN = listOf(
    Model("upscayl-standard-4x", "Upscayl Standard", false), Model("upscayl-lite-4x", "Upscayl Lite", false),
    Model("digital-art-4x", "Digital Art", false), Model("high-fidelity-4x", "High Fidelity", false),
    Model("remacri-4x", "Remacri", false), Model("ultrasharp-4x", "UltraSharp", false),
    Model("ultramix-balanced-4x", "Ultramix Balanced", false))

private fun customDir(c: Context) = File(c.filesDir, "custom").apply { mkdirs() }

fun customModels(c: Context) = customDir(c).listFiles { f -> f.extension == "param" && File(f.path.removeSuffix("param") + "bin").exists() }
    .orEmpty().map { Model(it.nameWithoutExtension, it.nameWithoutExtension + " (custom)", true) }

/** Import a custom model: pick its .param and .bin files together. */
fun importModel(c: Context, uris: List<Uri>): Boolean {
    fun name(u: Uri) = c.contentResolver.query(u, null, null, null, null)?.use {
        if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } ?: ""
    val p = uris.firstOrNull { name(it).endsWith(".param") } ?: return false
    val b = uris.firstOrNull { name(it).endsWith(".bin") } ?: return false
    val base = name(p).removeSuffix(".param")
    for ((u, ext) in listOf(p to "param", b to "bin"))
        c.contentResolver.openInputStream(u)!!.use { i -> File(customDir(c), "$base.$ext").outputStream().use { i.copyTo(it) } }
    return true
}

private fun files(c: Context, m: Model) = listOf("param", "bin").map { ext ->
    if (m.custom) File(customDir(c), "${m.id}.$ext") else File(c.filesDir, "${m.id}.$ext").also { f ->
        if (!f.exists()) c.assets.open(f.name).use { i -> f.outputStream().use { i.copyTo(it) } }
    }.also { }
}.map { it.path }

fun decode(c: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val n = info.size.width.toLong() * info.size.height
        if (n > MAX_PIXELS) {
            val s = Math.sqrt(MAX_PIXELS.toDouble() / n)
            d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
        }
    }.copy(Bitmap.Config.ARGB_8888, false)

private const val MIN_TILE = 32

/**
 * Must be called while holding [nativeLock]. Writes the result straight into the output bitmap (no int-array copies).
 * If the GPU runs out of memory the tile size is halved and the image is retried, down to [MIN_TILE].
 */
fun upscale(c: Context, src: Bitmap, o: Opts, onRetry: (tile: Int) -> Unit = {}): Bitmap {
    val (param, bin) = files(c, o.model)
    val s = o.model.scale
    val failed = t("Upscaling failed. A Vulkan GPU is required, or try a smaller tile size.")
    val big = Bitmap.createBitmap(src.width * s, src.height * s, Bitmap.Config.ARGB_8888)
    var tile = o.tile.coerceAtLeast(MIN_TILE)
    while (true) {
        val h = EngineCache.acquire(param, bin, o.model.id, s, tile, o.tta)
        check(h != 0L) { failed }
        val code = Native.run(h, src, big)
        if (code == 0) break
        EngineCache.release()                       // a failed or cancelled engine is not reused
        check(code != -2) { "cancelled" }
        check(tile > MIN_TILE) { failed }
        tile = (tile / 2).coerceAtLeast(MIN_TILE)
        onRetry(tile)
    }
    val r = outputSize(src.width, src.height, o.targetMode, o.outScale, o.targetPx)
    if (r.w == big.width && r.h == big.height) return big
    val scaled = Bitmap.createScaledBitmap(big, r.w, r.h, true)
    if (scaled !== big) big.recycle()
    return scaled
}

fun save(c: Context, b: Bitmap, o: Opts, original: Bitmap): Uri {
    val (ext, mime, fmt) = when (o.format) {
        "JPG" -> Triple("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG)
        "WEBP" -> Triple("webp", "image/webp", if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP)
        else -> Triple("png", "image/png", Bitmap.CompressFormat.PNG)
    }
    val name = "${o.model.id}_${System.currentTimeMillis()}.$ext"
    val v = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, mime)
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/TheScaler")
    }
    val uri = checkNotNull(c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v))
    checkNotNull(c.contentResolver.openOutputStream(uri)).use { check(b.compress(fmt, o.quality, it)) }
    // Keep the original so the gallery can show before/after later.
    File(c.filesDir, "originals").apply { mkdirs() }.let { d ->
        File(d, "$name.png").outputStream().use { original.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    return uri
}

fun originalFile(c: Context, name: String) = File(File(c.filesDir, "originals"), "$name.png")

fun listUpscaled(c: Context): List<Item> {
    val out = mutableListOf<Item>()
    c.contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT),
        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("Pictures/TheScaler%"),
        "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use {
        while (it.moveToNext())
            out += Item(android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it.getLong(0)), it.getString(1), it.getInt(2), it.getInt(3))
    }
    return out
}

class Item(val uri: Uri, val name: String, val width: Int = 0, val height: Int = 0)

fun decodeFull(c: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val m = maxOf(info.size.width, info.size.height)
        if (m > 4096) d.setTargetSize(info.size.width * 4096 / m, info.size.height * 4096 / m)
    }
