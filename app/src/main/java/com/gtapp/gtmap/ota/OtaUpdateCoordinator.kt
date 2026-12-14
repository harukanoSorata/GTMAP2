/**
 * App/设备 OTA 更新编排。
 *
 * 边界：OTA 更新流程；不直接操作设备连接。
 */
package com.gtapp.gtmap.ota

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class OtaUpdateStage {
    Idle,
    PreparingFile,
    FileReady,
    Uploading,
    Verifying,
    Completed,
    Error,
}

data class OtaUpdateUiState(
    val stage: OtaUpdateStage = OtaUpdateStage.Idle,
    val selectedFileName: String? = null,
    val selectedFileSize: Long = 0L,
    val sha256: String? = null,
    val targetIp: String? = null,
    val progressPercent: Int = 0,
    val sentBytes: Long = 0L,
    val statusText: String = "未选择 OTA 文件",
    val errorDetail: String? = null,
) {
    val busy: Boolean
        get() = stage == OtaUpdateStage.PreparingFile ||
            stage == OtaUpdateStage.Uploading ||
            stage == OtaUpdateStage.Verifying
}

object OtaUpdateCoordinator {
    const val OTA_HTTP_PORT = 37024
    private const val UPLOAD_BUFFER_SIZE = 128 * 1024
    private const val UPLOAD_PROGRESS_MIN_INTERVAL_MS = 120L

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
            if (error !is CancellationException) {
                com.gtapp.gtmap.core.GtLog.w(
                    "OtaUpdate",
                    "coroutine failed message=${error.message} ${error::class.simpleName}",
                )
            }
        }
    )
    private val _state = MutableStateFlow(OtaUpdateUiState())
    private var preparedFile: PreparedOtaFile? = null
    private var activeJob: Job? = null

    val state: StateFlow<OtaUpdateUiState> = _state.asStateFlow()

    fun selectFile(context: Context, uri: Uri) {
        if (_state.value.busy) {
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = OtaUpdateUiState(
                stage = OtaUpdateStage.PreparingFile,
                statusText = "正在读取 OTA 文件并计算校验值"
            )
            runCatching {
                withTimeoutOrNull(30_000L) {
                    withContext(Dispatchers.IO) {
                        prepareFile(context.applicationContext, uri)
                    }
                } ?: throw java.io.IOException("文件读取超时，请重新选择")
            }.onSuccess { file ->
                preparedFile = file
                _state.value = OtaUpdateUiState(
                    stage = OtaUpdateStage.FileReady,
                    selectedFileName = file.name,
                    selectedFileSize = file.size,
                    sha256 = file.sha256,
                    statusText = "OTA 文件已选择，等待上传"
                )
            }.onFailure { throwable ->
                preparedFile = null
                _state.value = OtaUpdateUiState(
                    stage = OtaUpdateStage.Error,
                    statusText = "OTA 文件读取失败",
                    errorDetail = throwable.message ?: "未知文件错误"
                )
            }
        }
    }

    suspend fun prepareLocalFile(
        context: Context,
        sourceFile: File,
        displayName: String = sourceFile.name,
        readyStatusText: String = "OTA 文件已准备，等待上传"
    ): Boolean {
        if (_state.value.busy) {
            return false
        }

        activeJob?.cancel()
        activeJob = null
        _state.value = OtaUpdateUiState(
            stage = OtaUpdateStage.PreparingFile,
            statusText = "正在读取 OTA 文件并计算校验值"
        )

        return runCatching {
            withContext(Dispatchers.IO) {
                prepareFile(context.applicationContext, sourceFile, displayName)
            }
        }.map { file ->
            preparedFile = file
            _state.value = OtaUpdateUiState(
                stage = OtaUpdateStage.FileReady,
                selectedFileName = file.name,
                selectedFileSize = file.size,
                sha256 = file.sha256,
                statusText = readyStatusText
            )
            true
        }.getOrElse { throwable ->
            preparedFile = null
            _state.value = OtaUpdateUiState(
                stage = OtaUpdateStage.Error,
                statusText = "OTA 文件读取失败",
                errorDetail = throwable.message ?: "未知文件错误"
            )
            false
        }
    }

    fun upload(targetIp: String?) {
        val ip = targetIp?.takeIf { it.isNotBlank() }
        val file = preparedFile

        if (ip == null) {
            _state.value = _state.value.copy(
                stage = OtaUpdateStage.Error,
                statusText = "未发现投屏仪表",
                errorDetail = "请先完成配网，并确认设备已接入手机热点"
            )
            return
        }
        if (file == null) {
            _state.value = _state.value.copy(
                stage = OtaUpdateStage.Error,
                statusText = "未选择 OTA 文件",
                errorDetail = "请先选择固件 .bin 文件"
            )
            return
        }
        if (_state.value.busy) {
            return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = _state.value.copy(
                stage = OtaUpdateStage.Uploading,
                targetIp = ip,
                progressPercent = 0,
                sentBytes = 0L,
                statusText = "正在上传固件到投屏仪表"
            )

            runCatching {
                withContext(Dispatchers.IO) {
                    uploadFile(ip, file)
                }
            }.onSuccess {
                _state.value = _state.value.copy(
                    stage = OtaUpdateStage.Completed,
                    progressPercent = 100,
                    sentBytes = file.size,
                    statusText = "投屏仪表校验完成，正在重启进入新固件",
                    errorDetail = null
                )
            }.onFailure { throwable ->
                _state.value = _state.value.copy(
                    stage = OtaUpdateStage.Error,
                    statusText = "OTA 上传失败",
                    errorDetail = throwable.message ?: "未知上传错误"
                )
            }
        }
    }

    private fun prepareFile(context: Context, uri: Uri): PreparedOtaFile {
        val resolver = context.contentResolver
        val name = queryFileName(context, uri) ?: "firmware.bin"
        return copyAndHashFile(context, name) { output, digest ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            resolver.openInputStream(uri)?.use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) {
                        break
                    }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            } ?: throw IOException("无法打开文件")
        }
    }

    private fun prepareFile(context: Context, sourceFile: File, displayName: String): PreparedOtaFile {
        if (!sourceFile.isFile) {
            throw IOException("文件不存在")
        }
        return copyAndHashFile(context, displayName.ifBlank { sourceFile.name }) { output, digest ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            FileInputStream(sourceFile).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) {
                        break
                    }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
    }

    private fun copyAndHashFile(
        context: Context,
        name: String,
        copyBody: (FileOutputStream, MessageDigest) -> Unit
    ): PreparedOtaFile {
        val dir = File(context.cacheDir, "ota_upload").apply {
            if (!exists()) {
                mkdirs()
            }
        }
        dir.listFiles()?.forEach { oldFile ->
            oldFile.delete()
        }

        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, safeName.ifBlank { "firmware.bin" })
        val digest = MessageDigest.getInstance("SHA-256")

        FileOutputStream(target).use { output ->
            copyBody(output, digest)
        }

        val total = target.length()

        if (total <= 0L) {
            target.delete()
            throw IOException("文件为空")
        }

        return PreparedOtaFile(
            file = target,
            name = name,
            size = total,
            sha256 = digest.digest().joinToString("") { "%02x".format(it) }
        )
    }

    private fun queryFileName(context: Context, uri: Uri): String? {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    return cursor.getString(index)
                }
            }
        }
        return uri.lastPathSegment
    }

    private fun uploadFile(ip: String, file: PreparedOtaFile) {
        beginUploadSession(ip, file)

        val url = URL("http://$ip:$OTA_HTTP_PORT/ota/upload")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/octet-stream")
            setRequestProperty("X-GT-SHA256", file.sha256)
            setFixedLengthStreamingMode(file.size)
        }

        try {
            connection.connect()
            FileInputStream(file.file).use { input ->
                BufferedOutputStream(connection.outputStream, UPLOAD_BUFFER_SIZE).use { output ->
                    val buffer = ByteArray(UPLOAD_BUFFER_SIZE)
                    var sent = 0L
                    var lastProgress = -1
                    var lastProgressAt = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        sent += read.toLong()
                        val progress = uploadProgress(file, sent)
                        val now = System.currentTimeMillis()
                        if (progress != lastProgress ||
                            now - lastProgressAt >= UPLOAD_PROGRESS_MIN_INTERVAL_MS ||
                            sent >= file.size
                        ) {
                            publishUploadProgress(file, ip, sent, progress)
                            lastProgress = progress
                            lastProgressAt = now
                        }
                    }
                    output.flush()
                }
            }

            _state.value = _state.value.copy(
                stage = OtaUpdateStage.Verifying,
                progressPercent = 100,
                sentBytes = file.size,
                statusText = "固件已上传，等待投屏仪表校验并切换分区"
            )

            val code = connection.responseCode
            val body = readResponseBody(connection)
            if (code !in 200..299) {
                throw IOException("投屏仪表返回 $code：${body.take(160).ifBlank { "无错误详情" }}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun beginUploadSession(ip: String, file: PreparedOtaFile) {
        _state.value = _state.value.copy(
            stage = OtaUpdateStage.Uploading,
            targetIp = ip,
            progressPercent = 0,
            sentBytes = 0L,
            statusText = "正在准备投屏仪表 Flash"
        )

        val url = URL("http://$ip:$OTA_HTTP_PORT/ota/begin")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 30000
            doOutput = false
            setRequestProperty("X-GT-SHA256", file.sha256)
            setRequestProperty("X-GT-Image-Size", file.size.toString())
        }

        try {
            val code = connection.responseCode
            val body = readResponseBody(connection)
            if (code !in 200..299) {
                throw IOException("投屏仪表 OTA 准备失败 $code：${body.take(160).ifBlank { "无错误详情" }}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun uploadProgress(file: PreparedOtaFile, sent: Long): Int {
        return ((sent * 100L) / file.size).coerceIn(0L, 99L).toInt()
    }

    private fun publishUploadProgress(file: PreparedOtaFile, ip: String, sent: Long, progress: Int = uploadProgress(file, sent)) {
        _state.value = _state.value.copy(
            stage = OtaUpdateStage.Uploading,
            targetIp = ip,
            progressPercent = progress,
            sentBytes = sent,
            statusText = "正在上传固件到投屏仪表"
        )
    }

    private fun readResponseBody(connection: HttpURLConnection): String {
        val stream = if (connection.responseCode in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        } ?: return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private data class PreparedOtaFile(
        val file: File,
        val name: String,
        val size: Long,
        val sha256: String,
    )
}
