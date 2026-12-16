package com.ian.thescaler

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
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

private fun updatesDir(c: Context) = File(c.cacheDir, "updates").apply { mkdirs() }
private fun apkFile(c: Context, i: UpdateInfo) = File(updatesDir(c), "TheScaler-${i.build}.apk")
private fun partFile(c: Context, i: UpdateInfo) = File(updatesDir(c), "TheScaler-${i.build}.apk.part")

fun megabytes(b: Long) = "%.1f MB".format(java.util.Locale.ROOT, b / 1_048_576f)

enum class UpStage { Idle, Checking, UpToDate, Available, Downloading, Paused, Ready, Failed }

/**
 * Update state that lives as long as the app process, not as long as a dialog. The download runs in [appScope],
 * so closing the modal does not stop it; the Settings card and the modal both just show this state.
 * A download can be paused (the partial file is kept and resumed with an HTTP Range request) or cancelled.
 */
object UpdateManager {
    var stage by mutableStateOf(UpStage.Idle); private set
    var info by mutableStateOf<UpdateInfo?>(null); private set
    var done by mutableLongStateOf(0L); private set
    var total by mutableLongStateOf(0L); private set
    var errorMsg by mutableStateOf<String?>(null); private set
    var file by mutableStateOf<File?>(null); private set

    private enum class Stop { None, Pause, Cancel }
    private var job: Job? = null
    private var gen = 0                       // bumped on every start/pause/cancel; stale coroutines stop touching the state
    @Volatile private var stop = Stop.None
    @Volatile private var conn: HttpURLConnection? = null

    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f

    /** Looks for a newer release. Does nothing while a download is running or finished. */
    suspend fun checkForUpdate(c: Context) {
        if (stage == UpStage.Checking || stage == UpStage.Downloading || stage == UpStage.Paused || stage == UpStage.Ready) return
        stage = UpStage.Checking
        errorMsg = null
        val latest = fetchLatest()
        if (latest == null) {
            errorMsg = t("Couldn't check for updates. Check your connection.")
            stage = if (info != null) UpStage.Available else UpStage.Failed
            return
        }
        withContext(Dispatchers.IO) {
            updatesDir(c).listFiles()?.forEach { if (!it.name.startsWith("TheScaler-${latest.build}.apk")) it.delete() }
        }
        if (latest.build <= installedBuild(c)) { info = null; stage = UpStage.UpToDate; return }
        info = latest
        val apk = apkFile(c, latest)
        val part = partFile(c, latest)
        val restored = withContext(Dispatchers.IO) {
            when {
                apk.exists() && (latest.size <= 0 || apk.length() == latest.size) &&
                    c.packageManager.getPackageArchiveInfo(apk.path, 0) != null -> 2     // already downloaded earlier
                part.exists() && part.length() > 0 -> 1                                   // partial download from before
                else -> 0
            }
        }
        total = latest.size
        when (restored) {
            2 -> { file = apk; done = apk.length(); stage = UpStage.Ready }
            1 -> { done = part.length(); stage = UpStage.Paused }
            else -> { done = 0; stage = UpStage.Available }
        }
    }

    /** Starts a new download, or resumes a paused / failed one from where it stopped. */
    fun start(c: Context) {
        val i = info ?: return
        if (stage != UpStage.Available && stage != UpStage.Paused && stage != UpStage.Failed) return
        val me = ++gen
        errorMsg = null
        stage = UpStage.Downloading
        val old = job
        job = appScope.launch(Dispatchers.IO) {
            old?.join()                       // a paused / cancelled download must have let go of the file first
            stop = Stop.None
            try {
                download(c, i, me)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen == me) { errorMsg = t("Download failed. Check your connection."); stage = UpStage.Failed }
            } finally {
                if (stop == Stop.Cancel) partFile(c, i).delete()
            }
        }
    }

    fun pause() {
        if (stage != UpStage.Downloading) return
        gen++; stop = Stop.Pause; stage = UpStage.Paused
        interrupt()
    }

    fun cancel(c: Context) {
        val i = info ?: return
        if (stage != UpStage.Downloading && stage != UpStage.Paused && stage != UpStage.Failed) return
        val running = stage == UpStage.Downloading
        gen++; stop = Stop.Cancel; errorMsg = null
        done = 0; stage = UpStage.Available
        if (running) interrupt() else appScope.launch(Dispatchers.IO) { partFile(c, i).delete() }
    }

    /** Deletes the downloaded file (it can be downloaded again). */
    fun deleteFile(c: Context) {
        val i = info ?: return
        file = null; done = 0; errorMsg = null; stage = UpStage.Available
        appScope.launch(Dispatchers.IO) { apkFile(c, i).delete(); partFile(c, i).delete() }
    }

    private fun interrupt() {
        val cn = conn
        val j = job
        appScope.launch(Dispatchers.IO) { runCatching { cn?.disconnect() }; j?.cancel() }   // unblocks a read that is waiting on the network
    }

    private suspend fun download(c: Context, i: UpdateInfo, me: Int) {
        val apk = apkFile(c, i)
        val part = partFile(c, i)
        repeat(2) { attempt ->
            var start = if (part.exists()) part.length() else 0L
            if (i.size > 0 && start > i.size) { part.delete(); start = 0 }
            val cn = URL(i.url).openConnection() as HttpURLConnection
            conn = cn
            cn.connectTimeout = 15_000; cn.readTimeout = 30_000
            if (start > 0) cn.setRequestProperty("Range", "bytes=$start-")
            try {
                val code = cn.responseCode
                if (code == 416 && attempt == 0) { part.delete(); return@repeat }      // stale partial file: start over
                val append = when (code) {
                    206 -> true
                    200 -> false                                                        // server ignored Range: full file
                    else -> error("HTTP $code")
                }
                val len = cn.contentLengthLong
                val all = when {
                    append && len > 0 -> start + len
                    !append && len > 0 -> len
                    else -> i.size
                }
                var pos = if (append) start else 0L
                var last = 0L
                if (gen == me) { total = all; done = pos }
                cn.inputStream.use { inp ->
                    FileOutputStream(part, append).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = inp.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            pos += n
                            val now = SystemClock.elapsedRealtime()
                            if (now - last > 150 && gen == me) { last = now; done = pos }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                if (all > 0 && part.length() != all) error("incomplete")
                if (c.packageManager.getPackageArchiveInfo(part.path, 0) == null) {   // not a broken / HTML file
                    part.delete(); error("not an apk")
                }
                apk.delete()
                check(part.renameTo(apk))
                if (gen == me) { file = apk; done = apk.length(); total = apk.length(); stage = UpStage.Ready }
                return
            } finally { cn.disconnect() }
        }
    }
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

/**
 * "New build available" modal. Closing it (tap outside, back) never stops a download: it keeps running and can be
 * followed from the Update card in Settings. [onClose] gets true when the user chose Ignore.
 */
@Composable
fun UpdateDialog(current: Int, onClose: (ignore: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val cs = MaterialTheme.colorScheme
    val m = UpdateManager
    val info = m.info ?: return
    var note by remember { mutableStateOf<String?>(null) }
    var autoInstall by remember { mutableStateOf(false) }       // set once the user pressed Download here

    fun install() {
        val f = m.file ?: return
        if (installApk(ctx, f)) onClose(false) else note = t("Allow installs from this app, then tap Download and install again.")
    }
    LaunchedEffect(m.stage) { if (autoInstall && m.stage == UpStage.Ready) { autoInstall = false; install() } }

    AlertDialog(
        onDismissRequest = { onClose(false) },
        title = { Text(t("New build available")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(t("Build %d is available. You have build %d.", info.build, current))
                if (info.size > 0) Text(megabytes(info.size), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                when (m.stage) {
                    UpStage.Downloading, UpStage.Paused -> {
                        Text(
                            if (m.stage == UpStage.Paused) t("Paused") + " · ${(m.fraction * 100).toInt()}%" else t("Downloading… %d%%", (m.fraction * 100).toInt()),
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
                        )
                        if (m.stage == UpStage.Downloading && m.total <= 0) WavyProgress() else LinearProgressIndicator(progress = { m.fraction }, modifier = Modifier.fillMaxWidth())
                        Text(t("You can close this window. Follow the download in Settings."), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    UpStage.Ready -> Text(t("Ready to install"), style = MaterialTheme.typography.bodySmall, color = cs.primary)
                    else -> {}
                }
                (note ?: m.errorMsg)?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            when (m.stage) {
                UpStage.Downloading -> TextButton({ m.pause() }) { Text(t("Pause")) }
                UpStage.Paused -> TextButton({ autoInstall = true; m.start(c) }) { Text(t("Resume")) }
                UpStage.Ready -> TextButton({ install() }) { Text(t("Install")) }
                else -> TextButton({ note = null; autoInstall = true; m.start(c) }) { Text(t("Download and install")) }
            }
        },
        dismissButton = {
            when (m.stage) {
                UpStage.Downloading, UpStage.Paused -> TextButton({ m.cancel(c) }) { Text(t("Cancel")) }
                UpStage.Ready -> TextButton({ m.deleteFile(c) }) { Text(t("Delete")) }
                else -> TextButton({ onClose(true) }) { Text(t("Ignore")) }
            }
        }
    )
}

/** Status card for Settings (below About): check, download with pause / cancel, then install or delete. */
@Composable
fun UpdateCard() {
    val ctx = LocalContext.current
    val c = ctx.applicationContext
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val m = UpdateManager
    val current = remember { installedBuild(c) }
    var note by remember { mutableStateOf<String?>(null) }
    val info = m.info

    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val headline = when (m.stage) {
                UpStage.Checking -> t("Checking for updates…")
                UpStage.UpToDate -> t("You have the latest build.")
                UpStage.Downloading -> t("Downloading… %d%%", (m.fraction * 100).toInt())
                UpStage.Paused -> t("Paused") + " · ${(m.fraction * 100).toInt()}%"
                UpStage.Ready -> t("Ready to install")
                UpStage.Available, UpStage.Failed -> if (info != null) t("Build %d is available.", info.build) else t("Update")
                UpStage.Idle -> t("Update")
            }
            Text(headline, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            Text(
                t("Installed build: %d", current) + if (info != null && info.size > 0) "  ·  " + megabytes(info.size) else "",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant
            )
            when (m.stage) {
                UpStage.Checking -> WavyProgress()
                UpStage.Downloading, UpStage.Paused -> {
                    if (m.stage == UpStage.Downloading && m.total <= 0) WavyProgress()
                    else LinearProgressIndicator(progress = { m.fraction }, modifier = Modifier.fillMaxWidth())
                    if (m.total > 0) Text("${megabytes(m.done)} / ${megabytes(m.total)}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                else -> {}
            }
            (note ?: m.errorMsg)?.let { Text(it, color = cs.error, style = MaterialTheme.typography.bodySmall) }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (m.stage) {
                    UpStage.Idle, UpStage.UpToDate -> FilledTonalButton({ note = null; scope.launch { m.checkForUpdate(c) } }) { Text(t("Check for updates")) }
                    UpStage.Failed -> {
                        if (info == null) FilledTonalButton({ note = null; scope.launch { m.checkForUpdate(c) } }) { Text(t("Check for updates")) }
                        else {
                            Button({ note = null; m.start(c) }) { Text(t("Resume")) }
                            OutlinedButton({ m.cancel(c) }) { Text(t("Cancel")) }
                        }
                    }
                    UpStage.Available -> Button({ note = null; m.start(c) }) { Text(t("Download")) }
                    UpStage.Downloading -> {
                        FilledTonalButton({ m.pause() }) { Text(t("Pause")) }
                        OutlinedButton({ m.cancel(c) }) { Text(t("Cancel")) }
                    }
                    UpStage.Paused -> {
                        Button({ m.start(c) }) { Text(t("Resume")) }
                        OutlinedButton({ m.cancel(c) }) { Text(t("Cancel")) }
                    }
                    UpStage.Ready -> {
                        Button({
                            val f = m.file
                            if (f != null && !installApk(ctx, f)) note = t("Allow installs from this app, then tap Download and install again.")
                        }) { Text(t("Install")) }
                        OutlinedButton({ m.deleteFile(c) }) { Text(t("Delete")) }
                    }
                    UpStage.Checking -> {}
                }
            }
        }
    }
}
