package com.twisthelper.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.twisthelper.app.BuildConfig
import com.twisthelper.app.data.model.OtaReleaseInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object OtaUpdater {
    private const val REPO_LATEST_URL = "https://api.github.com/repos/WhooAre-you/twist-music-bot/releases/latest"
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun checkForUpdate(): OtaReleaseInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(REPO_LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val json = JSONObject(resp.body?.string().orEmpty())
                val tag = json.optString("tag_name").removePrefix("v").trim()
                if (tag.isBlank() || !isNewerVersion(tag, BuildConfig.VERSION_NAME)) {
                    return@withContext null
                }
                val assets = json.optJSONArray("assets") ?: return@withContext null
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        break
                    }
                }
                if (apkUrl.isBlank()) return@withContext null
                OtaReleaseInfo(
                    versionName = tag,
                    downloadUrl = apkUrl,
                    releaseNotes = formatReleaseNotes(json.optString("body"), tag)
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun formatReleaseNotes(raw: String, tag: String): String {
        if (raw.isBlank()) return "New update v$tag available"
        val cleaned = raw.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                    !line.startsWith("**Full Changelog**", ignoreCase = true) &&
                    !line.startsWith("## What's Changed", ignoreCase = true) &&
                    !line.startsWith("<!--")
            }
            .map { line ->
                var s = line
                s = s.replace(Regex("""^#+\s*"""), "")
                s = s.replace(Regex("""^[-*]\s+"""), "• ")
                s = s.replace(Regex("""\s+by\s+@\S+\s+in\s+https?://\S+"""), "")
                s = s.replace("**", "")
                s.trim()
            }
            .filter { it.isNotBlank() }
        return if (cleaned.isEmpty()) "New update v$tag available" else cleaned.joinToString("\n")
    }

    fun isNewerVersion(remote: String, local: String): Boolean {
        val rParts = remote.split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val lParts = local.split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    suspend fun downloadAndInstall(
        context: Context,
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(downloadUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false
                val body = resp.body ?: return@withContext false
                val total = body.contentLength()
                val otaDir = File(context.cacheDir, "ota").apply { mkdirs() }
                val apkFile = File(otaDir, "twist_helper_update.apk")

                BufferedInputStream(body.byteStream(), 65536).use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buf = ByteArray(65536)
                        var downloaded = 0L
                        var lastPct = -1
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                        val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                            data = Uri.parse("package:${context.packageName}")
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(permIntent)
                    } else {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/vnd.android.package-archive")
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                        }
                        context.startActivity(intent)
                    }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }
}
