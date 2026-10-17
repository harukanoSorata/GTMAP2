package com.gtapp.gtmap.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.gtapp.gtmap.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

enum class AppUpdateStage {
    Idle,
    Checking,
    NoUpdate,
    UpdateAvailable,
    Downloading,
    Downloaded,
    Error,
}

data class AppUpdateUiState(
    val stage: AppUpdateStage = AppUpdateStage.Idle,
    val currentVersion: String = BuildConfig.APP_BUILD_VERSION,
    val remoteVersion: String? = null,
    val apkName: String? = null,
    val apkUrl: String? = null,
    val chunkUrls: List<String> = emptyList(),
    val expectedSize: Long? = null,
    val apkFile: File? = null,
    val progressPercent: Int = 0,
    val statusText: String = "未检查 APP 更新",
    val errorDetail: String? = null,
) {
    val busy: Boolean
        get() = stage == AppUpdateStage.Checking || stage == AppUpdateStage.Downloading

    val cardVisible: Boolean
        get() = remoteVersion != null &&
            stage != AppUpdateStage.Idle &&
            stage != AppUpdateStage.Checking &&
            stage != AppUpdateStage.NoUpdate
}

object AppUpdateCoordinator {
    private const val APP_UPDATE_CONTENTS_URL =
        "https://gitee.com/api/v5/repos/kayjoe/gt_7e93s03ra9/contents/APP_Update?ref=master"
    private const val APP_UPDATE_CONTENTS_BASE =
        "https://gitee.com/api/v5/repos/kayjoe/gt_7e93s03ra9/contents/"
    private const val APP_UPDATE_RAW_BASE =
        "https://gitee.com/kayjoe/gt_7e93s03ra9/raw/master/APP_Update/"
    private const val CONNECT_TIMEOUT_MS = 7000
    private const val READ_TIMEOUT_MS = 20000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(AppUpdateUiState())
    private var activeJob: Job? = null

    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    fun checkForUpdate(context: Context) {
        if (_state.value.busy || _state.value.stage == AppUpdateStage.UpdateAvailable) {
            return
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = AppUpdateUiState(
                stage = AppUpdateStage.Checking,
                statusText = "正在检查 APP 更新"
            )
            runCatching {
                withContext(Dispatchers.IO) {
                    findLatestUpdate()
                }
            }.onSuccess { latest ->
                if (latest == null || latest.version <= currentVersionNumber()) {
                    _state.value = AppUpdateUiState(
                        stage = AppUpdateStage.NoUpdate,
                        statusText = "APP 已是最新版本"
                    )
                } else {
                    _state.value = AppUpdateUiState(
                        stage = AppUpdateStage.UpdateAvailable,
                        remoteVersion = latest.versionText,
                        apkName = latest.name,
                        apkUrl = latest.downloadUrl,
                        chunkUrls = latest.chunks.map { it.url },
                        expectedSize = latest.apkSize,
                        statusText = "本应用程序APP有更新！"
                    )
                }
            }.onFailure { error ->
                _state.value = AppUpdateUiState(
                    stage = AppUpdateStage.Error,
                    statusText = "APP 更新检查失败",
                    errorDetail = error.message ?: "未知检查错误"
                )
            }
        }
    }

    fun downloadOrInstall(context: Context) {
        val snapshot = _state.value
        if (snapshot.busy) {
            return
        }
        val existing = snapshot.apkFile
        if (snapshot.stage == AppUpdateStage.Downloaded && existing != null && existing.isFile) {
            openInstaller(context.applicationContext, existing)
            return
        }
        val hasDownloadSource = snapshot.chunkUrls.isNotEmpty() || !snapshot.apkUrl.isNullOrBlank()
        val apkName = snapshot.apkName ?: snapshot.remoteVersion?.let { "GTMAP-$it.apk" }
        if (!hasDownloadSource || apkName.isNullOrBlank()) {
            _state.value = snapshot.copy(
                stage = AppUpdateStage.Error,
                statusText = "APP 更新包不可用",
                errorDetail = "未获取到 APK 下载地址"
            )
            return
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = snapshot.copy(
                stage = AppUpdateStage.Downloading,
                progressPercent = 0,
                statusText = "正在下载 APP 更新包",
                errorDetail = null
            )
            runCatching {
                withContext(Dispatchers.IO) {
                    downloadApk(context.applicationContext, snapshot)
                }
            }.onSuccess { apkFile ->
                _state.value = _state.value.copy(
                    stage = AppUpdateStage.Downloaded,
                    apkFile = apkFile,
                    progressPercent = 100,
                    statusText = "已下载，点击安装",
                    errorDetail = null
                )
                openInstaller(context.applicationContext, apkFile)
            }.onFailure { error ->
                _state.value = _state.value.copy(
                    stage = AppUpdateStage.Error,
                    statusText = "APP 更新下载失败",
                    errorDetail = error.message ?: "未知下载错误"
                )
            }
        }
    }

    private fun findLatestUpdate(): RemoteAppApk? {
        val body = httpGet(APP_UPDATE_CONTENTS_URL)
        val array = JSONArray(body)
        var latestFolder: RemoteAppFolder? = null
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            if (item.optString("type") != "dir") {
                continue
            }
            val name = item.optString("name").trim()
            val versionText = extractVersionText(name) ?: continue
            val version = versionText.toLongOrNull() ?: continue
            val candidate = RemoteAppFolder(
                name = name,
                versionText = versionText,
                version = version,
            )
            if (latestFolder == null || candidate.version > latestFolder.version) {
                latestFolder = candidate
            }
        }
        return latestFolder?.let(::loadUpdateFolder)
    }

    private fun loadUpdateFolder(folder: RemoteAppFolder): RemoteAppApk {
        val body = httpGet(contentsUrl("APP_Update/${folder.name}"))
        val array = JSONArray(body)
        val fileItems = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                if (item.optString("type") == "file") {
                    add(item)
                }
            }
        }
        val manifestItem = fileItems.firstOrNull { item ->
            val name = item.optString("name").lowercase(Locale.US)
            name == "manifest.json" || name == "mainfest.json"
        }
        if (manifestItem != null) {
            val manifestUrl = manifestItem.optString("download_url")
                .takeIf { it.isNotBlank() }
                ?: rawFileUrl("APP_Update/${folder.name}/${manifestItem.optString("name")}")
            return parseFolderManifest(folder, fileItems, JSONObject(httpGet(manifestUrl)))
        }
        return buildFolderFallbackPackage(folder, fileItems)
    }

    private fun parseFolderManifest(
        folder: RemoteAppFolder,
        fileItems: List<JSONObject>,
        manifest: JSONObject,
    ): RemoteAppApk {
        val apkName = manifest.optString("apk_name")
            .takeIf { it.isNotBlank() }
            ?: "GTMAP-${folder.versionText}.apk"
        val chunks = parseManifestChunks(folder.name, fileItems, manifest.optJSONArray("chunks"))
            .ifEmpty { fallbackChunks(folder.name, fileItems) }
        if (chunks.isEmpty()) {
            throw IOException("APP 更新目录没有可用分卷")
        }
        return RemoteAppApk(
            name = apkName,
            versionText = folder.versionText,
            version = folder.version,
            downloadUrl = chunks.first().url,
            chunks = chunks,
            apkSize = manifest.optLong("apk_size").takeIf { it > 0L } ?: chunks.sumSizeOrNull()
        )
    }

    private fun parseManifestChunks(
        folderName: String,
        fileItems: List<JSONObject>,
        chunksJson: JSONArray?,
    ): List<RemoteAppChunk> {
        if (chunksJson == null) {
            return emptyList()
        }
        return buildList {
            for (index in 0 until chunksJson.length()) {
                when (val value = chunksJson.opt(index)) {
                    is String -> add(resolveChunk(folderName, value, fileItems))
                    is JSONObject -> {
                        val name = value.optString("name").takeIf { it.isNotBlank() }
                            ?: value.optString("file").takeIf { it.isNotBlank() }
                            ?: continue
                        val fallback = resolveChunk(folderName, name, fileItems)
                        add(
                            RemoteAppChunk(
                                name = name,
                                url = value.optString("url").takeIf { it.isNotBlank() }
                                    ?: value.optString("download_url").takeIf { it.isNotBlank() }
                                    ?: fallback.url,
                                size = value.optLong("size").takeIf { it > 0L } ?: fallback.size
                            )
                        )
                    }
                }
            }
        }
    }

    private fun buildFolderFallbackPackage(
        folder: RemoteAppFolder,
        fileItems: List<JSONObject>,
    ): RemoteAppApk {
        val chunks = fallbackChunks(folder.name, fileItems)
        if (chunks.isEmpty()) {
            throw IOException("APP 更新目录没有可用分卷")
        }
        return RemoteAppApk(
            name = "GTMAP-${folder.versionText}.apk",
            versionText = folder.versionText,
            version = folder.version,
            downloadUrl = chunks.first().url,
            chunks = chunks,
            apkSize = chunks.sumSizeOrNull()
        )
    }

    private fun fallbackChunks(folderName: String, fileItems: List<JSONObject>): List<RemoteAppChunk> {
        return fileItems
            .filter { item ->
                val name = item.optString("name").lowercase(Locale.US)
                name.isNotBlank() &&
                    !name.startsWith(".") &&
                    name != "manifest.json" &&
                    name != "mainfest.json" &&
                    !name.endsWith(".json") &&
                    !name.endsWith(".txt") &&
                    !name.endsWith(".md") &&
                    !name.endsWith(".sha256")
            }
            .sortedBy { it.optString("name") }
            .map { item ->
                val name = item.optString("name")
                RemoteAppChunk(
                    name = name,
                    url = item.optString("download_url").takeIf { it.isNotBlank() }
                        ?: rawFileUrl("APP_Update/$folderName/$name"),
                    size = item.optLong("size").takeIf { it > 0L }
                )
            }
    }

    private fun resolveChunk(
        folderName: String,
        chunkName: String,
        fileItems: List<JSONObject>,
    ): RemoteAppChunk {
        val item = fileItems.firstOrNull { it.optString("name") == chunkName }
        return RemoteAppChunk(
            name = chunkName,
            url = item?.optString("download_url")?.takeIf { it.isNotBlank() }
                ?: rawFileUrl("APP_Update/$folderName/$chunkName"),
            size = item?.optLong("size")?.takeIf { it > 0L }
        )
    }

    private fun downloadApk(context: Context, snapshot: AppUpdateUiState): File {
        val rootDir = File(context.filesDir, "app_update").apply {
            deleteRecursively()
            mkdirs()
        }
        val apkName = snapshot.apkName ?: snapshot.remoteVersion?.let { "GTMAP-$it.apk" } ?: "gtmap-update.apk"
        val safeName = apkName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val target = File(rootDir, safeName.ifBlank { "gtmap-update.apk" })
        val chunks = snapshot.chunkUrls
            .mapIndexed { index, url ->
                RemoteAppChunk(name = "分卷 ${index + 1}", url = url, size = null)
            }
            .ifEmpty {
                snapshot.apkUrl
                    ?.let { listOf(RemoteAppChunk(apkName, it, snapshot.expectedSize)) }
                    ?: emptyList()
            }
        if (chunks.isEmpty()) {
            throw IOException("更新包没有可下载分卷")
        }
        val expectedSize = snapshot.expectedSize
        var downloaded = 0L
        FileOutputStream(target).use { output ->
            chunks.forEachIndexed { index, chunk ->
                _state.value = _state.value.copy(
                    statusText = "正在下载 APP 更新包 (${index + 1}/${chunks.size})"
                )
                val chunkBytes = downloadChunk(chunk.url, output) { chunkDownloaded ->
                    if (expectedSize != null) {
                        val progress = (((downloaded + chunkDownloaded) * 100L) / expectedSize)
                            .toInt()
                            .coerceIn(0, 100)
                        _state.value = _state.value.copy(progressPercent = progress)
                    } else {
                        val progress = (((index.toFloat() + 0.5f) / chunks.size) * 100f)
                            .toInt()
                            .coerceIn(0, 99)
                        _state.value = _state.value.copy(progressPercent = progress)
                    }
                }
                downloaded += chunkBytes
                if (expectedSize == null) {
                    val progress = (((index + 1).toFloat() / chunks.size) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                    _state.value = _state.value.copy(progressPercent = progress)
                }
            }
        }
        if (expectedSize != null && target.length() != expectedSize) {
            throw IOException("更新包大小不匹配")
        }
        if (!target.isFile || target.length() <= 0L) {
            throw IOException("下载文件为空")
        }
        return target
    }

    private fun downloadChunk(
        url: String,
        output: FileOutputStream,
        onProgress: (Long) -> Unit,
    ): Long {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("User-Agent", "GTMAP-AppUpdate")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("下载失败：HTTP $code")
            }
            var chunkDownloaded = 0L
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            connection.inputStream.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) {
                        break
                    }
                    output.write(buffer, 0, read)
                    chunkDownloaded += read
                    onProgress(chunkDownloaded)
                }
            }
            return chunkDownloaded
        } finally {
            connection.disconnect()
        }
    }

    private fun openInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            openUnknownAppSourcesSettings(context)
            _state.value = _state.value.copy(
                stage = AppUpdateStage.Downloaded,
                statusText = "请允许安装未知应用后点击安装",
                errorDetail = null
            )
            return
        }
        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(intent)
        } catch (error: ActivityNotFoundException) {
            _state.value = _state.value.copy(
                stage = AppUpdateStage.Error,
                statusText = "无法打开系统安装器",
                errorDetail = error.message ?: "未找到可用的 APK 安装器"
            )
        }
    }

    private fun openUnknownAppSourcesSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            context.startActivity(
                Intent(Settings.ACTION_SECURITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
    }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            setRequestProperty("User-Agent", "GTMAP-AppUpdate")
        }
        try {
            val code = connection.responseCode
            val body = if (code in 200..299) {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            }
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun currentVersionNumber(): Long {
        return BuildConfig.APP_BUILD_VERSION.toLongOrNull() ?: 0L
    }

    private fun extractVersionText(name: String): String? {
        return Regex("""^\d{12}$""").find(name)?.value
    }

    private fun contentsUrl(path: String): String {
        return APP_UPDATE_CONTENTS_BASE + encodePath(path) + "?ref=master"
    }

    private fun rawFileUrl(path: String): String {
        val relativePath = path.removePrefix("APP_Update/")
        return APP_UPDATE_RAW_BASE + encodePath(relativePath)
    }

    private fun encodePath(path: String): String {
        return path.split('/').joinToString("/") { part ->
            URLEncoder.encode(part, Charsets.UTF_8.name()).replace("+", "%20")
        }
    }

    private fun List<RemoteAppChunk>.sumSizeOrNull(): Long? {
        var total = 0L
        forEach { chunk ->
            val size = chunk.size ?: return null
            total += size
        }
        return total.takeIf { it > 0L }
    }

    private data class RemoteAppFolder(
        val name: String,
        val versionText: String,
        val version: Long,
    )

    private data class RemoteAppChunk(
        val name: String,
        val url: String,
        val size: Long?,
    )

    private data class RemoteAppApk(
        val name: String,
        val versionText: String,
        val version: Long,
        val downloadUrl: String,
        val chunks: List<RemoteAppChunk>,
        val apkSize: Long?,
    )
}
