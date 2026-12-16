package com.ian.thescaler

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
        val part = File(dir, "${out.name}.part")     // only a complete, checked file gets the .apk name
        val conn = URL(info.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 30_000
        try {
            check(conn.responseCode == 200)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.size
            conn.inputStream.use { i ->
                part.outputStream().use { o ->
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
            if (total > 0) check(part.length() == total)
            check(c.packageManager.getPackageArchiveInfo(part.path, 0) != null)   // not a broken / HTML file
            check(part.renameTo(out))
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

/** Update state lives outside the UI, so closing the modal or switching tabs never stops a download. */
object Updates {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    var info by mutableStateOf<UpdateInfo?>(null); private set
    var file by mutableStateOf<File?>(null); private set
    var downloading by mutableStateOf(false); private set
    var progress by mutableFloatStateOf(0f); private set
    var error by mutableStateOf<String?>(null); private set      // English key, translated when shown
    var showDialog by mutableStateOf(false)

    suspend fun check(c: Context, ignoredBuild: Int) {
        if (downloading || !info?.url.isNullOrEmpty()) return
        val current = installedBuild(c)
        // Restore an APK downloaded earlier; delete leftovers that are already installed.
        File(c.cacheDir, "updates").listFiles()?.forEach { f ->
            val build = Regex("""TheScaler-(\d+)\.apk""").matchEntire(f.name)?.groupValues?.get(1)?.toIntOrNull()
            if (build != null && build > current) { file = f; info = UpdateInfo(build, "", "", f.length()) }
            else f.delete()
        }
        val latest = fetchLatest()?.takeIf { it.build > current } ?: return
        if (downloading) return
        if (latest.build != info?.build) file = null
        info = latest
        showDialog = latest.build != ignoredBuild
    }

    fun download(c: Context) {
        val target = info ?: return
        if (downloading) return
        downloading = true; progress = 0f; error = null; file = null
        val previous = job
        job = scope.launch {
            previous?.join()                 // let a cancelled download release its file first
            val f = downloadApk(c, target) { progress = it }
            downloading = false
            file = f
            if (f == null) error = "Download failed. Check your connection."
            else if (showDialog) install(c)  // modal closed: wait for the user to tap Install
        }
    }

    fun cancel() { job?.cancel(); downloading = false; error = null }

    fun delete() {
        file?.delete(); file = null; error = null
        if (info?.url.isNullOrEmpty()) info = null    // restored while offline: nothing to re-download
    }

    fun install(c: Context) {
        val f = file?.takeIf { it.exists() } ?: run { delete(); return }
        error = null
        if (installApk(c, f)) showDialog = false
        else error = "Allow installs from this app, then tap Install again."
    }
}

/** Progress text and bar, shared by the modal and the Settings card. */
@Composable
private fun DownloadProgress() {
    Text(t("Downloading… %d%%", (Updates.progress * 100).toInt()), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    LinearProgressIndicator(progress = { Updates.progress }, modifier = Modifier.fillMaxWidth())
}

/** "New build available" modal. Tapping outside only hides it; the download keeps running. */
@Composable
fun UpdateDialog(info: UpdateInfo, current: Int, onIgnore: () -> Unit) {
    val c = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { Updates.showDialog = false },
        title = { Text(t("New build available")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("Build %d is available. You have build %d.", info.build, current))
                if (info.size > 0) Text(
                    "%.1f MB".format(java.util.Locale.ROOT, info.size / 1_048_576f),
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                )
                if (Updates.downloading) DownloadProgress()
                Updates.error?.let { Text(t(it), color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !Updates.downloading, onClick = {
                if (Updates.file != null) Updates.install(c) else Updates.download(c)
            }) { Text(if (Updates.file != null) t("Install") else t("Download and install")) }
        },
        dismissButton = { TextButton({ Updates.cancel(); Updates.showDialog = false; onIgnore() }) { Text(t("Ignore")) } }
    )
}

/** Settings card under About: shown whenever a newer build exists. */
@Composable
fun UpdateCard() {
    val info = Updates.info ?: return
    val c = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    SectionTitle(t("App update"))
    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Build %d is available. You have build %d.", info.build, installedBuild(c)),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            Updates.error?.let { Text(t(it), color = cs.error, style = MaterialTheme.typography.bodySmall) }
            when {
                Updates.downloading -> {
                    DownloadProgress()
                    OutlinedButton({ Updates.cancel() }) { Text(t("Cancel download")) }
                }
                Updates.file != null -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ Updates.install(c) }) { Text(t("Install")) }
                    OutlinedButton({ Updates.delete() }) { Text(t("Delete update file")) }
                }
                else -> Button({ Updates.download(c) }) { Text(t("Download")) }
            }
        }
    }
}
