package com.ian.thescaler

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
        Image(ai, "Upscaled", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(bi, "Original", Modifier.fillMaxSize().drawWithClip(split), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.matchParentSize()) {
            val x = size.width * split
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx())
            drawCircle(Color.White, 18.dp.toPx(), Offset(x, size.height / 2))
            drawLine(accent, Offset(x - 7.dp.toPx(), size.height / 2), Offset(x + 7.dp.toPx(), size.height / 2), 3.dp.toPx(), StrokeCap.Round)
        }
        Text(
            "Before",
            Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp),
            Color.White, style = MaterialTheme.typography.labelMedium
        )
        Text(
            "After",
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
fun Thumb(item: Item, modifier: Modifier, onOpen: (Item) -> Unit) {
    val c = LocalContext.current.applicationContext
    val thumb by produceState<Bitmap?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { c.contentResolver.loadThumbnail(item.uri, Size(300, 300), null) }.getOrNull()
        }
    }
    Box(modifier.aspectRatio(1f).glass(RoundedCornerShape(20.dp)).clickable { onOpen(item) }) {
        thumb?.let { bmp ->
            Image(remember(bmp) { bmp.asImageBitmap() }, item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(item) {
        withContext(Dispatchers.IO) {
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
        TopRow(item.name, onClose) {
            GlassIconButton({ share() }) { Icon(Icons.Filled.Share, "Share", tint = cs.onSurface) }
            GlassIconButton({ confirm = true }) { Icon(Icons.Filled.Delete, "Delete", tint = cs.onSurface) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val a = after
            val b = before
            when {
                a == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                b != null -> {
                    Compare(b, a)
                    Text("Drag the line to compare", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                else -> {
                    Image(
                        remember(a) { a.asImageBitmap() }, item.name,
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)), contentScale = ContentScale.FillWidth
                    )
                    Text("Original not available for this image", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Delete this image?") },
        text = { Text("It will be removed from your gallery and can't be restored.") },
        confirmButton = {
            TextButton({
                confirm = false
                runCatching { c.contentResolver.delete(item.uri, null, null) }
                originalFile(c, item.name).delete()
                onClose()
            }) { Text("Delete") }
        },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } }
    )
}
