package com.z3rotheone.avt

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException

/** A newer version waiting on GitHub. */
data class Update(val version: Int, val name: String, val url: String, val bytes: Long)

/**
 * Looks at the newest release of the project on GitHub, and can download and install it.
 * Android itself refuses an APK that isn't signed with the same key as this one.
 */
class Updater(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val info = context.packageManager.getPackageInfo(context.packageName, 0)

    val versionName: String = info.versionName ?: "?"

    /** The build number of this copy. Tests lower it to make a real release look new. */
    var installed: Int = PackageInfoCompat.getLongVersionCode(info).toInt()

    /** True at most twice a day, so opening the app often doesn't keep asking GitHub. */
    fun isDue(): Boolean = System.currentTimeMillis() - prefs.getLong("checked", 0) > 12 * 3_600_000L

    /** The newest version, or null if this is it. Throws if GitHub can't be reached. */
    fun check(): Update? {
        val text = open(LATEST).run {
            try {
                if (responseCode == 404) return null // nothing released yet
                if (responseCode != 200) throw IOException("GitHub answered $responseCode.")
                inputStream.bufferedReader().use { it.readText() }
            } finally {
                disconnect()
            }
        }
        prefs.edit { putLong("checked", System.currentTimeMillis()) }
        return parse(text)?.takeIf { it.version > installed }
    }

    fun download(u: Update, onProgress: (Float) -> Unit, cancelled: () -> Boolean): File {
        val dir = File(context.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val part = File(dir, "download")
        val http = open(u.url)
        try {
            if (http.responseCode != 200) throw IOException("The download didn't start (${http.responseCode}).")
            val total = http.contentLengthLong.takeIf { it > 0 } ?: u.bytes
            http.inputStream.use { i ->
                part.outputStream().use { o ->
                    val b = ByteArray(1 shl 16)
                    var done = 0L
                    while (true) {
                        if (cancelled()) throw CancellationException()
                        val n = i.read(b)
                        if (n < 0) break
                        o.write(b, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                    if (total > 0 && done != total) throw IOException("The download was cut off. Try again.")
                }
            }
        } finally {
            http.disconnect()
        }
        return File(dir, "AVT.apk").also { part.renameTo(it) }
    }

    /** Hands the APK to Android's installer, which asks before replacing this version. */
    fun install(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "AVT")
    }

    companion object {
        private const val LATEST = "https://api.github.com/repos/z3rotheone/Audio-Toolz/releases/latest"

        /** Releases are tagged v1.0.N, where N is the build number that is also in the APK. */
        fun parse(json: String): Update? {
            val o = JSONObject(json)
            val tag = o.optString("tag_name")
            val n = tag.substringAfterLast('.').toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) {
                    return Update(n, tag.removePrefix("v"), a.getString("browser_download_url"), a.optLong("size"))
                }
            }
            return null
        }
    }
}
