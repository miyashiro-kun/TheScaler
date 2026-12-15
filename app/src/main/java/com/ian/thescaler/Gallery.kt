package com.ian.thescaler

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** Original on the left of a draggable line, upscaled result on the right. */
@Composable
fun Compare(before: Bitmap, after: Bitmap) {
    var split by remember { mutableFloatStateOf(0.5f) }
    Box(Modifier.fillMaxWidth().aspectRatio(after.width.toFloat() / after.height).clipToBounds()
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { split = (it.x / size.width).coerceIn(0f, 1f) }) { ch, _ ->
                split = (ch.position.x / size.width).coerceIn(0f, 1f)
            }
        }) {
        Image(after.asImageBitmap(), "Upscaled", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(before.asImageBitmap(), "Original", Modifier.fillMaxSize().drawWithClip(split), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.matchParentSize()) {
            val x = size.width * split
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 4.dp.toPx())
            drawCircle(Color.White, 20.dp.toPx(), Offset(x, size.height / 2))
            drawLine(Color.DarkGray, Offset(x - 8.dp.toPx(), size.height / 2), Offset(x + 8.dp.toPx(), size.height / 2), 3.dp.toPx())
        }
        Text("Before", Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(0.55f)).padding(6.dp), Color.White)
        Text("After", Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(0.55f)).padding(6.dp), Color.White)
    }
}

private fun Modifier.drawWithClip(split: Float) = this.then(Modifier.drawWithContent {
    clipRect(right = size.width * split) { this@drawWithContent.drawContent() }
})

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Gallery(onBack: () -> Unit, onOpen: (Item) -> Unit) {
    val c = LocalContext.current.applicationContext
    var items by remember { mutableStateOf<List<Pair<Item, Bitmap?>>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        items = withContext(Dispatchers.IO) {
            listUpscaled(c).take(120).map { it to runCatching { c.contentResolver.loadThumbnail(it.uri, Size(300, 300), null) }.getOrNull() }
        }
        loaded = true
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Gallery") }, navigationIcon = { TextButton(onBack) { Text("Back") } }) }) { pad ->
        if (loaded && items.isEmpty()) Box(Modifier.padding(pad).fillMaxSize(), Alignment.Center) { Text("No upscaled images yet") }
        LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.padding(pad).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(items.size) { i ->
                val (item, thumb) = items[i]
                Box(Modifier.aspectRatio(1f).clickable { onOpen(item) }) {
                    thumb?.let { Image(it.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Viewer(item: Item, onClose: () -> Unit) {
    val c = LocalContext.current.applicationContext
    var after by remember { mutableStateOf<Bitmap?>(null) }
    var before by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item) {
        withContext(Dispatchers.IO) {
            after = runCatching { decodeFull(c, item.uri) }.getOrNull()
            before = originalFile(c, item.name).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text(item.name, maxLines = 1) }, navigationIcon = { TextButton(onClose) { Text("Back") } },
        actions = { TextButton({
            runCatching { c.contentResolver.delete(item.uri, null, null) }
            originalFile(c, item.name).delete()
            onClose()
        }) { Text("Delete") } }) }) { pad ->
        Column(Modifier.padding(pad).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val a = after
            val b = before
            when {
                a == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                b != null -> { Compare(b, a); Text("Drag the line to compare") }
                else -> { Image(a.asImageBitmap(), item.name, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
                    Text("Original not available for this image") }
            }
        }
    }
}
