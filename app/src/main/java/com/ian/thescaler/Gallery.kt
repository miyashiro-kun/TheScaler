package com.ian.thescaler

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.app.WallpaperManager
import android.widget.Toast
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.material.icons.filled.Check
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Light and dark squares behind a transparent image. */
fun Modifier.checker(show: Boolean): Modifier = if (!show) this else this.drawBehind {
    val sq = 10.dp.toPx()
    drawRect(Color.White)
    val cols = Math.ceil((size.width / sq).toDouble()).toInt()
    val rows = Math.ceil((size.height / sq).toDouble()).toInt()
    for (r in 0 until rows) for (c in 0 until cols)
        if ((r + c) % 2 == 1) drawRect(Color(0xFFD0D0D0), Offset(c * sq, r * sq), ComposeSize(sq, sq))
}

/**
 * Original on the left of a draggable line, upscaled result on the right ([before] = null shows just the result).
 * Pinch (or double-tap) to zoom, drag to move around when zoomed. With one finger and no zoom the page can still scroll,
 * and the line is dragged from anywhere; once zoomed, only from close to the line.
 */
@Composable
fun Compare(before: Bitmap?, after: Bitmap, modifier: Modifier = Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    var zoom by remember(after) { mutableFloatStateOf(1f) }
    var pan by remember(after) { mutableStateOf(Offset.Zero) }
    val accent = MaterialTheme.colorScheme.primary
    val bi = remember(before) { before?.asImageBitmap() }
    val ai = remember(after) { after.asImageBitmap() }
    fun clamp(o: Offset, z: Float, w: Float, h: Float) = Offset(o.x.coerceIn(w * (1f - z), 0f), o.y.coerceIn(h * (1f - z), 0f))
    // Both pictures move together; the line stays where it is on screen.
    val layer: GraphicsLayerScope.() -> Unit = {
        scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y
        transformOrigin = TransformOrigin(0f, 0f)
    }
    Box(
        modifier.fillMaxWidth().aspectRatio(after.width.toFloat() / after.height).clip(RoundedCornerShape(24.dp))
            .checker(after.hasAlpha())
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { p ->
                    if (zoom > 1.01f) { zoom = 1f; pan = Offset.Zero }
                    else { val nz = 3f; pan = clamp(p - (p - pan) * (nz / zoom), nz, size.width.toFloat(), size.height.toFloat()); zoom = nz }
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) continue          // the line is being dragged
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || zoom > 1f) {
                            val z = event.calculateZoom()
                            val d = event.calculatePan()
                            if (z != 1f || d != Offset.Zero) {
                                val c = event.calculateCentroid(useCurrent = false)
                                val nz = (zoom * z).coerceIn(1f, 8f)
                                val moved = c - (c - pan) * (nz / zoom) + d
                                zoom = nz
                                pan = clamp(moved, nz, size.width.toFloat(), size.height.toFloat())
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .then(if (before == null) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val near = Math.abs(down.position.x - size.width * split) <= 40.dp.toPx()
                    if (zoom > 1.001f && !near) return@awaitEachGesture
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } >= 2) break          // a pinch: leave it to the zoom gesture
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        if (!dragging) {
                            val dx = ch.position.x - down.position.x
                            val dy = ch.position.y - down.position.y
                            if (maxOf(Math.abs(dx), Math.abs(dy)) > viewConfiguration.touchSlop) {
                                if (Math.abs(dx) > Math.abs(dy)) dragging = true else break   // vertical: the page scrolls
                            }
                        }
                        if (dragging) {
                            split = (ch.position.x / size.width).coerceIn(0f, 1f)
                            ch.consume()
                        }
                    }
                }
            })
    ) {
        Image(ai, t("Upscaled"), Modifier.fillMaxSize().graphicsLayer(layer), contentScale = ContentScale.FillBounds)
        if (bi != null) {
            Box(Modifier.fillMaxSize().drawWithClip(split)) {
                Image(bi, t("Original"), Modifier.fillMaxSize().graphicsLayer(layer), contentScale = ContentScale.FillBounds)
            }
            Canvas(Modifier.matchParentSize()) {
                val x = size.width * split
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
                drawCircle(Color.White, 18.dp.toPx(), Offset(x, size.height / 2))
                drawLine(accent, Offset(x - 7.dp.toPx(), size.height / 2), Offset(x + 7.dp.toPx(), size.height / 2), 3.dp.toPx(), StrokeCap.Round)
            }
            Text(
                t("Before"),
                Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
                Color.White, style = MaterialTheme.typography.labelMedium
            )
            Text(
                t("After"),
                Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
                Color.White, style = MaterialTheme.typography.labelMedium
            )
        }
    }
}

private fun Modifier.drawWithClip(split: Float) = this.then(Modifier.drawWithContent {
    clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
})

private var lastUpscaled: List<Item> = emptyList()

private val thumbCache = object : android.util.LruCache<android.net.Uri, Bitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: android.net.Uri, value: Bitmap) = value.byteCount
}

/** Only the newest [limit] results. Thumbnails are loaded lazily by [Thumb], not here. */
@Composable
fun rememberUpscaled(key: Any, limit: Int): List<Item> {
    val c = LocalContext.current.applicationContext
    var list by remember { mutableStateOf(lastUpscaled.take(limit)) }
    LaunchedEffect(key) {
        val all = withContext(Dispatchers.IO) { listUpscaled(c) }
        lastUpscaled = all
        list = all.take(limit)
    }
    return list
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Thumb(
    item: Item, modifier: Modifier, onOpen: (Item) -> Unit, ratio: Float = 1f, corner: androidx.compose.ui.unit.Dp = 20.dp,
    selectMode: Boolean = false, selected: Boolean = false, onLongPress: (() -> Unit)? = null,
) {
    val c = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    val thumb by produceState<Bitmap?>(thumbCache.get(item.uri), item.uri) {
        if (value == null) value = withContext(Dispatchers.IO) {
            runCatching { c.contentResolver.loadThumbnail(item.uri, Size(512, 512), null) }.getOrNull()
        }?.also { thumbCache.put(item.uri, it) }
    }
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (thumb != null) 1f else 0f, androidx.compose.animation.core.spring(0.8f, 300f), label = "thumbIn"
    )
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier.aspectRatio(ratio).pressScale(src, 0.96f).glass(RoundedCornerShape(corner), tint = cs.surfaceVariant, alphaOverride = 0.5f)
            .combinedClickable(
                interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current,
                onLongClick = onLongPress, onClick = { onOpen(item) }
            )
    ) {
        thumb?.let { bmp ->
            Image(
                remember(bmp) { bmp.asImageBitmap() }, item.name,
                Modifier.fillMaxSize().graphicsLayer { alpha = shown; scaleX = 0.92f + 0.08f * shown; scaleY = 0.92f + 0.08f * shown },
                contentScale = ContentScale.Crop
            )
        }
        if (selectMode) {
            if (selected) Box(
                Modifier.matchParentSize().clip(RoundedCornerShape(corner)).background(cs.primary.copy(alpha = 0.25f))
                    .border(3.dp, cs.primary, RoundedCornerShape(corner))
            )
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape)
                    .background(if (selected) cs.primary else Color.Black.copy(alpha = 0.35f)).border(2.dp, Color.White, CircleShape),
                Alignment.Center
            ) { if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = cs.onPrimary) }
        }
    }
}

/** Share one image, or several at once. */
fun shareItems(ctx: Context, items: List<Item>) {
    if (items.isEmpty()) return
    val c = ctx.applicationContext
    val intent = if (items.size == 1)
        Intent(Intent.ACTION_SEND).setType(c.contentResolver.getType(items[0].uri) ?: "image/*").putExtra(Intent.EXTRA_STREAM, items[0].uri)
    else
        Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(items.map { it.uri }))
    ctx.startActivity(Intent.createChooser(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** File details shown under the preview. */
class ImageInfo(val name: String, val width: Int, val height: Int, val size: Long, val location: String, val format: String)

fun imageInfo(c: Context, item: Item): ImageInfo {
    var name = item.name
    var size = 0L
    var w = 0
    var h = 0
    var rel = "Pictures/TheScaler/"
    runCatching {
        c.contentResolver.query(
            item.uri,
            arrayOf(
                MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT, MediaStore.Images.Media.RELATIVE_PATH
            ), null, null, null
        )?.use {
            if (it.moveToFirst()) {
                it.getString(0)?.let { n -> name = n }
                size = it.getLong(1); w = it.getInt(2); h = it.getInt(3)
                it.getString(4)?.let { r -> rel = r }
            }
        }
    }
    if (w <= 0 || h <= 0) runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        w = o.outWidth; h = o.outHeight
    }
    if (size <= 0) size = runCatching { c.contentResolver.openFileDescriptor(item.uri, "r")?.use { it.statSize } }.getOrNull() ?: 0L
    if (!rel.endsWith("/")) rel += "/"
    val location = Environment.getExternalStorageDirectory().path + "/" + rel
    return ImageInfo(name, w, h, size, location, name.substringAfterLast('.', "").uppercase())
}

/** Item names look like "<model-id>_<timestamp>.<ext>"; turn that back into the model's display name. */
fun modelLabelFor(c: Context, fileName: String): String {
    val id = fileName.substringBeforeLast('.').replace(Regex("_\\d+$"), "")
    (BUILTIN + customModels(c)).firstOrNull { it.id == id }?.let { return it.label.removeSuffix(" (custom)") }
    return id.replace('-', ' ').replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
fun Pill(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Text(
        text, modifier.clip(shape).background(cs.primary.copy(alpha = 0.14f)).border(1.dp, cs.primary.copy(alpha = 0.35f), shape)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.primary,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SmallLabel(label)
        Text(value, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun DetailsCard(info: ImageInfo) {
    val c = LocalContext.current
    GlassCard(Modifier.fillMaxWidth()) {
        SelectionContainer {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                DetailRow(
                    t("Resolution"),
                    if (info.width > 0 && info.height > 0)
                        "${info.width} × ${info.height} px  ·  %.1f MP".format(java.util.Locale.ROOT, info.width.toLong() * info.height / 1e6)
                    else t("Unknown")
                )
                DetailRow(t("File name"), info.name)
                DetailRow(t("Location"), info.location)
                DetailRow(t("Size"), if (info.size > 0) Formatter.formatShortFileSize(c, info.size) else t("Unknown"))
                if (info.format.isNotEmpty()) DetailRow(t("Format"), info.format)
            }
        }
    }
}

@Composable
fun Viewer(item: Item, ui: UiState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val cs = MaterialTheme.colorScheme
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var info by remember { mutableStateOf<ImageInfo?>(null) }
    var modelLabel by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var wallpaper by remember { mutableStateOf(false) }
    LaunchedEffect(item) {
        withContext(Dispatchers.IO) {
            info = runCatching { imageInfo(c, item) }.getOrNull()
            modelLabel = modelLabelFor(c, item.name)
            after = runCatching { decodeFull(c, item.uri) }.getOrNull()
            before = originalFile(c, item.name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }?.let { previewOf(it) }
        }
    }
    fun share() = shareItems(ctx, listOf(item))

    val a = after
    val b = before
    val land = isLandscape()
    val top: @Composable () -> Unit = {
        // Top bar: back on the left, share and delete on the right.
        TopRow("", onClose) {
            GlassIconButton({ share() }) { Icon(Icons.Filled.Share, t("Share"), tint = cs.onSurface) }
            GlassIconButton({ confirm = true }) { Icon(Icons.Filled.Delete, t("Delete"), tint = cs.onSurface) }
        }
    }
    val rest: @Composable ColumnScope.() -> Unit = {
        if (a != null) Text(
            t(if (b != null) "Drag the line to compare · pinch to zoom" else "Original not available for this image"),
            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
        )
        if (a != null) PrimaryButton(t("Set as wallpaper"), Modifier.fillMaxWidth(), onClick = { wallpaper = true })
        // Model pill, then the file details.
        modelLabel?.let { Pill(it) }
        info?.let { DetailsCard(it) }
    }
    if (land) {
        // Landscape: the picture fills the left side, the actions and file details sit on the right.
        Row(Modifier.fillMaxSize().padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp), Alignment.Center) {
                if (a == null) LinearProgressIndicator(Modifier.fillMaxWidth(0.6f))
                else Compare(b, a, Modifier.widthIn(max = maxHeight * (a.width.toFloat() / a.height)))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                top()
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), content = rest
                )
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            top()
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (a == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else Compare(b, a)
                rest()
            }
        }
    }

    ui.wallpaperPhase?.let { ph ->
        StatusToast(
            phase = ph, loadingText = t("Setting wallpaper…"), successText = t("Wallpaper set"),
            failureText = t("Couldn't set the wallpaper"), detail = ui.wallpaperWhere, onDismiss = { ui.wallpaperPhase = null }
        )
    }

    if (wallpaper) AlertDialog(
        onDismissRequest = { wallpaper = false },
        title = { Text(t("Set as wallpaper")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("Choose where to use this image"), color = cs.onSurfaceVariant)
                listOf(
                    t("Home screen") to WallpaperManager.FLAG_SYSTEM,
                    t("Lock screen") to WallpaperManager.FLAG_LOCK,
                    t("Both") to (WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK),
                ).forEach { (label, flag) ->
                    FilledTonalButton({
                        wallpaper = false
                        ui.applyWallpaper(c, item.uri, flag, label)
                    }, Modifier.fillMaxWidth()) { Text(label) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton({ wallpaper = false }) { Text(t("Cancel")) } }
    )

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(t("Delete this image?")) },
        text = { Text(t("It will be removed from your gallery and can't be restored.")) },
        confirmButton = {
            TextButton({
                confirm = false
                runCatching { c.contentResolver.delete(item.uri, null, null) }
                originalFile(c, item.name).delete()
                onClose()
            }) { Text(t("Delete")) }
        },
        dismissButton = { TextButton({ confirm = false }) { Text(t("Cancel")) } }
    )
}
