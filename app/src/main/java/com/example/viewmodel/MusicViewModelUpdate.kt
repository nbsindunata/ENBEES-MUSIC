package com.example.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal fun MusicViewModel.setUpdateChannelImpl(channel: String) {
    viewModelScope.launch {
        preferencesRepository.setUpdateChannel(channel)
        _updateCheckStatus.value = UpdateCheckStatus.Idle
    }
}

internal fun MusicViewModel.setAutoCheckUpdatesImpl(enabled: Boolean) {
    viewModelScope.launch {
        preferencesRepository.setAutoCheckUpdates(enabled)
    }
}

internal fun MusicViewModel.checkForUpdatesImpl() {
    val current = _updateCheckStatus.value
    if (current is UpdateCheckStatus.Checking || current is UpdateCheckStatus.Downloading) return
    viewModelScope.launch {
        _updateCheckStatus.value = UpdateCheckStatus.Checking
        val result = withContext(Dispatchers.IO) {
            runCatching { fetchLatestRemoteUpdate() }
        }
        val now = System.currentTimeMillis()
        preferencesRepository.setLastUpdateCheckMs(now)
        result.onSuccess { remote ->
            _updateCheckStatus.value = when {
                remote == null -> UpdateCheckStatus.Error(
                    if (isIndonesianLocale()) {
                        "Rilis update belum bisa diakses dari aplikasi. Repo ENBEES-MUSIC masih private, jadi APK di Release tidak bisa diambil tanpa login. Buat repo/rilisnya public (atau mirror APK ke repo enbees-music-site), lalu periksa lagi."
                    } else {
                        "The update release is not reachable from the app yet. The ENBEES-MUSIC repo is still private, so the Release APK cannot be fetched without sign-in. Make the repo/release public (or mirror the APK to the enbees-music-site repo), then check again."
                    }
                )
                isRemoteUpdateNewer(remote) -> UpdateCheckStatus.Available(
                    versionName = remote.versionName,
                    versionCode = remote.versionCode,
                    notes = remote.notes,
                    apkUrl = remote.apkUrl,
                    apkSizeBytes = remote.apkSizeBytes
                )
                else -> UpdateCheckStatus.UpToDate(now)
            }
        }.onFailure { err ->
            _updateCheckStatus.value = UpdateCheckStatus.Error(
                if (isIndonesianLocale()) {
                    "Gagal memeriksa update: ${err.localizedMessage ?: "koneksi bermasalah"}"
                } else {
                    "Update check failed: ${err.localizedMessage ?: "network problem"}"
                }
            )
        }
    }
}

/**
 * Latest APK published by CI to the GitHub Release tagged "latest".
 * The app repo is tried first; the public landing-page repo is a fallback
 * mirror location, so updates keep working if the code repo stays private
 * but the APK is mirrored there. No token is ever embedded in the app:
 * only publicly reachable releases can be used.
 */
internal fun MusicViewModel.fetchLatestRemoteUpdate(): RemoteUpdate? {
    val channelTag = if (preferences.value.updateChannel == "dev") "dev" else "latest"
    val sources = listOf(
        "nbsindunata/ENBEES-MUSIC",
        "nbsindunata/enbees-music-site"
    )
    var lastFailure: Exception? = null
    for (repo in sources) {
        // The public release page goes first: it has no API quota, and
        // api.github.com is both rate-limited per IP (HTTP 403 on shared
        // mobile networks) and sometimes simply unreachable while
        // github.com still answers. Any failure here - HTTP error or a
        // connect/read timeout - falls through to the API, then to the
        // mirror repo, instead of failing the whole check.
        fetchReleasePageUpdate(repo, channelTag)?.let { return it }
        val connection = (URL("https://api.github.com/repos/$repo/releases/tags/$channelTag")
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
        }
        try {
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    parseRemoteUpdate(body)?.let { return it }
                }
                HttpURLConnection.HTTP_NOT_FOUND -> Unit // private or no release yet: try mirror
                else -> lastFailure = IllegalStateException("GitHub HTTP ${connection.responseCode}")
            }
        } catch (e: Exception) {
            lastFailure = e
        } finally {
            connection.disconnect()
        }
    }
    lastFailure?.let {
        throw IllegalStateException(
            if (isIndonesianLocale()) {
                "Tidak bisa menghubungi GitHub saat ini. Periksa koneksi internet, coba ganti Wi-Fi/data seluler, lalu periksa lagi. APK terbaru juga bisa didownload dari landing page Enbees Music."
            } else {
                "Could not reach GitHub right now. Check your connection, try switching between Wi-Fi and mobile data, then check again. The latest APK can also be downloaded from the Enbees Music landing page."
            }
        )
    }
    return null
}

/**
 * Fallback when the GitHub API is rate-limited: read the public release
 * page HTML, which carries the CI version line
 * ("Enbees Music Debug APK (v1.1.<run>, build #<run>)"), and point the
 * download at the stable latest-asset URL. Size is probed with HEAD so
 * the download card can still show progress against a known total.
 */
internal fun MusicViewModel.fetchReleasePageUpdate(repo: String, channelTag: String): RemoteUpdate? {
    val pageConnection = (URL("https://github.com/$repo/releases/tag/$channelTag")
        .openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        setRequestProperty("Accept", "text/html")
        setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
    }
    val html = try {
        if (pageConnection.responseCode != HttpURLConnection.HTTP_OK) return null
        pageConnection.inputStream.bufferedReader().use { it.readText() }
    } catch (_: Exception) {
        return null
    } finally {
        pageConnection.disconnect()
    }
    val match = Regex(
        """Enbees Music Debug APK \(v(\d+\.\d+\.\d+), build #(\d+)\)"""
    ).find(html) ?: return null
    val buildNumber = match.groupValues[2].toIntOrNull() ?: return null
    val versionName = displayVersionName(match.groupValues[1], buildNumber)
    val apkUrl = "https://github.com/$repo/releases/download/$channelTag/Enbees.Music.apk"
    val apkSizeBytes = runCatching {
        val head = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
        }
        try {
            if (head.responseCode in 200..299) head.contentLengthLong else 0L
        } finally {
            head.disconnect()
        }
    }.getOrDefault(0L)
    return RemoteUpdate(
        versionName = versionName,
        versionCode = 100 + buildNumber,
        notes = "Enbees Music v$versionName (build #$buildNumber)",
        apkUrl = apkUrl,
        apkSizeBytes = apkSizeBytes,
        publishedAtMs = 0L
    )
}

/**
 * Release titles still say v1.1.<run> (CI workflow), but from build
 * 200 the app itself is versioned by hundreds: 200 -> 1.2.0,
 * 305 -> 1.3.5. Normalize what the update card shows so it matches
 * the installed package name after updating.
 */
internal fun MusicViewModel.displayVersionName(rawVersionName: String, buildNumber: Int?): String {
    if (buildNumber != null && buildNumber >= 200) {
        return "1.${buildNumber / 100}.${buildNumber % 100}"
    }
    return rawVersionName
}

internal fun MusicViewModel.parseRemoteUpdate(json: String): RemoteUpdate? {
    val root = JSONObject(json)
    val assets = root.optJSONArray("assets") ?: return null
    var apkAsset: JSONObject? = null
    var fallbackAsset: JSONObject? = null
    for (i in 0 until assets.length()) {
        val asset = assets.optJSONObject(i) ?: continue
        val name = asset.optString("name").trim()
        if (!name.lowercase().endsWith(".apk")) continue
        if (fallbackAsset == null) fallbackAsset = asset
        if (name.equals("Enbees Music.apk", ignoreCase = true)) {
            apkAsset = asset
            break
        }
    }
    val asset = apkAsset ?: fallbackAsset ?: return null
    val apkUrl = asset.optString("browser_download_url").trim()
    if (!apkUrl.startsWith("https://")) return null

    val releaseText = listOf(
        root.optString("body"),
        root.optString("name"),
        root.optString("tag_name")
    ).joinToString("\n")
    val versionMatch = Regex("""v?(\d+)\.(\d+)\.(\d+)""").find(releaseText)
    val versionName = versionMatch?.let {
        "${it.groupValues[1]}.${it.groupValues[2]}.${it.groupValues[3]}"
    }.orEmpty()
    val buildNumber = Regex("""build\s*#?\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(releaseText)?.groupValues?.get(1)?.toIntOrNull()
    // CI publishes versionCode 100 + <run>. Version name is 1.1.<run>
    // until build 199, then the hundreds scheme (200 -> 1.2.0).
    val versionCode = buildNumber?.plus(100) ?: versionMatch?.let {
        val major = it.groupValues[1].toIntOrNull()
        val minor = it.groupValues[2].toIntOrNull()
        val patch = it.groupValues[3].toIntOrNull()
        when {
            major == 1 && minor == 1 && patch != null -> 100 + patch
            major == 1 && minor != null && minor >= 2 && patch != null ->
                100 + minor * 100 + patch
            else -> null
        }
    }
    val publishedAtMs = listOf(
        asset.optString("updated_at"),
        root.optString("published_at"),
        root.optString("created_at")
    ).firstNotNullOfOrNull { raw ->
        runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
    } ?: 0L

    return RemoteUpdate(
        versionName = displayVersionName(versionName, buildNumber).ifBlank { "latest" },
        versionCode = versionCode,
        notes = root.optString("body").trim().take(600),
        apkUrl = apkUrl,
        apkSizeBytes = asset.optLong("size", 0L),
        publishedAtMs = publishedAtMs
    )
}

internal fun MusicViewModel.isRemoteUpdateNewer(remote: RemoteUpdate): Boolean {
    remote.versionCode?.let { return it > appVersionCode }
    val versionCompare = compareVersionNames(remote.versionName, appVersionName)
    if (versionCompare != 0) return versionCompare > 0
    if (remote.publishedAtMs <= 0L) return false
    val context = getApplication<Application>()
    val lastUpdateMs = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    }.getOrDefault(0L)
    return remote.publishedAtMs > lastUpdateMs + 60_000L
}

internal fun MusicViewModel.compareVersionNames(a: String, b: String): Int {
    fun parts(v: String): List<Int> = v.removePrefix("v").split('.')
        .map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
    val pa = parts(a)
    val pb = parts(b)
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val diff = (pa.getOrNull(i) ?: 0).compareTo(pb.getOrNull(i) ?: 0)
        if (diff != 0) return diff
    }
    return 0
}

internal fun MusicViewModel.downloadAvailableUpdateImpl() {
    val available = _updateCheckStatus.value as? UpdateCheckStatus.Available ?: return
    viewModelScope.launch {
        val context = getApplication<Application>()
        _updateCheckStatus.value = UpdateCheckStatus.Downloading(
            versionName = available.versionName,
            progressPercent = 0,
            downloadedBytes = 0L,
            totalBytes = available.apkSizeBytes
        )
        try {
            val apkFile = withContext(Dispatchers.IO) {
                downloadUpdateApk(available)
            }
            // Verify the downloaded file really is a newer Enbees Music
            // build before handing it to the system installer.
            val archiveInfo = context.packageManager
                .getPackageArchiveInfo(apkFile.absolutePath, 0)
            val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                archiveInfo?.longVersionCode ?: 0L
            } else {
                (archiveInfo?.versionCode ?: 0).toLong()
            }
            if (archiveInfo == null ||
                archiveInfo.packageName != context.packageName ||
                archiveVersionCode <= appVersionCode.toLong()
            ) {
                apkFile.delete()
                _updateCheckStatus.value = UpdateCheckStatus.Error(
                    if (isIndonesianLocale()) {
                        "File update tidak valid atau tidak lebih baru dari versi terpasang, jadi dibatalkan."
                    } else {
                        "The downloaded update is invalid or not newer than the installed version, so it was cancelled."
                    }
                )
                return@launch
            }
            _updateCheckStatus.value = UpdateCheckStatus.ReadyToInstall(
                versionName = available.versionName,
                apkPath = apkFile.absolutePath
            )
            installDownloadedUpdate()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            _updateCheckStatus.value = UpdateCheckStatus.Error(
                if (isIndonesianLocale()) {
                    "Gagal mengunduh update: ${t.localizedMessage ?: "koneksi bermasalah"}"
                } else {
                    "Failed to download the update: ${t.localizedMessage ?: "network problem"}"
                }
            )
        }
    }
}

internal fun MusicViewModel.downloadUpdateApk(available: UpdateCheckStatus.Available): File {
    // One automatic retry: a single connect/read timeout on a flaky
    // network should not force the user to start over manually.
    return try {
        downloadUpdateApkOnce(available)
    } catch (e: java.io.IOException) {
        downloadUpdateApkOnce(available)
    }
}

internal fun MusicViewModel.downloadUpdateApkOnce(available: UpdateCheckStatus.Available): File {
    val context = getApplication<Application>()
    val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
    val safeVersion = available.versionName
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .ifBlank { "latest" }
    val targetFile = File(updateDir, "EnbeesMusic-$safeVersion.apk")
    val partFile = File(updateDir, "EnbeesMusic-$safeVersion.apk.part")
    if (partFile.exists()) partFile.delete()

    val connection = (URL(available.apkUrl).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 60_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "EnbeesMusic/$appVersionName")
        setRequestProperty("Accept", "application/vnd.android.package-archive")
    }
    try {
        if (connection.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${connection.responseCode}")
        }
        val totalBytes = available.apkSizeBytes.takeIf { it > 0L }
            ?: connection.contentLengthLong.takeIf { it > 0L }
            ?: 0L
        var downloadedBytes = 0L
        var lastPercent = -1
        connection.inputStream.use { input ->
            FileOutputStream(partFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    downloadedBytes += read
                    if (totalBytes > 0L) {
                        val percent = ((downloadedBytes * 100L) / totalBytes)
                            .toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            _updateCheckStatus.value = UpdateCheckStatus.Downloading(
                                versionName = available.versionName,
                                progressPercent = percent,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes
                            )
                        }
                    }
                }
                output.flush()
            }
        }
        if (totalBytes > 0L && downloadedBytes != totalBytes) {
            partFile.delete()
            throw IllegalStateException(
                "download incomplete ($downloadedBytes/$totalBytes bytes)"
            )
        }
    } finally {
        connection.disconnect()
    }
    if (targetFile.exists()) targetFile.delete()
    if (!partFile.renameTo(targetFile)) {
        partFile.copyTo(targetFile, overwrite = true)
        partFile.delete()
    }
    return targetFile
}

internal fun MusicViewModel.installDownloadedUpdateImpl() {
    val ready = _updateCheckStatus.value as? UpdateCheckStatus.ReadyToInstall ?: return
    val context = getApplication<Application>()
    val apkFile = File(ready.apkPath)
    if (!apkFile.exists()) {
        _updateCheckStatus.value = UpdateCheckStatus.Error(
            if (isIndonesianLocale()) {
                "File update sudah tidak ada. Periksa pembaruan lagi untuk mengunduh ulang."
            } else {
                "The update file is gone. Check for updates again to re-download it."
            }
        )
        return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !context.packageManager.canRequestPackageInstalls()
    ) {
        _statusBanner.value = if (isIndonesianLocale()) {
            "Izinkan Enbees Music memasang aplikasi, lalu kembali dan ketuk Pasang Sekarang."
        } else {
            "Allow Enbees Music to install apps, then come back and tap Install Now."
        }
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return
    }
    val apkUri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile
    )
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(apkUri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(installIntent) }
        .onFailure { err ->
            _updateCheckStatus.value = UpdateCheckStatus.Error(
                if (isIndonesianLocale()) {
                    "Tidak bisa membuka pemasang Android: ${err.localizedMessage ?: "kesalahan tidak dikenal"}"
                } else {
                    "Could not open the Android installer: ${err.localizedMessage ?: "unknown error"}"
                }
            )
        }
}
