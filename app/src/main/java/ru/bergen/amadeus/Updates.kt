package ru.bergen.amadeus

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray

internal data class ApkUpdate(val version: String, val code: Int, val url: String, val digest: String)

internal fun updateCode(version: String): Int? {
    if (!version.matches(Regex("[0-9]{1,3}\\.[0-9]{1,2}\\.[0-9]{1,2}"))) return null
    val (major, minor, patch) = version.split('.').map { it.toInt() }
    return major * 10000 + minor * 100 + patch
}

private const val repo = "b3rg3n/amadeusmobile"
private val client by lazy { OkHttpClient.Builder().followSslRedirects(false).callTimeout(3, TimeUnit.MINUTES).build() }

internal suspend fun checkUpdate(): ApkUpdate? = withContext(Dispatchers.IO) {
    val test = BuildConfig.APPLICATION_ID.endsWith(".otatest")
    val prefix = if (test) "ota-test-v" else "v"
    val request = Request.Builder().url("https://api.github.com/repos/$repo/releases").build()
    val releases = client.newCall(request).execute().use {
        check(it.isSuccessful)
        JSONArray(it.body!!.string())
    }
    var latest: ApkUpdate? = null
    for (i in 0 until releases.length()) {
        val release = releases.getJSONObject(i)
        val tag = release.getString("tag_name")
        if (release.getBoolean("draft") || release.getBoolean("prerelease") != test || !tag.startsWith(prefix)) continue
        val version = tag.removePrefix(prefix)
        val code = updateCode(version) ?: continue
        if (code <= (latest?.code ?: BuildConfig.VERSION_CODE)) continue
        val assets = release.getJSONArray("assets")
        for (j in 0 until assets.length()) {
            val asset = assets.getJSONObject(j)
            val name = "Amadeus-$version.apk"
            if (asset.getString("name") != name) continue
            val digest = asset.getString("digest")
            check(digest.matches(Regex("sha256:[a-f0-9]{64}")))
            latest = ApkUpdate(version, code, "https://github.com/$repo/releases/download/$tag/$name", digest.substringAfter(':'))
        }
    }
    latest
}

@Suppress("DEPRECATION")
internal suspend fun downloadUpdate(context: Context, update: ApkUpdate): File = withContext(Dispatchers.IO) {
    val folder = File(context.cacheDir, "updates").apply { mkdirs() }
    val file = File.createTempFile("update-", ".apk", folder)
    try {
        val sha = MessageDigest.getInstance("SHA-256")
        val request = Request.Builder().url(update.url).build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful)
            val input = response.body!!.byteStream()
            file.outputStream().use { output ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= 256L * 1024 * 1024)
                    sha.update(buffer, 0, count)
                    output.write(buffer, 0, count)
                }
            }
        }
        check(sha.digest().joinToString("") { "%02x".format(it) } == update.digest)
        val pm = context.packageManager
        val apk = checkNotNull(pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNATURES))
        val current = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        val code = if (Build.VERSION.SDK_INT >= 28) apk.longVersionCode else apk.versionCode.toLong()
        check(apk.packageName == context.packageName && code == update.code.toLong())
        check(!apk.signatures.isNullOrEmpty() && apk.signatures.contentEquals(current.signatures))
        folder.listFiles()?.filter { it != file && it.lastModified() < System.currentTimeMillis() - 86400000L }?.forEach { it.delete() }
        file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}
