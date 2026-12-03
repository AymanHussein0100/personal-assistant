package com.aymanhussein.personalassistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val tag: String, val apkUrl: String, val sizeBytes: Long, val notes: String)

sealed class UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck()
    data class UpToDate(val installed: String) : UpdateCheck()
    data class Failed(val message: String) : UpdateCheck()
}

/**
 * Self-update from the public GitHub Releases of this repo. No token is used or needed.
 * Android never installs silently: the user always taps Install on the system screen.
 */
object Updater {
    private const val REPO = "AymanHussein0100/personal-assistant"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"

    fun installedVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (e: Exception) {
        "0"
    }

    /** Blocking. Call from a background thread. */
    fun checkLatest(context: Context): UpdateCheck {
        val installed = installedVersion(context)
        return try {
            val conn = (URL(LATEST).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PersonalAssistant-Android")
            }
            try {
                when (val code = conn.responseCode) {
                    200 -> Unit
                    404 -> return UpdateCheck.Failed("No release has been published yet.")
                    403, 429 -> return UpdateCheck.Failed("GitHub is rate limiting update checks. Try again in a few minutes.")
                    else -> return UpdateCheck.Failed("GitHub answered with HTTP $code.")
                }
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val tag = json.optString("tag_name")
                val version = tag.removePrefix("v").removePrefix("V")
                val assets = json.optJSONArray("assets")
                var apkUrl: String? = null
                var size = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                            apkUrl = a.optString("browser_download_url")
                            size = a.optLong("size")
                            break
                        }
                    }
                }
                if (version.isEmpty()) return UpdateCheck.Failed("The latest release has no version tag.")
                if (compareVersions(version, installed) <= 0) return UpdateCheck.UpToDate(installed)
                if (apkUrl.isNullOrEmpty()) return UpdateCheck.Failed("Version $version exists but has no APK attached.")
                UpdateCheck.Available(UpdateInfo(version, tag, apkUrl, size, json.optString("body")))
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            UpdateCheck.Failed("Could not reach GitHub. Check your connection. (${e.javaClass.simpleName})")
        }
    }

    /** Numeric dotted compare: 0.10 > 0.9, 1.0 == 1.0.0. Non-numeric parts count as 0. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split('.', '-').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Blocking download into the cache folder. Returns the file or throws. */
    fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "PersonalAssistant-${info.version}.apk")
        val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "PersonalAssistant-Android")
        }
        try {
            if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else info.sizeBytes
            var done = 0L
            var lastPct = -1
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
            if (target.length() < 100_000) error("downloaded file is too small to be an APK")
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            conn.disconnect()
        }
        return target
    }

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens the "install unknown apps" screen for this app. */
    fun openInstallPermissionSettings(context: Context): Boolean {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            try {
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e2: Exception) {
                false
            }
        }
    }

    /** Hands the APK to the system installer. The user still taps Install. */
    fun launchInstaller(context: Context, apk: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", apk)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }
}
