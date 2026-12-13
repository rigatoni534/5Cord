@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.fivecord.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.fivecord.App
import com.fivecord.BuildConfig
import com.fivecord.R
import com.fivecord.net.Http
import com.fivecord.ui.MainActivity
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.glassSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** A 12Cord build on the download page. */
data class Release(
    val version: String,
    val versionCode: Int,
    val notes: String,
    val apkUrl: String?,
    val sha256: String?,
    val size: Long,
    val pageUrl: String,
)

/**
 * In-app updates, the way Pastaboard does them: check the download page whenever the app opens,
 * pop up when there's something newer, download it with a progress bar and hand it to Android's
 * package installer in one session (Android shows its own confirmation). Every download is checked
 * against the SHA-256 on the page, must be 12Cord, newer, and signed with the same key.
 */
object Updater {
    const val ActionInstallStatus = "com.fivecord.update.INSTALL_STATUS"

    /** The newest build on the download page. */
    suspend fun latest(context: Context): Release = withContext(Dispatchers.IO) {
        // GitHub Pages' CDN keeps files up to 10 minutes: a unique query skips its cache.
        val req = Request.Builder().url(BuildConfig.UPDATE_URL + "?t=" + System.currentTimeMillis())
            .cacheControl(CacheControl.FORCE_NETWORK).build()
        Http.client(context).newCall(req).execute().use { resp ->
            check(resp.isSuccessful) { "The download page returned HTTP ${resp.code}" }
            val o = JSONObject(resp.body?.string() ?: "")
            val base = BuildConfig.UPDATE_URL.substring(0, BuildConfig.UPDATE_URL.lastIndexOf('/') + 1)
            val apk = o.optString("apk").takeIf { it.isNotEmpty() }?.let { if (it.startsWith("https://")) it else base + it }
            App.get(context).prefs.setLastUpdateCheck(System.currentTimeMillis())
            Release(
                version = o.optString("name", o.optString("version")),
                versionCode = o.optInt("versionCode", 0),
                notes = o.optString("notes"),
                apkUrl = apk,
                sha256 = o.optString("sha256").takeIf { it.length == 64 }?.lowercase(),
                size = o.optLong("size", 0),
                pageUrl = o.optString("page", base),
            )
        }
    }

    fun isNewer(r: Release) = r.versionCode > BuildConfig.VERSION_CODE

    /** Downloads the APK, reporting progress 0..1, and checks it before anything installs it. */
    suspend fun download(context: Context, r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val url = requireNotNull(r.apkUrl) { "This build has no APK" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "12cord-${r.versionCode}.apk")
        // A URL unique to this build (its checksum), so no cache can hand back an older APK.
        val u = url + (if (r.sha256 == null) "" else (if ('?' in url) "&" else "?") + "sha=" + r.sha256)
        val sha = MessageDigest.getInstance("SHA-256")
        Http.client(context).newCall(Request.Builder().url(u).cacheControl(CacheControl.FORCE_NETWORK).build()).execute().use { resp ->
            check(resp.isSuccessful) { "Download failed (HTTP ${resp.code})" }
            val body = resp.body ?: error("Empty download")
            val total = body.contentLength().takeIf { it > 0 } ?: r.size
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sha.update(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        }
        val got = sha.digest().joinToString("") { "%02x".format(it) }
        if (r.sha256 != null && r.sha256 != got) {
            file.delete()
            error("The download was damaged (checksum mismatch). Try again.")
        }
        verify(context, file)
        file
    }

    private fun verify(context: Context, f: File) {
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val apk = pm.getPackageArchiveInfo(f.path, flags) ?: error("The download isn't a valid APK")
        check(apk.packageName == context.packageName) { "The APK is for a different app (${apk.packageName})" }
        check(apk.longVersionCode > BuildConfig.VERSION_CODE) { "The APK isn't newer than this version" }
        val mine = pm.getPackageInfo(context.packageName, flags).signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        val theirs = apk.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
        if (mine != null && theirs != null && mine != theirs)
            error("The update is signed with a different key. Uninstall 12Cord and install the new APK from the download page.")
    }

    /** Android asks the user to allow installs from 12Cord once. */
    fun canInstall(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** One install session; Android then shows its confirmation (MainActivity forwards it). */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply {
                setAppPackageName(context.packageName)
                if (android.os.Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("12cord.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val status = PendingIntent.getActivity(
                context, id,
                Intent(context, MainActivity::class.java).setAction(ActionInstallStatus).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            session.commit(status.intentSender)
        }
    }

    /** From MainActivity: the installer's answer. Only its own confirmation screen is opened. */
    @JvmStatic
    fun onInstallStatus(a: android.app.Activity, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                // Any app could start MainActivity with this action: open only the system installer, with no grants.
                val target = confirm.resolveActivity(a.packageManager) ?: return
                val ok = runCatching {
                    val ai = a.packageManager.getApplicationInfo(target.packageName, 0)
                    ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                }.getOrDefault(false)
                if (!ok) return
                confirm.flags = confirm.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION).inv()
                runCatching { a.startActivity(confirm) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                UpdateNotice.reportError(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "The update didn't install")
            }
        }
    }
}

/**
 * The check that runs when the app opens, and the download / install shared by the pop-up and
 * the Updates card (so a download keeps going if you leave the screen).
 */
object UpdateNotice {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var release by mutableStateOf<Release?>(null)
        private set
    /** "Later": the pop-up comes back next time the app opens. */
    var dismissed by mutableStateOf(false)
    var progress by mutableStateOf<Float?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var lastCheck = 0L
    private var wantsInstall = false

    fun reportError(e: String) { error = e }

    /** Whenever the app comes to the front. */
    @JvmStatic
    fun onAppOpened(context: Context) {
        val app = App.get(context)
        dismissed = false
        val pending = release
        if (wantsInstall && pending != null && Updater.canInstall(context)) install(context, pending)
        if (!app.prefs.autoUpdateCheck()) return
        if (System.currentTimeMillis() - lastCheck < 10 * 60_000) return
        scope.launch { checkNow(context) }
    }

    /** True if an update is out, false if up to date, null if the check failed. */
    suspend fun checkNow(context: Context): Boolean? {
        lastCheck = System.currentTimeMillis()
        val r = runCatching { Updater.latest(context.applicationContext) }.getOrElse { return null }
        release = r.takeIf { Updater.isNewer(it) && it.apkUrl != null }
        return release != null
    }

    fun install(context: Context, r: Release) {
        val app = context.applicationContext
        wantsInstall = false
        error = null
        if (!Updater.canInstall(app)) {
            wantsInstall = true
            Toast.makeText(app, "Allow 12Cord to install updates, then come back", Toast.LENGTH_LONG).show()
            Updater.openInstallPermission(app)
            return
        }
        if (progress != null) return
        progress = 0f
        scope.launch {
            runCatching { Updater.download(app, r) { p -> scope.launch { progress = p } } }
                .onSuccess { apk -> runCatching { Updater.install(app, apk) }.onFailure { error = "Couldn't start the installer: ${it.message}" } }
                .onFailure { error = it.message ?: "Download failed" }
            progress = null
        }
    }
}

private fun openPage(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun UpdateIcon() {
    Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        Sym(R.drawable.mi_download_fill, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = 32.dp)
    }
}

/** Pops up when the app opens and a newer build is out: install it right there. */
@Composable
fun UpdatePopup() {
    val context = LocalContext.current
    val r = UpdateNotice.release ?: return
    val downloading = UpdateNotice.progress
    if (UpdateNotice.dismissed && downloading == null) return
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { if (downloading == null) UpdateNotice.dismissed = true },
        icon = { UpdateIcon() },
        title = { Text("Update available", style = MaterialTheme.typography.headlineSmallEmphasized) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("12Cord ${r.version} is ready to install.", style = MaterialTheme.typography.titleMedium, color = colors.primary)
                if (r.notes.isNotBlank()) Text(r.notes.lines().take(10).joinToString("\n"), style = MaterialTheme.typography.bodyMedium)
                if (downloading != null) LinearWavyProgressIndicator(progress = { downloading }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                UpdateNotice.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
            }
        },
        confirmButton = {
            Button(onClick = { UpdateNotice.install(context, r) }, enabled = downloading == null, modifier = Modifier.testTag("update_install")) {
                Text(if (downloading != null) "Downloading… ${(downloading * 100).toInt()}%" else "Install")
            }
        },
        dismissButton = { if (downloading == null) TextButton(onClick = { UpdateNotice.dismissed = true }) { Text("Later") } },
    )
}

private sealed interface CheckState {
    data object Idle : CheckState
    data object Checking : CheckState
    data object UpToDate : CheckState
    data class Failed(val message: String) : CheckState
}

/** Settings → About: check for a newer build and install it in a couple of taps. */
@Composable
fun UpdateCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var check by remember { mutableStateOf<CheckState>(CheckState.Idle) }
    val r = UpdateNotice.release
    val downloading = UpdateNotice.progress
    val v = BuildConfig.VERSION_NAME
    fun runCheck() {
        check = CheckState.Checking
        scope.launch {
            check = when (UpdateNotice.checkNow(context)) {
                null -> CheckState.Failed("Couldn't reach the download page. Check your connection.")
                true -> CheckState.Idle
                false -> CheckState.UpToDate
            }
        }
    }
    val shape = RoundedCornerShape(24.dp)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().glassSurface(shape).testTag("update_card")) {
        Column(Modifier.padding(20.dp)) {
            val err = UpdateNotice.error ?: (check as? CheckState.Failed)?.message
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(R.drawable.mi_download, tint = MaterialTheme.colorScheme.primary, size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Updates", style = MaterialTheme.typography.titleMedium)
                    Text(
                        when {
                            downloading != null && r != null -> "Downloading ${r.version}… ${(downloading * 100).toInt()}%"
                            err != null -> err
                            r != null -> "Version ${r.version} is available"
                            check == CheckState.Checking -> "Checking…"
                            check == CheckState.UpToDate -> "You're up to date ($v)"
                            else -> "You're on $v"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (err != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (check == CheckState.Checking) LoadingIndicator(Modifier.size(32.dp))
            }
            when {
                downloading != null -> {
                    Spacer(Modifier.height(12.dp))
                    LinearWavyProgressIndicator(progress = { downloading }, modifier = Modifier.fillMaxWidth())
                }
                r != null -> {
                    if (r.notes.isNotBlank()) Text(r.notes.lines().take(4).joinToString("\n"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, modifier = Modifier.padding(top = 10.dp))
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { UpdateNotice.install(context, r) }) { Text("Update to ${r.version}") }
                        TextButton(onClick = { openPage(context, r.pageUrl) }) { Text("Download page") }
                    }
                }
                else -> Row(Modifier.padding(top = 12.dp)) {
                    FilledTonalButton(onClick = ::runCheck, enabled = check != CheckState.Checking, modifier = Modifier.testTag("update_check")) {
                        Text("Check for updates")
                    }
                }
            }
        }
    }
}
