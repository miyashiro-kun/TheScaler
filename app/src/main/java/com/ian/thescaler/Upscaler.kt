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

object Native {
    init { System.loadLibrary("upscale") }
    /** true = ask the running upscale to stop at the next tile; false = clear the request. */
    external fun setCancel(v: Boolean)
    /** 60..100: below 100 the engine pauses between tiles. */
    external fun setGpuLimit(percent: Int)
    external fun upscale(param: String, bin: String, pixels: IntArray, w: Int, h: Int,
                         scale: Int, tile: Int, tta: Boolean): IntArray?
}

const val MAX_PIXELS = 1_000_000

class Model(val id: String, val label: String, val custom: Boolean) {
    // Custom models name their scale like "name-x2" or "name-2x"; default is 4.
    val scale = Regex("""x(\d)|(\d)x""").find(id)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt() ?: 4
}

class Opts(val model: Model, val outScale: Int, val tile: Int, val tta: Boolean, val format: String, val quality: Int, val gpu: Int)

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

fun upscale(c: Context, src: Bitmap, o: Opts): Bitmap {
    val (param, bin) = files(c, o.model)
    val w = src.width
    val h = src.height
    val px = IntArray(w * h)
    src.getPixels(px, 0, w, 0, 0, w, h)
    val s = o.model.scale
    Native.setGpuLimit(o.gpu)
    val res = checkNotNull(Native.upscale(param, bin, px, w, h, s, o.tile, o.tta)) {
        t("Upscaling failed. A Vulkan GPU is required, or try a smaller tile size.") }
    val big = Bitmap.createBitmap(res, w * s, h * s, Bitmap.Config.ARGB_8888)
    return if (o.outScale == s) big else Bitmap.createScaledBitmap(big, w * o.outScale, h * o.outScale, true)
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
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("Pictures/TheScaler%"),
        "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use {
        while (it.moveToNext())
            out += Item(android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it.getLong(0)), it.getString(1))
    }
    return out
}

class Item(val uri: Uri, val name: String)

fun decodeFull(c: Context, uri: Uri): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val m = maxOf(info.size.width, info.size.height)
        if (m > 4096) d.setTargetSize(info.size.width * 4096 / m, info.size.height * 4096 / m)
    }
