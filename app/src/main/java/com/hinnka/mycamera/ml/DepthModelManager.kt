package com.hinnka.mycamera.ml

import android.content.Context
import android.net.Uri
import com.hinnka.mycamera.utils.PLog
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.tensorflow.lite.Interpreter

enum class DepthEngine(
    val displayName: String,
    internal val directory: String,
    internal val fileName: String,
    internal val assetPath: String,
    internal val assetSha256: String,
) {
    DEPTH_ANYTHING_V2(
        "Depth Anything V2",
        "ml_models/depth_anything_v2",
        "depth_anything_v2.tflite",
        "depth_models/depth_anything_v2_small.tflite",
        "f74509422e4a9270a354b249a9193abdd4903354be63701262238a7f4b869611",
    ),
    MIDAS(
        "MiDaS",
        "ml_models/midas",
        "midas_small.tflite",
        "depth_models/midas_small.tflite",
        "bec9bce704789e504ec306196fcb0aabe90fd25c2b9d7db382339741950890ca",
    ),
}

sealed interface DepthModelDownloadState {
    data object Missing : DepthModelDownloadState

    data class Downloading(
        val progress: Float?,
        val isInstalling: Boolean
    ) : DepthModelDownloadState

    data object Importing : DepthModelDownloadState

    data object Ready : DepthModelDownloadState

    data object Failed : DepthModelDownloadState
}

/**
 * Owns the optional depth model lifecycle.
 *
 * The model is kept in app-private storage and is installed atomically only after
 * it has been verified as a TFLite model compatible with the app's depth pipeline.
 * The bundled download additionally retains exact size and SHA-256 verification.
 */
object DepthModelManager {
    private const val TAG = "DepthModelManager"
    private const val MODEL_DIRECTORY = "ml_models/depth_anything_v2"
    private const val MODEL_FILE_NAME = "depth_anything_v2.tflite"
    private const val MODEL_ARCHIVE_PART_FILE_NAME = "depth_anything_v2.zip.part"
    private const val MODEL_IMPORT_PART_FILE_NAME = "depth_anything_v2.import.part"
    private const val MODEL_PART_FILE_NAME = "depth_anything_v2.tflite.part"
    private const val EXPECTED_MODEL_SIZE_BYTES = 98_920_480L
    private const val MAX_IMPORT_SIZE_BYTES = 256L * 1024L * 1024L
    private const val OFFICIAL_MODEL_SHA256 =
        "69302c7b94a2ebe6f31d5caa78cb72d7e15f5ba72804d0423e699787368a255f"

    const val MODEL_DOWNLOAD_URL =
        "https://qaihub-public-assets.s3.us-west-2.amazonaws.com/qai-hub-models/models/depth_anything_v2/releases/v0.59.0/depth_anything_v2-tflite-float.zip"

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()
    private val _state = MutableStateFlow<DepthModelDownloadState>(DepthModelDownloadState.Missing)
    private var initialized = false
    private var operationJob: Job? = null

    @Volatile
    internal var installationRevision: Long = 0L
        private set
    private val _installationRevisionFlow = MutableStateFlow(0L)
    val installationRevisionFlow: StateFlow<Long> = _installationRevisionFlow.asStateFlow()

    val state: StateFlow<DepthModelDownloadState> = _state.asStateFlow()

    fun observe(context: Context): StateFlow<DepthModelDownloadState> {
        initialize(context.applicationContext)
        return state
    }

    fun isInstalled(context: Context): Boolean =
        isInstalled(context, DepthEngine.DEPTH_ANYTHING_V2)

    fun isInstalled(context: Context, engine: DepthEngine): Boolean {
        val appContext = context.applicationContext
        if (engine == DepthEngine.DEPTH_ANYTHING_V2) initialize(appContext)
        return hasBundledModel(appContext, engine) ||
            installedModelFileOrNull(appContext, engine) != null
    }

    /**
     * The two cinematic networks are packaged as uncompressed TFLite assets.
     * Memory-map them directly from the APK; no first-run copy/download is needed.
     */
    fun openModelBuffer(context: Context, engine: DepthEngine): MappedByteBuffer {
        val appContext = context.applicationContext
        if (hasBundledModel(appContext, engine)) {
            val descriptor = appContext.assets.openFd(engine.assetPath)
            descriptor.use { asset ->
                FileInputStream(asset.fileDescriptor).channel.use { channel ->
                    return channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        asset.startOffset,
                        asset.declaredLength,
                    )
                }
            }
        }

        val modelFile = installedModelFileOrNull(appContext, engine)
            ?: throw IllegalStateException("${engine.displayName} model is not available")
        return FileInputStream(modelFile).channel.use { channel ->
            channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
        }
    }

    fun hasBundledModel(context: Context, engine: DepthEngine): Boolean {
        return runCatching {
            context.applicationContext.assets.openFd(engine.assetPath).use { descriptor ->
                descriptor.declaredLength > 8L
            }
        }.getOrDefault(false)
    }

    fun installedModelFileOrNull(context: Context): File? =
        installedModelFileOrNull(context, DepthEngine.DEPTH_ANYTHING_V2)

    fun installedModelFileOrNull(context: Context, engine: DepthEngine): File? {
        val modelFile = modelFile(context.applicationContext, engine)
        return modelFile.takeIf(::hasValidInstalledModelFile)
    }

    fun requireInstalledModelFile(context: Context): File =
        requireInstalledModelFile(context, DepthEngine.DEPTH_ANYTHING_V2)

    fun requireInstalledModelFile(context: Context, engine: DepthEngine): File {
        return installedModelFileOrNull(context, engine)
            ?: throw IllegalStateException("A compatible ${engine.displayName} depth model is not installed")
    }

    internal fun installedModelFingerprint(context: Context): String =
        installedModelFingerprint(context, DepthEngine.DEPTH_ANYTHING_V2)

    internal fun installedModelFingerprint(context: Context, engine: DepthEngine): String {
        if (hasBundledModel(context, engine)) return engine.assetSha256
        return sha256(requireInstalledModelFile(context.applicationContext, engine))
    }

    fun download(context: Context) {
        val appContext = context.applicationContext
        initialize(appContext)
        synchronized(lock) {
            if (isInstalled(appContext, DepthEngine.DEPTH_ANYTHING_V2)) {
                _state.value = DepthModelDownloadState.Ready
                return
            }
            if (operationJob?.isActive == true) {
                return
            }

            _state.value = DepthModelDownloadState.Downloading(
                progress = 0f,
                isInstalling = false
            )
            val newJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    downloadAndInstall(appContext)
                    _state.value = DepthModelDownloadState.Ready
                } catch (e: Exception) {
                    PLog.w(TAG, "Failed to download or install the default depth model", e)
                    _state.value = DepthModelDownloadState.Failed
                }
            }
            operationJob = newJob
            newJob.invokeOnCompletion {
                synchronized(lock) {
                    if (operationJob === newJob) {
                        operationJob = null
                    }
                }
            }
            newJob.start()
        }
    }

    fun importModel(context: Context, source: Uri) =
        importModel(context, source, DepthEngine.DEPTH_ANYTHING_V2)

    fun importModel(context: Context, source: Uri, engine: DepthEngine) {
        val appContext = context.applicationContext
        initialize(appContext)
        synchronized(lock) {
            if (operationJob?.isActive == true) {
                return
            }

            _state.value = DepthModelDownloadState.Importing
            val newJob = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    importAndInstall(appContext, source, engine)
                    _state.value = DepthModelDownloadState.Ready
                } catch (e: Exception) {
                    PLog.e(TAG, "Failed to import or install depth model", e)
                    _state.value = DepthModelDownloadState.Failed
                }
            }
            operationJob = newJob
            newJob.invokeOnCompletion {
                synchronized(lock) {
                    if (operationJob === newJob) {
                        operationJob = null
                    }
                }
            }
            newJob.start()
        }
    }

    private fun initialize(context: Context) {
        synchronized(lock) {
            if (initialized) {
                return
            }
            _state.value = if (
                hasBundledModel(context, DepthEngine.DEPTH_ANYTHING_V2) ||
                installedModelFileOrNull(context) != null
            ) {
                DepthModelDownloadState.Ready
            } else {
                DepthModelDownloadState.Missing
            }
            initialized = true
        }
    }

    private fun downloadAndInstall(context: Context) {
        val modelDirectory = modelDirectory(context)
        if (!modelDirectory.isDirectory && !modelDirectory.mkdirs()) {
            throw IOException("Cannot create depth model directory: ${modelDirectory.absolutePath}")
        }

        val archivePartFile = File(modelDirectory, MODEL_ARCHIVE_PART_FILE_NAME)
        val modelPartFile = File(modelDirectory, MODEL_PART_FILE_NAME)
        archivePartFile.deleteIfExistsOrThrow()
        modelPartFile.deleteIfExistsOrThrow()

        try {
            downloadArchive(archivePartFile)
            _state.value = DepthModelDownloadState.Downloading(
                progress = 1f,
                isInstalling = true
            )
            extractOfficialModel(archivePartFile, modelPartFile)
            validateOfficialModel(modelPartFile)
            installAtomically(modelPartFile, modelFile(context))
            publishInstallation()
            PLog.d(TAG, "Default depth model installed: ${modelFile(context).absolutePath}")
        } finally {
            archivePartFile.deleteIfExistsOrLog()
            modelPartFile.deleteIfExistsOrLog()
        }
    }

    private fun importAndInstall(context: Context, source: Uri, engine: DepthEngine) {
        val modelDirectory = modelDirectory(context, engine)
        if (!modelDirectory.isDirectory && !modelDirectory.mkdirs()) {
            throw IOException("Cannot create depth model directory: ${modelDirectory.absolutePath}")
        }

        val importPartFile = File(modelDirectory, MODEL_IMPORT_PART_FILE_NAME)
        val modelPartFile = File(modelDirectory, MODEL_PART_FILE_NAME)
        importPartFile.deleteIfExistsOrThrow()
        modelPartFile.deleteIfExistsOrThrow()

        try {
            copyImportedSource(context, source, importPartFile)
            when (detectDepthModelImportFormat(importPartFile)) {
                DepthModelImportFormat.TFLITE -> {
                    Files.move(
                        importPartFile.toPath(),
                        modelPartFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                }
                DepthModelImportFormat.ZIP -> extractImportedModel(importPartFile, modelPartFile)
                null -> throw IOException(
                    "Selected file is neither a TFLite model nor a ZIP archive"
                )
            }
            validateImportedModel(modelPartFile)
            installAtomically(modelPartFile, modelFile(context, engine))
            publishInstallation()
            PLog.d(TAG, "Compatible ${engine.displayName} depth model imported successfully")
        } finally {
            importPartFile.deleteIfExistsOrLog()
            modelPartFile.deleteIfExistsOrLog()
        }
    }

    private fun copyImportedSource(context: Context, source: Uri, target: File) {
        val input = context.contentResolver.openInputStream(source)
            ?: throw IOException("Cannot open selected depth model file")
        input.use {
            FileOutputStream(target).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copiedBytes = 0L
                while (true) {
                    val read = it.read(buffer)
                    if (read < 0) {
                        break
                    }
                    copiedBytes += read
                    if (copiedBytes > MAX_IMPORT_SIZE_BYTES) {
                        throw IOException("Selected depth model file exceeds import size limit")
                    }
                    output.write(buffer, 0, read)
                }
                output.fd.sync()
            }
        }
    }

    private fun downloadArchive(target: File) {
        val request = Request.Builder()
            .url(MODEL_DOWNLOAD_URL)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Model download failed with HTTP ${response.code}")
            }
            val body = response.body ?: throw IOException("Model download response has no body")
            val totalBytes = body.contentLength().takeIf { it > 0L }
            var downloadedBytes = 0L
            var lastPublishedBytes = 0L

            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (downloadedBytes - lastPublishedBytes >= PROGRESS_UPDATE_BYTES) {
                            publishDownloadProgress(downloadedBytes, totalBytes)
                            lastPublishedBytes = downloadedBytes
                        }
                    }
                    output.fd.sync()
                }
            }
            publishDownloadProgress(downloadedBytes, totalBytes)
            if (totalBytes != null && downloadedBytes != totalBytes) {
                throw IOException(
                    "Incomplete model archive: downloaded=$downloadedBytes expected=$totalBytes"
                )
            }
        }
    }

    private fun publishDownloadProgress(downloadedBytes: Long, totalBytes: Long?) {
        _state.value = DepthModelDownloadState.Downloading(
            progress = totalBytes?.let {
                (downloadedBytes.toDouble() / it.toDouble()).toFloat().coerceIn(0f, 1f)
            },
            isInstalling = false
        )
    }

    private fun extractOfficialModel(archive: File, target: File) {
        var modelEntryFound = false
        FileInputStream(archive).use { fileInput ->
            ZipInputStream(fileInput).use { zipInput ->
                var entry = zipInput.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.substringAfterLast('/') == MODEL_FILE_NAME) {
                        if (entry.size >= 0L && entry.size != EXPECTED_MODEL_SIZE_BYTES) {
                            throw IOException("Unexpected depth model entry size: ${entry.size}")
                        }
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var extractedBytes = 0L
                            while (true) {
                                val read = zipInput.read(buffer)
                                if (read < 0) {
                                    break
                                }
                                extractedBytes += read
                                if (extractedBytes > EXPECTED_MODEL_SIZE_BYTES) {
                                    throw IOException("Depth model ZIP entry exceeds expected size")
                                }
                                output.write(buffer, 0, read)
                            }
                            output.fd.sync()
                        }
                        modelEntryFound = true
                        zipInput.closeEntry()
                        break
                    }
                    zipInput.closeEntry()
                    entry = zipInput.nextEntry
                }
            }
        }
        if (!modelEntryFound) {
            throw IOException("Depth model archive does not contain $MODEL_FILE_NAME")
        }
    }

    private fun extractImportedModel(archive: File, target: File) {
        var tfliteEntryFound = false
        var extractedBytes = 0L
        var lastCompatibilityError: Exception? = null
        FileInputStream(archive).use { fileInput ->
            ZipInputStream(fileInput).use { zipInput ->
                var entry = zipInput.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        target.deleteIfExistsOrThrow()
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = zipInput.read(buffer)
                                if (read < 0) break
                                extractedBytes += read
                                if (extractedBytes > MAX_IMPORT_SIZE_BYTES) {
                                    throw IOException("Depth model ZIP exceeds import size limit")
                                }
                                output.write(buffer, 0, read)
                            }
                            output.fd.sync()
                        }
                        if (detectDepthModelImportFormat(target) == DepthModelImportFormat.TFLITE) {
                            tfliteEntryFound = true
                            try {
                                validateImportedModel(target)
                                zipInput.closeEntry()
                                return
                            } catch (e: Exception) {
                                lastCompatibilityError = e
                            }
                        }
                    }
                    zipInput.closeEntry()
                    entry = zipInput.nextEntry
                }
            }
        }
        target.deleteIfExistsOrLog()
        if (!tfliteEntryFound) {
            throw IOException("Depth model archive does not contain a TFLite model")
        }
        throw IOException("Depth model archive has no compatible TFLite model", lastCompatibilityError)
    }

    private fun validateOfficialModel(file: File) {
        if (!hasTfliteHeader(file) || file.length() != EXPECTED_MODEL_SIZE_BYTES) {
            throw IOException("Default depth model has an invalid size or TFLite header")
        }
        if (sha256(file) != OFFICIAL_MODEL_SHA256) {
            throw IOException("Depth model checksum mismatch")
        }
        validateImportedModel(file)
    }

    private fun validateImportedModel(file: File) {
        if (!hasValidInstalledModelFile(file)) {
            throw IOException("Depth model has an invalid size or TFLite header")
        }
        try {
            Interpreter(file).use(::inspectDepthModelContract)
        } catch (e: Exception) {
            throw IOException("TFLite model is incompatible with the depth pipeline", e)
        }
    }

    private fun publishInstallation() {
        synchronized(lock) {
            installationRevision += 1L
            _installationRevisionFlow.value = installationRevision
        }
    }

    private fun installAtomically(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun hasValidInstalledModelFile(file: File): Boolean {
        if (!file.isFile || file.length() < TFLITE_HEADER_SIZE || file.length() > MAX_IMPORT_SIZE_BYTES) {
            return false
        }
        return hasTfliteHeader(file)
    }

    private fun hasTfliteHeader(file: File): Boolean {
        val header = ByteArray(TFLITE_HEADER_SIZE)
        return runCatching {
            FileInputStream(file).use { input ->
                input.read(header) == header.size
            } && header.copyOfRange(4, 8).contentEquals(TFLITE_FILE_IDENTIFIER)
        }.getOrDefault(false)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") {
            (it.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }

    private fun modelDirectory(
        context: Context,
        engine: DepthEngine = DepthEngine.DEPTH_ANYTHING_V2,
    ): File = File(context.filesDir, engine.directory)

    private fun modelFile(
        context: Context,
        engine: DepthEngine = DepthEngine.DEPTH_ANYTHING_V2,
    ): File = File(modelDirectory(context, engine), engine.fileName)

    private fun File.deleteIfExistsOrThrow() {
        if (exists() && !delete()) {
            throw IOException("Cannot remove stale temporary file: $absolutePath")
        }
    }

    private fun File.deleteIfExistsOrLog() {
        if (exists() && !delete()) {
            PLog.w(TAG, "Cannot remove temporary file: $absolutePath")
        }
    }

    private const val DEFAULT_BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_UPDATE_BYTES = 256 * 1024L
    private const val TFLITE_HEADER_SIZE = 8
    private val TFLITE_FILE_IDENTIFIER =
        "TFL3".toByteArray(StandardCharsets.US_ASCII)
}
