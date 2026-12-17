package com.ian.thescaler

import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Rect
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
    /** true when any pixel of [bmp] (ARGB_8888) is not fully opaque. */
    external fun hasTransparency(bmp: Bitmap): Boolean
    /** Gives [out] (upscaled, opaque RGB) the alpha of [src] enlarged to its size. 0 = ok. */
    external fun applyAlpha(out: Bitmap, src: Bitmap): Int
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
        OnnxEngine.release()
        releaseNative()
        handle = Native.create(param, bin, scale, tile, tta)
        key = if (handle != 0L) k else ""
        return handle
    }

    /** Frees only the ncnn GPU engine. */
    fun releaseNative() {
        if (handle != 0L) Native.destroy(handle)
        handle = 0L; key = ""
    }

    /** Frees every engine (GPU, ONNX). */
    fun release() {
        releaseNative()
        OnnxEngine.release()
    }

    /** Frees the engine (GPU + RAM) after a minute without use. */
    fun scheduleIdleRelease() {
        idle?.cancel()
        idle = appScope.launch { delay(60_000); nativeLock.withLock { release() } }
    }
}

/** Largest input that is processed at full size (bigger ones are shrunk to fit). */
const val MAX_IN_PIXELS = 48_000_000
/** Largest result. A 48 MP ARGB bitmap needs about 190 MB, which is what a phone can still handle safely. */
const val MAX_OUT_PIXELS = 48_000_000
/** Bitmaps shown on screen. Android refuses to draw a bitmap above 100 MB, so previews stay well below that. */
const val PREVIEW_PIXELS = 16_000_000
const val PREVIEW_SIDE = 4800
/** Copy of the original kept next to a result for the before/after view. */
const val ORIGINAL_PIXELS = 6_000_000
/** Big images are upscaled in blocks of this size (plus [OVERLAP] on every side that has a neighbour). */
internal const val BLOCK = 1024
internal const val OVERLAP = 16

/** NCNN = the GPU engine (Upscayl and custom .param/.bin), ONNX = custom .onnx on the CPU, CLASSIC = instant, no AI. */
enum class Kind { NCNN, ONNX, CLASSIC }

class Model(val id: String, val label: String, val custom: Boolean, val kind: Kind = Kind.NCNN) {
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
    /** Strength of the sharpening in the instant (no AI) modes, 0 = off, 1 = normal. */ val sharp: Float = 1f,
)

class OutSize(
    val w: Int, val h: Int,
    /** true when the wanted size was above [MAX_FACTOR] and got capped */ val limited: Boolean,
    /** true when the result would have been above [MAX_OUT_PIXELS] and got capped */ val capped: Boolean = false,
)

/** Final size for an input of [w] x [h]. [scale] is used in T_SCALE mode, [px] in the two target modes. Never smaller than the input. */
fun outputSize(w: Int, h: Int, mode: Int, scale: Int, px: Int): OutSize {
    val want = when (mode) {
        T_WIDTH -> px.toDouble() / w
        T_LONG -> px.toDouble() / maxOf(w, h)
        else -> scale.toDouble()
    }
    val wanted = want.coerceIn(1.0, MAX_FACTOR.toDouble())
    val room = Math.sqrt(MAX_OUT_PIXELS.toDouble() / (w.toDouble() * h)).coerceAtLeast(1.0)
    val f = minOf(wanted, room)
    return OutSize(
        Math.round(w * f).toInt().coerceAtLeast(1), Math.round(h * f).toInt().coerceAtLeast(1),
        want > MAX_FACTOR, wanted > room + 1e-9
    )
}

val BUILTIN = listOf(
    Model("upscayl-standard-4x", "Upscayl Standard", false), Model("upscayl-lite-4x", "Upscayl Lite", false),
    Model("digital-art-4x", "Digital Art", false), Model("high-fidelity-4x", "High Fidelity", false),
    Model("remacri-4x", "Remacri", false), Model("ultrasharp-4x", "UltraSharp", false),
    Model("ultramix-balanced-4x", "Ultramix Balanced", false),
    Model("classic-lanczos", "Instant (Lanczos)", false, Kind.CLASSIC), Model("classic-anime", "Instant Anime", false, Kind.CLASSIC))

private fun customDir(c: Context) = File(c.filesDir, "custom").apply { mkdirs() }

fun customModels(c: Context): List<Model> {
    val all = customDir(c).listFiles().orEmpty()
    val ncnn = all.filter { f -> f.extension == "param" && File(f.path.removeSuffix("param") + "bin").exists() }
        .map { Model(it.nameWithoutExtension, it.nameWithoutExtension + " (custom)", true) }
    val onnx = all.filter { it.extension == "onnx" }
        .map { Model(it.nameWithoutExtension, it.nameWithoutExtension + " (ONNX)", true, Kind.ONNX) }
    return ncnn + onnx
}

/** Import a custom model: pick its .param and .bin files together. */
fun importModel(c: Context, uris: List<Uri>): Boolean {
    fun name(u: Uri) = c.contentResolver.query(u, null, null, null, null)?.use {
        if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } ?: ""
    // A single .onnx file is a complete model on its own.
    uris.firstOrNull { name(it).endsWith(".onnx", ignoreCase = true) }?.let { u ->
        val base = name(u).substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
        c.contentResolver.openInputStream(u)!!.use { i -> File(customDir(c), "$base.onnx").outputStream().use { i.copyTo(it) } }
        return true
    }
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

private fun toArgb(b: Bitmap): Bitmap =
    if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false).also { b.recycle() }

/** Full-size decode for upscaling. Only an extreme image (above [MAX_IN_PIXELS]) is shrunk. */
fun decode(c: Context, uri: Uri): Bitmap = toArgb(
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val n = info.size.width.toLong() * info.size.height
        if (n > MAX_IN_PIXELS) {
            val s = Math.sqrt(MAX_IN_PIXELS.toDouble() / n)
            d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
        }
    }
)

/** A bitmap for the screen plus the real size of the image it stands for. */
class Preview(val bmp: Bitmap, val w: Int, val h: Int)

/** Decodes a reduced copy (at most [maxPixels]) that is safe to draw, and reports the original size. */
fun decodePreview(c: Context, uri: Uri, maxPixels: Int = PREVIEW_PIXELS): Preview {
    var w = 0
    var h = 0
    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        d.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        w = info.size.width; h = info.size.height
        val n = w.toLong() * h
        val f = minOf(1.0, Math.sqrt(maxPixels.toDouble() / n), PREVIEW_SIDE.toDouble() / maxOf(w, h))
        if (f < 1.0) d.setTargetSize((w * f).toInt().coerceAtLeast(1), (h * f).toInt().coerceAtLeast(1))
    }
    return Preview(toArgb(bmp), w, h)
}

/** Viewer and wallpaper use this: sharp enough to zoom, small enough to draw. */
fun decodeFull(c: Context, uri: Uri): Bitmap = decodePreview(c, uri, PREVIEW_PIXELS).bmp

/** [b] itself when it is already small enough, otherwise a reduced copy that is safe to draw on screen. */
fun previewOf(b: Bitmap, maxPixels: Int = PREVIEW_PIXELS): Bitmap {
    val n = b.width.toLong() * b.height
    val longest = maxOf(b.width, b.height)
    var f = 1.0
    if (n > maxPixels) f = Math.sqrt(maxPixels.toDouble() / n)
    if (longest * f > PREVIEW_SIDE) f = PREVIEW_SIDE.toDouble() / longest
    if (f >= 1.0) return b
    val p = Bitmap.createScaledBitmap(b, (b.width * f).toInt().coerceAtLeast(1), (b.height * f).toInt().coerceAtLeast(1), true)
    p.setHasAlpha(b.hasAlpha())
    return p
}

private const val MIN_TILE = 32

/** Boundaries that cut [n] pixels into blocks of about [BLOCK]. A small image stays in one piece. */
internal fun cuts(n: Int, block: Int = BLOCK): IntArray {
    if (n <= block + 2 * OVERLAP) return intArrayOf(0, n)
    val k = (n + block - 1) / block
    return IntArray(k + 1) { (it.toLong() * n / k).toInt() }
}

/**
 * Must be called while holding [nativeLock].
 *
 * The image is cut into blocks. Each block is upscaled by the model and its centre is drawn straight into the
 * final bitmap at the wanted size, so memory use does not grow with the size of the photo (only the result itself
 * has to fit). Transparency is handled apart from the colours and put back at the end.
 * If the GPU runs out of memory the tile size is halved and the block is retried, down to [MIN_TILE].
 */
fun upscale(
    c: Context, src: Bitmap, o: Opts,
    onProgress: (part: Int, parts: Int) -> Unit = { _, _ -> },
    onRetry: (tile: Int) -> Unit = {},
): Bitmap {
    val kind = o.model.kind
    val (param, bin) = if (kind == Kind.NCNN) files(c, o.model) else listOf("", "")
    val s = o.model.scale
    val failed = t("Upscaling failed. A Vulkan GPU is required, or try a smaller tile size.")
    val noMemory = t("Not enough memory for this size. Try a smaller output size.")
    val r = outputSize(src.width, src.height, o.targetMode, o.outScale, o.targetPx)
    val out = try { Bitmap.createBitmap(r.w, r.h, Bitmap.Config.ARGB_8888) } catch (e: OutOfMemoryError) { throw IllegalStateException(noMemory) }
    try {
        if (kind == Kind.CLASSIC) {
            // No AI: resized straight to the wanted size, so there is no 4× detour.
            val alpha = Native.hasTransparency(src)
            classicUpscale(src, out, if (o.model.id == "classic-anime") ClassicStyle.Anime else ClassicStyle.Lanczos, alpha, o.sharp, onProgress)
            out.setHasAlpha(alpha)
            return out
        }
        if (kind == Kind.ONNX) OnnxEngine.acquire(c, o.model)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val xs = cuts(src.width)
        val ys = cuts(src.height)
        val parts = (xs.size - 1) * (ys.size - 1)
        val fx = r.w.toDouble() / src.width
        val fy = r.h.toDouble() / src.height
        fun edgeX(x: Int) = if (x >= src.width) r.w else Math.round(x * fx).toInt()
        fun edgeY(y: Int) = if (y >= src.height) r.h else Math.round(y * fy).toInt()
        var tile = o.tile.coerceAtLeast(MIN_TILE)
        var part = 0
        for (yi in 0 until ys.size - 1) for (xi in 0 until xs.size - 1) {
            part++
            onProgress(part, parts)
            val x0 = xs[xi]; val x1 = xs[xi + 1]; val y0 = ys[yi]; val y1 = ys[yi + 1]
            val ex0 = maxOf(0, x0 - OVERLAP); val ex1 = minOf(src.width, x1 + OVERLAP)
            val ey0 = maxOf(0, y0 - OVERLAP); val ey1 = minOf(src.height, y1 + OVERLAP)
            val block = if (ex0 == 0 && ey0 == 0 && ex1 == src.width && ey1 == src.height) src
                        else Bitmap.createBitmap(src, ex0, ey0, ex1 - ex0, ey1 - ey0)
            val big: Bitmap
            var sUsed = s
            if (kind == Kind.ONNX) {
                big = OnnxEngine.run(block, o.tile)
                sUsed = big.width / block.width             // the model decides its own scale
            } else {
                big = Bitmap.createBitmap(block.width * s, block.height * s, Bitmap.Config.ARGB_8888)
                while (true) {
                    val h = EngineCache.acquire(param, bin, o.model.id, s, tile, o.tta)
                    check(h != 0L) { failed }
                    val code = Native.run(h, block, big)
                    if (code == 0) break
                    EngineCache.release()                       // a failed or cancelled engine is not reused
                    check(code != -2) { "cancelled" }
                    check(tile > MIN_TILE) { failed }
                    tile = (tile / 2).coerceAtLeast(MIN_TILE)
                    onRetry(tile)
                }
            }
            // Only the centre of the block is kept: the margin was there to give the edges their context.
            canvas.drawBitmap(
                big, Rect((x0 - ex0) * sUsed, (y0 - ey0) * sUsed, (x1 - ex0) * sUsed, (y1 - ey0) * sUsed),
                Rect(edgeX(x0), edgeY(y0), edgeX(x1), edgeY(y1)), paint
            )
            big.recycle()
            if (block !== src) block.recycle()
        }
        val alpha = Native.hasTransparency(src)
        if (alpha) check(Native.applyAlpha(out, src) == 0) { failed }
        out.setHasAlpha(alpha)
        return out
    } catch (e: OutOfMemoryError) {
        out.recycle()
        throw IllegalStateException(noMemory)
    } catch (e: Throwable) {
        out.recycle()
        throw e
    }
}

/** Saves [b] to Pictures/TheScaler. A transparent result cannot be a JPG, so it is saved as PNG instead. */
fun save(c: Context, b: Bitmap, o: Opts, original: Bitmap): Uri {
    val format = if (b.hasAlpha() && o.format == "JPG") "PNG" else o.format
    val (ext, mime, fmt) = when (format) {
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
    // Keep a copy of the original so the gallery can show before/after later (reduced when it is huge).
    val kept = previewOf(original, ORIGINAL_PIXELS)
    File(c.filesDir, "originals").apply { mkdirs() }.let { d ->
        File(d, "$name.png").outputStream().use { kept.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    if (kept !== original) kept.recycle()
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

/** Deletes results from the gallery together with their stored originals. */
fun deleteItems(c: Context, items: List<Item>) {
    for (it in items) {
        runCatching { c.contentResolver.delete(it.uri, null, null) }
        originalFile(c, it.name).delete()
    }
}

/** [which]: WallpaperManager.FLAG_SYSTEM (home), FLAG_LOCK, or both or-ed together. */
fun setWallpaper(c: Context, uri: Uri, which: Int): Boolean = runCatching {
    val wm = WallpaperManager.getInstance(c)
    if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) return false
    val bmp = decodeFull(c, uri)
    val id = wm.setBitmap(bmp, null, true, which)      // 0 means the system refused it
    bmp.recycle()
    id != 0
}.getOrDefault(false)
