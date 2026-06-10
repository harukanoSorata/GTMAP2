package com.gtapp.gtmap.ota

import android.content.Context
import android.util.Base64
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class RemoteOtaStage {
    Idle,
    Checking,
    NoUpdate,
    Downloading,
    VerifyingPackage,
    Decrypting,
    Extracting,
    ReadyToPrompt,
    WaitingOtaMode,
    ReadyToUpload,
    Error,
}

enum class RemoteOtaPromptType {
    UpdateReady,
    ManualOtaModeRequired,
    Error,
}

data class RemoteOtaUiState(
    val stage: RemoteOtaStage = RemoteOtaStage.Idle,
    val manifest: RemoteOtaManifest? = null,
    val firmwareFile: File? = null,
    val firmwareDisplayName: String? = null,
    val progressPercent: Int = 0,
    val statusText: String = "未检查远程 OTA",
    val errorDetail: String? = null,
    val promptType: RemoteOtaPromptType? = null,
    val promptId: Long = 0L,
) {
    val busy: Boolean
        get() = stage == RemoteOtaStage.Checking ||
            stage == RemoteOtaStage.Downloading ||
            stage == RemoteOtaStage.VerifyingPackage ||
            stage == RemoteOtaStage.Decrypting ||
            stage == RemoteOtaStage.Extracting ||
            stage == RemoteOtaStage.WaitingOtaMode ||
            stage == RemoteOtaStage.ReadyToUpload
}

data class RemoteOtaManifest(
    val schema: Int,
    val product: String,
    val hardware: String,
    val version: String?,
    val build: Int?,
    val channel: String,
    val packageUrl: String,
    val packageSize: Long?,
    val packageSha256: String,
    val firmwareName: String,
    val firmwareSize: Long?,
    val firmwareSha256: String,
    val encryption: RemoteOtaEncryption,
    val mandatory: Boolean,
    val releaseNotes: List<String>,
)

data class RemoteOtaEncryption(
    val type: String,
    val keyId: String?,
    val iv: String?,
)

object RemoteOtaUpdateCoordinator {
    private const val MANIFEST_URL =
        "https://gitee.com/kayjoe/gt_7e93s03ra9/raw/master/OTA_UseReady/manifest.json"
    private const val ALT_MANIFEST_URL =
        "https://gitee.com/kayjoe/gt_7e93s03ra9/raw/master/OTA_UseReady/mainfest.json"
    private const val CONNECT_TIMEOUT_MS = 7000
    private const val READ_TIMEOUT_MS = 20000
    private const val OTA_STATUS_WAIT_MS = 12000L
    private const val OTA_STATUS_POLL_MS = 700L
    private const val STATIC_AES_SECRET = "gt-7e93s03ra9-ota-test-v1"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(RemoteOtaUiState())
    private var activeJob: Job? = null
    private var promptCounter = 0L

    val state: StateFlow<RemoteOtaUiState> = _state.asStateFlow()

    fun checkForUpdate(
        context: Context,
        currentBuild: Int? = null,
        currentVersion: String? = null,
    ) {
        if (_state.value.busy || _state.value.stage == RemoteOtaStage.ReadyToPrompt) {
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = RemoteOtaUiState(
                stage = RemoteOtaStage.Checking,
                statusText = "正在检查仪表固件更新"
            )

            runCatching {
                withContext(Dispatchers.IO) {
                    prepareRemoteFirmware(
                        context = context.applicationContext,
                        currentBuild = currentBuild,
                        currentVersion = currentVersion
                    )
                }
            }.onSuccess { prepared ->
                if (prepared == null) {
                    _state.value = RemoteOtaUiState(
                        stage = RemoteOtaStage.NoUpdate,
                        statusText = "仪表固件已是最新版本"
                    )
                } else {
                    _state.value = RemoteOtaUiState(
                        stage = RemoteOtaStage.ReadyToPrompt,
                        manifest = prepared.manifest,
                        firmwareFile = prepared.firmwareFile,
                        firmwareDisplayName = prepared.displayName,
                        progressPercent = 100,
                        statusText = "检测到仪表固件更新，已下载并校验完成",
                        promptType = RemoteOtaPromptType.UpdateReady,
                        promptId = nextPromptId()
                    )
                }
            }.onFailure { throwable ->
                // 启动检查失败不主动打扰用户；后续可以在高级日志或设置页显示。
                _state.value = RemoteOtaUiState(
                    stage = RemoteOtaStage.Error,
                    statusText = "远程 OTA 检查失败",
                    errorDetail = throwable.message ?: "未知更新检查错误"
                )
            }
        }
    }

    fun beginConfirmedUpdate(context: Context, targetIp: String?) {
        val ip = targetIp?.takeIf { it.isNotBlank() }
        val snapshot = _state.value
        val firmware = snapshot.firmwareFile

        if (ip == null) {
            reportUpgradeError("请先完成设备连接，确认仪表已接入手机热点后再升级。")
            return
        }
        if (firmware == null || !firmware.isFile) {
            reportUpgradeError("远程 OTA 固件尚未准备好，请重新检查更新。")
            return
        }
        if (snapshot.busy) {
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = snapshot.copy(
                stage = RemoteOtaStage.WaitingOtaMode,
                progressPercent = 100,
                statusText = "正在等待仪表进入 OTA 模式",
                errorDetail = null,
                promptType = null
            )

            val otaReady = withContext(Dispatchers.IO) {
                waitForOtaStatus(ip)
            }
            if (!otaReady) {
                _state.value = _state.value.copy(
                    stage = RemoteOtaStage.Error,
                    statusText = "未检测到仪表 OTA 模式",
                    errorDetail = "如果仪表没有自动进入 OTA 模式，请在仪表端手动打开 OTA 模式后，再点击继续检测。",
                    promptType = RemoteOtaPromptType.ManualOtaModeRequired,
                    promptId = nextPromptId()
                )
                return@launch
            }

            _state.value = _state.value.copy(
                stage = RemoteOtaStage.ReadyToUpload,
                statusText = "仪表 OTA 模式已就绪，准备上传固件",
                promptType = null
            )

            val prepared = OtaUpdateCoordinator.prepareLocalFile(
                context = context.applicationContext,
                sourceFile = firmware,
                displayName = snapshot.firmwareDisplayName ?: firmware.name,
                readyStatusText = "远程 OTA 固件已准备，正在上传"
            )
            if (!prepared) {
                reportUpgradeError("本地 OTA 文件准备失败，请重新检查更新。")
                return@launch
            }
            OtaUpdateCoordinator.upload(ip)
        }
    }

    fun reportUpgradeError(message: String) {
        _state.value = _state.value.copy(
            stage = RemoteOtaStage.Error,
            statusText = "暂时不能升级",
            errorDetail = message,
            promptType = RemoteOtaPromptType.Error,
            promptId = nextPromptId()
        )
    }

    fun dismissPrompt() {
        _state.value = _state.value.copy(promptType = null)
    }

    private fun prepareRemoteFirmware(
        context: Context,
        currentBuild: Int?,
        currentVersion: String?,
    ): PreparedRemoteFirmware? {
        val manifestSource = fetchManifest()
        val manifest = parseManifest(manifestSource.body, manifestSource.url)

        if (!isUpdateAvailable(manifest, currentBuild, currentVersion)) {
            return null
        }

        val rootDir = File(context.filesDir, "ota_remote").apply {
            deleteRecursively()
            mkdirs()
        }
        val packageFile = File(rootDir, "package.enc.zip")
        val decryptedDir = File(rootDir, "decrypted").apply { mkdirs() }
        val extractedDir = File(rootDir, "firmware").apply { mkdirs() }

        _state.value = _state.value.copy(
            stage = RemoteOtaStage.Downloading,
            manifest = manifest,
            statusText = "正在下载仪表更新包",
            progressPercent = 0
        )
        downloadFile(manifest.packageUrl, packageFile, manifest.packageSize)

        _state.value = _state.value.copy(
            stage = RemoteOtaStage.VerifyingPackage,
            statusText = "正在校验更新包",
            progressPercent = 100
        )
        verifySha256(packageFile, requireSha256("更新包", manifest.packageSha256))

        _state.value = _state.value.copy(
            stage = RemoteOtaStage.Decrypting,
            statusText = "正在解密更新包"
        )
        val zipFile = decryptPackage(packageFile, decryptedDir, manifest.encryption)

        _state.value = _state.value.copy(
            stage = RemoteOtaStage.Extracting,
            statusText = "正在解压固件"
        )
        val firmwareFile = extractFirmware(zipFile, extractedDir, manifest)

        verifySha256(firmwareFile, requireSha256("固件", manifest.firmwareSha256))
        manifest.firmwareSize?.takeIf { it > 0L }?.let { expectedSize ->
            if (firmwareFile.length() != expectedSize) {
                throw IOException("固件大小不匹配")
            }
        }

        return PreparedRemoteFirmware(
            manifest = manifest,
            firmwareFile = firmwareFile,
            displayName = manifest.firmwareName.ifBlank { firmwareFile.name }
        )
    }

    private fun fetchManifest(): ManifestSource {
        val primary = runCatching { httpGet(MANIFEST_URL) }
        primary.getOrNull()?.let { return ManifestSource(MANIFEST_URL, it) }
        val fallback = runCatching { httpGet(ALT_MANIFEST_URL) }
        return ManifestSource(ALT_MANIFEST_URL, fallback.getOrThrow())
    }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
        }
        try {
            val code = connection.responseCode
            val body = readResponseBody(connection)
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun parseManifest(body: String, manifestUrl: String): RemoteOtaManifest {
        val json = JSONObject(body)
        val packageUrl = json.optString("package_url", json.optString("url")).trim()
        if (packageUrl.isBlank()) {
            throw IOException("manifest 缺少 package_url")
        }
        val encryptionJson = json.optJSONObject("encryption")
        return RemoteOtaManifest(
            schema = json.optInt("schema", 1),
            product = json.optString("product", "GTDisplay"),
            hardware = json.optString("hardware", "ESP32S3"),
            version = json.optString("version").takeIf { it.isNotBlank() },
            build = json.optNullableInt("build"),
            channel = json.optString("channel", "test"),
            packageUrl = URL(URL(manifestUrl), packageUrl).toString(),
            packageSize = json.optNullableLong("package_size"),
            packageSha256 = json.optString("package_sha256"),
            firmwareName = json.optString("firmware_name", "firmware.bin"),
            firmwareSize = json.optNullableLong("firmware_size"),
            firmwareSha256 = json.optString("firmware_sha256"),
            encryption = RemoteOtaEncryption(
                type = encryptionJson?.optString("type")?.takeIf { it.isNotBlank() } ?: "none",
                keyId = encryptionJson?.optString("key_id")?.takeIf { it.isNotBlank() },
                iv = encryptionJson?.optString("iv")?.takeIf { it.isNotBlank() }
            ),
            mandatory = json.optBoolean("mandatory", false),
            releaseNotes = parseReleaseNotes(json.opt("release_notes"))
        )
    }

    private fun parseReleaseNotes(value: Any?): List<String> {
        return when (value) {
            is JSONArray -> buildList {
                for (index in 0 until value.length()) {
                    value.optString(index).trim().takeIf { it.isNotBlank() }?.let(::add)
                }
            }
            is String -> value
                .split('\n', ';')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            else -> emptyList()
        }
    }

    private fun isUpdateAvailable(
        manifest: RemoteOtaManifest,
        currentBuild: Int?,
        currentVersion: String?,
    ): Boolean {
        val localVersion = currentVersion?.takeIf { it.isNotBlank() }
        if (currentBuild == null && localVersion == null) {
            return true
        }
        if (manifest.build != null && currentBuild != null) {
            return manifest.build > currentBuild
        }
        if (!manifest.version.isNullOrBlank() && localVersion != null) {
            return isVersionNewer(manifest.version, localVersion)
        }
        return true
    }

    private fun isVersionNewer(remoteVersion: String?, localVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteVersion) ?: return false
        val localParts = parseVersionParts(localVersion) ?: return false
        val maxSize = maxOf(remoteParts.size, localParts.size)
        for (index in 0 until maxSize) {
            val remote = remoteParts.getOrNull(index) ?: 0
            val local = localParts.getOrNull(index) ?: 0
            if (remote != local) {
                return remote > local
            }
        }
        return false
    }

    private fun parseVersionParts(version: String?): List<Int>? {
        val parts = Regex("\\d+")
            .findAll(version?.trim().orEmpty())
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
        return parts.takeIf { it.isNotEmpty() }
    }

    private fun downloadFile(url: String, target: File, expectedSize: Long?) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("下载更新包失败：HTTP $code")
            }
            val totalSize = expectedSize?.takeIf { it > 0L } ?: connection.contentLengthLong.takeIf { it > 0L }
            var downloaded = 0L
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            connection.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        downloaded += read.toLong()
                        if (totalSize != null) {
                            val progress = ((downloaded * 100L) / totalSize).coerceIn(0L, 99L).toInt()
                            _state.value = _state.value.copy(progressPercent = progress)
                        }
                    }
                }
            }
            expectedSize?.takeIf { it > 0L }?.let { size ->
                if (target.length() != size) {
                    throw IOException("更新包大小不匹配")
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun decryptPackage(
        packageFile: File,
        outputDir: File,
        encryption: RemoteOtaEncryption,
    ): File {
        return when (encryption.type.lowercase(Locale.US)) {
            "none", "plain", "zip" -> packageFile
            "static-aes-gcm", "static-aes-gcm-v1" -> {
                val ivText = encryption.iv ?: throw IOException("manifest 缺少 AES-GCM iv")
                val iv = Base64.decode(ivText, Base64.NO_WRAP)
                val key = MessageDigest.getInstance("SHA-256")
                    .digest(STATIC_AES_SECRET.toByteArray(Charsets.UTF_8))
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(
                    Cipher.DECRYPT_MODE,
                    SecretKeySpec(key, "AES"),
                    GCMParameterSpec(128, iv)
                )
                val output = File(outputDir, "package.zip")
                FileInputStream(packageFile).use { input ->
                    FileOutputStream(output).use { fileOutput ->
                        CipherInputStream(input, cipher).use { cipherInput ->
                            cipherInput.copyTo(fileOutput)
                        }
                    }
                }
                output
            }
            else -> throw IOException("不支持的 OTA 包加密类型：${encryption.type}")
        }
    }

    private fun extractFirmware(zipFile: File, outputDir: File, manifest: RemoteOtaManifest): File {
        val outputRoot = outputDir.canonicalFile
        val extractedFiles = mutableListOf<File>()
        ZipInputStream(FileInputStream(zipFile)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val target = File(outputRoot, entry.name).canonicalFile
                if (!target.path.startsWith(outputRoot.path + File.separator) && target != outputRoot) {
                    throw IOException("OTA 包路径非法")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output ->
                        zip.copyTo(output)
                    }
                    extractedFiles += target
                }
                zip.closeEntry()
            }
        }
        if (extractedFiles.isEmpty()) {
            throw IOException("OTA 包为空")
        }

        val expectedName = manifest.firmwareName.trim()
        val expectedPath = expectedName.replace('\\', '/')
        return extractedFiles.firstOrNull { file ->
            file.name == expectedName ||
                file.relativeTo(outputRoot).path.replace('\\', '/') == expectedPath
        } ?: extractedFiles.firstOrNull { file ->
            file.extension.equals("bin", ignoreCase = true)
        } ?: throw IOException("OTA 包内未找到固件 bin")
    }

    private fun waitForOtaStatus(ip: String): Boolean {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start <= OTA_STATUS_WAIT_MS) {
            if (queryOtaStatus(ip)) {
                return true
            }
            Thread.sleep(OTA_STATUS_POLL_MS)
        }
        return false
    }

    private fun queryOtaStatus(ip: String): Boolean {
        val url = URL("http://$ip:${OtaUpdateCoordinator.OTA_HTTP_PORT}/ota/status")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 1500
            readTimeout = 1500
            useCaches = false
        }
        try {
            val code = connection.responseCode
            val body = readResponseBody(connection)
            if (code !in 200..299) {
                return false
            }
            return runCatching {
                val json = JSONObject(body)
                !json.optBoolean("locked", false)
            }.getOrDefault(true)
        } finally {
            connection.disconnect()
        }
    }

    private fun readResponseBody(connection: HttpURLConnection): String {
        val stream = if (connection.responseCode in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        } ?: return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun requireSha256(label: String, value: String): String {
        val normalized = value.trim().lowercase(Locale.US)
        if (!Regex("^[0-9a-f]{64}$").matches(normalized)) {
            throw IOException("$label SHA-256 缺失或格式错误")
        }
        return normalized
    }

    private fun verifySha256(file: File, expectedSha256: String) {
        val actual = sha256(file)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            throw IOException("${file.name} SHA-256 不匹配")
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) {
                    break
                }
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun JSONObject.optNullableInt(name: String): Int? {
        return if (has(name) && !isNull(name)) optInt(name) else null
    }

    private fun JSONObject.optNullableLong(name: String): Long? {
        return if (has(name) && !isNull(name)) optLong(name) else null
    }

    private fun nextPromptId(): Long {
        promptCounter += 1
        return promptCounter
    }

    private data class ManifestSource(
        val url: String,
        val body: String,
    )

    private data class PreparedRemoteFirmware(
        val manifest: RemoteOtaManifest,
        val firmwareFile: File,
        val displayName: String,
    )
}
