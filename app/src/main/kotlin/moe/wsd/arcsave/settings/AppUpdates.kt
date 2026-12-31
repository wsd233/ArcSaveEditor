package moe.wsd.arcsave.settings

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import moe.wsd.arcsave.BuildConfig
import moe.wsd.arcsave.io.FileIO
import org.json.JSONArray
import org.json.JSONObject

internal enum class UpdateChannel {
    RELEASE,
    CI,
}

internal data class UpdateApk(
    val version: String,
    val run: Long,
    val path: String,
    val digest: String?,
    val size: Long,
    val notes: String,
) {
    val label
        get() = if (run == 0L) version else "$version (CI #$run)"
}

private class NoPublicRelease : IOException()

internal class InvalidUpdate : IOException()

internal object AppUpdates {
    private const val REPO = "wsd233/ArcSaveEditor"
    const val REPOSITORY_URL = "https://github.com/$REPO"
    private const val API = "https://api.github.com/repos/$REPO/"
    private const val LIMIT = 64L * 1024 * 1024
    private val ciTitle = Regex("CI #([1-9][0-9]*)")

    private suspend fun <T> request(
        path: String,
        binary: Boolean,
        onCancel: () -> Unit = {},
        consume: (InputStream) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        val active = AtomicReference<HttpsURLConnection>()
        // 读取取消时从另一个线程断开当前连接
        continuation.invokeOnCancellation {
            Dispatchers.IO.dispatch(continuation.context) {
                onCancel()
                active.get()?.disconnect()
            }
        }
        continuation.resumeWith(
            runCatching {
                readResponse(path, binary, consume) {
                    active.set(it)
                    continuation.context.ensureActive()
                }
            }
        )
    }

    private fun <T> readResponse(
        path: String,
        binary: Boolean,
        consume: (InputStream) -> T,
        onConnect: (HttpsURLConnection) -> Unit,
    ): T {
        var url = URL(API + path)
        repeat(5) {
            val connection = url.openConnection() as HttpsURLConnection
            try {
                onConnect(connection)
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 12000
                connection.readTimeout = 20000
                connection.setRequestProperty(
                    "User-Agent",
                    "ArcSaveEditor/${BuildConfig.VERSION_NAME}",
                )
                connection.setRequestProperty(
                    "Accept",
                    if (binary) "application/octet-stream"
                    else "application/vnd.github+json",
                )
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use(consume)
                    301,
                    302,
                    303,
                    307,
                    308 -> {
                        if (!binary) throw IOException()
                        val next =
                            URL(url, connection.getHeaderField("Location") ?: throw IOException())
                        if (!UpdatePolicy.safeRedirect(next)) throw InvalidUpdate()
                        url = next
                    }
                    404 -> if (binary) throw IOException() else throw NoPublicRelease()
                    else -> throw IOException()
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException()
    }

    private suspend fun json(path: String) =
        request(path, false) { input ->
            ByteArrayOutputStream().use { out ->
                FileIO.copy(input, out, 2L * 1024 * 1024)
                out.toString("UTF-8")
            }
        }

    private fun asset(items: JSONArray, run: Long, arm64: Boolean, notes: String): UpdateApk? {
        val suffix = if (arm64) "-arm64.apk" else "-universal.apk"
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val name = item.optString("name")
            if (!name.endsWith(suffix) || item.optString("state") != "uploaded") continue
            val version = UpdatePolicy.version(name, run) ?: continue
            val id = item.getLong("id")
            val size = item.getLong("size")
            val digest =
                item.optString("digest")
                    .takeIf { it.startsWith("sha256:") }
                    ?.removePrefix("sha256:")
            if (
                id <= 0 || size !in 1..LIMIT || run > 0 && digest == null ||
                    digest != null && !digest.matches(Regex("[0-9a-f]{64}"))
            )
                throw InvalidUpdate()
            return UpdateApk(version, run, "releases/assets/$id", digest, size, notes)
        }
        return null
    }

    suspend fun check(channel: UpdateChannel): UpdateApk? {
        val ci = channel == UpdateChannel.CI
        val release =
            try {
                JSONObject(json(if (ci) "releases/tags/ci" else "releases/latest"))
            } catch (_: NoPublicRelease) {
                return null
            }
        if (release.optBoolean("draft") || release.getBoolean("prerelease") != ci) return null
        val run =
            if (ci) {
                if (release.getString("tag_name") != "ci") throw InvalidUpdate()
                val title = ciTitle.matchEntire(release.getString("name")) ?: throw InvalidUpdate()
                title.groupValues[1].toLongOrNull() ?: throw InvalidUpdate()
            } else 0L
        val arm64 = Build.SUPPORTED_ABIS.firstOrNull() == "arm64-v8a"
        val notes = if (release.isNull("body")) "" else release.getString("body").trim()
        return asset(release.getJSONArray("assets"), run, arm64, notes)?.takeIf {
            UpdatePolicy.newer(
                BuildConfig.VERSION_NAME,
                it.version,
                BuildConfig.CI_RUN_NUMBER,
                it.run,
            )
        }
    }

    private suspend fun transfer(apk: UpdateApk, file: File, onProgress: (Int) -> Unit) {
        val context = currentCoroutineContext()
        request(apk.path, binary = true, onCancel = { file.delete() }) { input ->
            context.ensureActive()
            file.outputStream().use { output ->
                FileIO.copy(input, output, apk.size) { bytes ->
                    context.ensureActive()
                    onProgress((bytes * 100 / apk.size).toInt())
                }
            }
        }
    }

    suspend fun download(context: Context, apk: UpdateApk, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val previous = dir.listFiles()?.filter { it.name.endsWith(".apk") }
        val file = File.createTempFile("update-", ".apk", dir)
        try {
            transfer(apk, file, onProgress)
            currentCoroutineContext().ensureActive()
            if (
                file.length() != apk.size || apk.digest != null && FileIO.sha256(file) != apk.digest
            )
                throw InvalidUpdate()
            verify(context, file, apk.version)
            currentCoroutineContext().ensureActive()
            previous?.forEach { it.delete() }
            return file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun verify(context: Context, file: File, version: String) {
        val flags =
            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
        val pm = context.packageManager
        val current = pm.getPackageInfo(context.packageName, flags)
        val candidate = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: throw InvalidUpdate()
        fun signer(info: PackageInfo) =
            info.signingInfo?.apkContentsSigners?.singleOrNull()?.toCharsString()
        if (
            !UpdatePolicy.matchesPackage(
                context.packageName,
                candidate.packageName,
                version,
                candidate.versionName,
                current.longVersionCode,
                candidate.longVersionCode,
                signer(current),
                signer(candidate),
            )
        )
            throw InvalidUpdate()
    }
}
