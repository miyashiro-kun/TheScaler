package com.ian.thescaler

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.provider.MediaStore
import android.text.format.Formatter
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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

/** Original on the left of a draggable line, upscaled result on the right. */
@Composable
fun Compare(before: Bitmap, after: Bitmap, modifier: Modifier = Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    val accent = MaterialTheme.colorScheme.primary
    val bi = remember(before) { before.asImageBitmap() }
    val ai = remember(after) { after.asImageBitmap() }
    Box(
        modifier.fillMaxWidth().aspectRatio(after.width.toFloat() / after.height).clip(RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(onDragStart = { split = (it.x / size.width).coerceIn(0f, 1f) }) { ch, _ ->
                    split = (ch.position.x / size.width).coerceIn(0f, 1f)
                }
            }
    ) {
        Image(ai, t("Upscaled"), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(bi, t("Original"), Modifier.fillMaxSize().drawWithClip(split), contentScale = ContentScale.FillBounds)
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

private fun Modifier.drawWithClip(split: Float) = this.then(Modifier.drawWithContent {
    clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
})

/** Only the newest [limit] results. Thumbnails are loaded lazily by [Thumb], not here. */
@Composable
fun rememberUpscaled(key: Any, limit: Int): List<Item> {
    val c = LocalContext.current.applicationContext
    var list by remember { mutableStateOf<List<Item>>(emptyList()) }
    LaunchedEffect(key) { list = withContext(Dispatchers.IO) { listUpscaled(c).take(limit) } }
    return list
}

@Composable
fun Thumb(item: Item, modifier: Modifier, onOpen: (Item) -> Unit, ratio: Float = 1f, corner: androidx.compose.ui.unit.Dp = 20.dp) {
    val c = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    val thumb by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { c.contentResolver.loadThumbnail(item.uri, Size(512, 512), null) }.getOrNull()
        }
    }
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (thumb != null) 1f else 0f, androidx.compose.animation.core.spring(0.8f, 300f), label = "thumbIn"
    )
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        modifier.aspectRatio(ratio).pressScale(src, 0.96f).glass(RoundedCornerShape(corner), tint = cs.surfaceVariant, alphaOverride = 0.5f)
            .clickable(interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current) { onOpen(item) }
    ) {
        thumb?.let { bmp ->
            Image(
                remember(bmp) { bmp.asImageBitmap() }, item.name,
                Modifier.fillMaxSize().graphicsLayer { alpha = shown; scaleX = 0.92f + 0.08f * shown; scaleY = 0.92f + 0.08f * shown },
                contentScale = ContentScale.Crop
            )
        }
    }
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
fun Viewer(item: Item, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val cs = MaterialTheme.colorScheme
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    var info by remember { mutableStateOf<ImageInfo?>(null) }
    var modelLabel by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(item) {
        withContext(Dispatchers.IO) {
            info = runCatching { imageInfo(c, item) }.getOrNull()
            modelLabel = modelLabelFor(c, item.name)
            after = runCatching { decodeFull(c, item.uri) }.getOrNull()
            before = originalFile(c, item.name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        }
    }
    fun share() = ctx.startActivity(
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType(c.contentResolver.getType(item.uri) ?: "image/*")
                .putExtra(Intent.EXTRA_STREAM, item.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )

    Column(Modifier.fillMaxSize()) {
        // Top bar: back on the left, share and delete on the right.
        TopRow("", onClose) {
            GlassIconButton({ share() }) { Icon(Icons.Filled.Share, t("Share"), tint = cs.onSurface) }
            GlassIconButton({ confirm = true }) { Icon(Icons.Filled.Delete, t("Delete"), tint = cs.onSurface) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val a = after
            val b = before
            when {
                a == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                b != null -> {
                    Compare(b, a)
                    Text(t("Drag the line to compare"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                else -> {
                    Image(
                        remember(a) { a.asImageBitmap() }, item.name,
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), contentScale = ContentScale.FillWidth
                    )
                    Text(t("Original not available for this image"), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            // Model pill, then the file details.
            modelLabel?.let { Pill(it) }
            info?.let { DetailsCard(it) }
        }
    }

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
