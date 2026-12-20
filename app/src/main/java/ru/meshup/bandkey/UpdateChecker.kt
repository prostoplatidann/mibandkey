package ru.meshup.bandkey

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Checks GitHub releases, downloads the APK and verifies its SHA-256. */
object UpdateChecker {
    private const val API = "https://api.github.com/repos/prostoplatidann/meshup-bandkey/releases/latest"

    data class Release(val version: String, val apkUrl: String, val shaUrl: String?, val notes: String?)

    fun check(context: Context, callback: (Result<Release?>) -> Unit) {
        Thread {
            val result = runCatching {
                val json = JSONObject(httpGet(API))
                val version = json.optString("tag_name").removePrefix("v").trim()
                if (version.isEmpty()) return@runCatching null
                var apk: String? = null
                var sha: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val item = assets.optJSONObject(i) ?: continue
                        val name = item.optString("name")
                        if (name.endsWith(".apk") && apk == null) apk = item.optString("browser_download_url")
                        else if (name.endsWith(".apk.sha256")) sha = item.optString("browser_download_url")
                    }
                }
                val apkUrl = apk ?: return@runCatching null
                if (!isNewer(version, BuildConfig.VERSION_NAME)) return@runCatching null
                Release(version, apkUrl, sha, json.optString("body").takeIf { it.isNotBlank() })
            }
            Handler(Looper.getMainLooper()).post { callback(result) }
        }.start()
    }

    fun download(
        context: Context,
        release: Release,
        onProgress: (Int) -> Unit,
        callback: (Result<File>) -> Unit,
    ) {
        val app = context.applicationContext
        Thread {
            val result = runCatching {
                val expected = release.shaUrl?.let {
                    runCatching { httpGet(it).trim().split(Regex("\\s+")).firstOrNull() }.getOrNull()
                }
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                val file = File(dir, "band-key-${release.version}.apk")
                val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "BandKey/${BuildConfig.VERSION_NAME}")
                }
                try {
                    val total = connection.contentLengthLong
                    connection.inputStream.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                read += n
                                if (total > 0) onProgress(((read * 100) / total).toInt())
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                if (!expected.isNullOrBlank()) {
                    require(sha256(file).equals(expected, ignoreCase = true)) { "SHA-256 не совпал" }
                }
                file
            }
            Handler(Looper.getMainLooper()).post { callback(result) }
        }.start()
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** True when [candidate] is a newer dotted numeric version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun numbers(version: String): List<Int> =
        version.removePrefix("v").split(Regex("[^0-9]+"))
            .filter { it.isNotBlank() }
            .map { it.toIntOrNull() ?: 0 }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BandKey/${BuildConfig.VERSION_NAME}")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}