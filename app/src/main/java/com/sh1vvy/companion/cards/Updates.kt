package com.sh1vvy.companion.cards

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sh1vvy.companion.BuildConfig
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

private const val REPO = "sh1vvy/companion"
private const val MAX_BYTES = 256L * 1024 * 1024

internal data class Update(val tag: String, val code: Int, val url: String, val digest: String, val bytes: Long)

internal fun parseRelease(json: String, installed: Int): Update? {
    val release = JSONObject(json)
    if (release.getBoolean("draft") || release.getBoolean("prerelease")) return null
    val tag = release.getString("tag_name")
    require(tag.matches(Regex("""v[0-9]+\.[0-9]+\.[0-9]+""")))
    val assets = release.getJSONArray("assets")
    val asset = (0 until assets.length()).map { assets.getJSONObject(it) }.single {
        it.getString("name").matches(Regex("""companion-[1-9][0-9]*\.apk"""))
    }
    val name = asset.getString("name")
    val code = name.removePrefix("companion-").removeSuffix(".apk").toInt()
    if (code <= installed) return null
    val url = "https://github.com/$REPO/releases/download/$tag/$name"
    require(asset.getString("browser_download_url") == url)
    val digest = asset.getString("digest")
    require(digest.matches(Regex("sha256:[a-f0-9]{64}")))
    return Update(tag, code, url, digest.substringAfter(':'), asset.getLong("size").also {
        require(it in 1..MAX_BYTES)
    })
}

private fun <T> fetch(url: String, read: (HttpsURLConnection) -> T): T {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 10000
        connection.readTimeout = 15000
        connection.useCaches = false
        return read(connection)
    } finally {
        connection.disconnect()
    }
}

internal fun latest(): Update? = fetch("https://api.github.com/repos/$REPO/releases/latest") {
    if (it.responseCode == 404) return@fetch null
    check(it.responseCode == 200)
    val body = it.inputStream.bufferedReader().use { reader ->
        val result = StringBuilder()
        val buffer = CharArray(4096)
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            require(result.length + n <= 1024 * 1024)
            result.append(buffer, 0, n)
        }
        result.toString()
    }
    parseRelease(body, BuildConfig.VERSION_CODE)
}

// Only completed and verified files get this name. Reopening Customize after Android settings
// can recover the download without starting another transfer or launching the installer.
private val Update.filename get() = "$tag-$code-$digest.apk"

internal fun cachedUpdate(context: Context, update: Update): File? =
    File(context.cacheDir, "updates/${update.filename}").takeIf { it.isFile && it.length() == update.bytes }

@Suppress("DEPRECATION")
internal suspend fun download(context: Context, update: Update): File {
    val job = coroutineContext
    val dir = File(context.cacheDir, "updates").apply { mkdirs() }
    val temp = File.createTempFile("partial", ".apk", dir)
    try {
        val hash = MessageDigest.getInstance("SHA-256")
        var count = 0L
        fetch(update.url) { connection ->
            check(connection.responseCode == 200)
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        job.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        count += n
                        require(count <= update.bytes)
                        hash.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                }
            }
        }
        require(count == update.bytes && hash.digest().joinToString("") { "%02x".format(it) } == update.digest)
        val apk = requireNotNull(context.packageManager.getPackageArchiveInfo(temp.path, 0))
        require(apk.packageName == context.packageName && apk.versionCode == update.code &&
            apk.versionName == update.tag.drop(1))
        job.ensureActive()
        val file = File(dir, update.filename)
        if (!temp.renameTo(file)) throw IOException()
        dir.listFiles()?.filter { it != file && it.name.startsWith("v") && it.extension == "apk" }
            ?.forEach { it.delete() }
        return file
    } finally {
        temp.delete()
    }
}

internal fun openInstaller(context: Context, file: File) {
    check(file.isFile)
    val intent = if (context.packageManager.canRequestPackageInstalls()) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } else {
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
    }
    context.startActivity(intent)
}
