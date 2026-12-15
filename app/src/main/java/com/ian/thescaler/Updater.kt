package com.ian.thescaler

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** GitHub repository whose Releases are checked for new builds (must be public). */
const val UPDATE_REPO = "miyashiro-kun/TheScaler"

class UpdateInfo(val build: Int, val title: String, val url: String, val size: Long)

/** The build number of the installed app (the workflow sets versionCode = run number). */
fun installedBuild(c: Context): Int =
    runCatching { c.packageManager.getPackageInfo(c.packageName, 0).longVersionCode.toInt() }.getOrDefault(0)

/** Latest GitHub release with an .apk attached, or null if none / offline. Release tags look like "build-12". */
suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = (URL("https://api.github.com/repos/$UPDATE_REPO/releases/latest").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "TheScaler")
        }
        try {
            if (conn.responseCode != 200) return@runCatching null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val build = Regex("""\d+""").findAll(json.getString("tag_name")).lastOrNull()?.value?.toIntOrNull()
                ?: return@runCatching null
            val assets = json.getJSONArray("assets")
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.getString("name").endsWith(".apk"))
                    return@runCatching UpdateInfo(build, json.optString("name"), a.getString("browser_download_url"), a.optLong("size"))
            }
            null
        } finally { conn.disconnect() }
    }.getOrNull()
}

/** Downloads the APK into the cache and checks that Android can parse it. Null on any failure. */
suspend fun downloadApk(c: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = File(c.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "TheScaler-${info.build}.apk")
        val conn = URL(info.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            check(conn.responseCode == 200)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { i ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        ensureActive()
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (total > 0) check(out.length() == total)
            check(c.packageManager.getPackageArchiveInfo(out.path, 0) != null)   // not a broken / HTML file
            out
        } finally { conn.disconnect() }
    }.getOrNull()
}

/** Opens Android's installer. If this app may not install apps yet, opens that setting instead and returns false. */
fun installApk(ctx: Context, f: File): Boolean {
    if (!ctx.packageManager.canRequestPackageInstalls()) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return false
    }
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    return true
}

/** "New build available" modal. [onClose] gets true when the user chose Ignore (do not ask again for this build). */
@Composable
fun UpdateDialog(info: UpdateInfo, current: Int, onClose: (ignore: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var progress by remember { mutableStateOf<Float?>(null) }       // null = not downloading
    var error by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var file by remember { mutableStateOf<File?>(null) }

    AlertDialog(
        onDismissRequest = { job?.cancel(); onClose(false) },
        title = { Text(t("New build available")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("Build %d is available. You have build %d.", info.build, current))
                if (info.size > 0) Text(
                    "%.1f MB".format(java.util.Locale.ROOT, info.size / 1_048_576f),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                progress?.let {
                    Text(t("Downloading… %d%%", (it * 100).toInt()), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    WavyProgress()
                }
                error?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = progress == null, onClick = {
                error = null
                val ready = file
                if (ready != null) {
                    if (installApk(ctx, ready)) onClose(false) else error = t("Allow installs from this app, then tap Download and install again.")
                } else {
                    progress = 0f
                    job = scope.launch {
                        val f = downloadApk(c, info) { progress = it }
                        progress = null
                        if (f == null) error = t("Download failed. Check your connection.")
                        else {
                            file = f
                            if (installApk(ctx, f)) onClose(false) else error = t("Allow installs from this app, then tap Download and install again.")
                        }
                    }
                }
            }) { Text(t("Download and install")) }
        },
        dismissButton = { TextButton({ job?.cancel(); onClose(true) }) { Text(t("Ignore")) } }
    )
}
