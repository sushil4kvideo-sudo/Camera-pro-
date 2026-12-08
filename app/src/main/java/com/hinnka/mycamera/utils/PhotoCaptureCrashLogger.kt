package com.hinnka.mycamera.utils

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.os.Build
import android.util.Log
import com.hinnka.mycamera.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Captures fatal app failures and keeps a bounded recent-log ring on disk.
 *
 * Java/Kotlin uncaught exceptions are written synchronously before the previous
 * process handler runs. Native crashes and ANRs are recovered from ApplicationExitInfo
 * on the next launch. Reports stay on-device until the user clears them.
 */
object PhotoCaptureCrashLogger {
    private const val TAG = "AppCrashDiagnostics"
    private const val ACTIVE_FILE = "photo_capture_active.txt"
    private const val TRACE_FILE = "photo_capture_trace.txt"
    private const val REPORT_FILE = "app_crash_diagnostic_report.txt"
    private const val LEGACY_REPORT_FILE = "photo_capture_crash_report.txt"
    private const val RECENT_LOG_FILE = "app_recent_logs.txt"
    private const val PREFS_FILE = "app_crash_diagnostics"
    private const val PREF_ACKNOWLEDGED_HASH = "acknowledged_report_hash"
    private const val PREF_HANDLED_EXIT_TIMESTAMP = "handled_exit_timestamp"
    private const val MAX_TRACE_BYTES = 512 * 1024
    private const val MAX_RECENT_LOG_BYTES = 384 * 1024
    private const val MAX_EXIT_TRACE_BYTES = 160 * 1024
    private const val MAX_REPORT_CHARS = 512 * 1024
    private const val EXIT_REPORT_MATCH_WINDOW_MS = 30_000L

    private val lock = Any()
    private val persistentLogLock = Any()
    private val activeCaptureIds = linkedSetOf<String>()
    private val _pendingCrashReport = MutableStateFlow<String?>(null)
    val pendingCrashReport: StateFlow<String?> = _pendingCrashReport.asStateFlow()

    @Volatile private var app: Application? = null
    private var installedHandler: Thread.UncaughtExceptionHandler? = null

    // PLog never performs file I/O on camera/GL threads. A bounded queue prevents
    // diagnostic logging from growing memory use during a noisy session.
    private val persistentLogWriter = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(512),
        { runnable -> Thread(runnable, "Photon-CrashLog").apply { isDaemon = true } },
        ThreadPoolExecutor.DiscardOldestPolicy(),
    )

    /**
     * Install early, then call again after Bugly initializes so this handler wraps
     * the SDK handler while still delegating to it after the report is saved.
     */
    fun install(application: Application) {
        synchronized(lock) {
            if (app == null) {
                app = application
                recoverInterruptedCaptureLocked()

                val savedReport = readReportLocked()
                if (_pendingCrashReport.value == null && !savedReport.isNullOrBlank()) {
                    if (reportHash(savedReport) != preferences().getString(PREF_ACKNOWLEDGED_HASH, null)) {
                        _pendingCrashReport.value = savedReport
                    }
                }
                recoverUnexpectedProcessExitLocked()
            }
            installUncaughtExceptionHandlerLocked()
        }
    }

    private fun installUncaughtExceptionHandlerLocked() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        if (installedHandler != null && previousHandler === installedHandler) return

        val diagnosticsHandler = Thread.UncaughtExceptionHandler { thread, error ->
            runCatching {
                synchronized(lock) {
                    val persisted = writeCrashReportLocked(
                        cause = "Uncaught " + error.javaClass.name + ": " + (error.message ?: "no message"),
                        threadName = thread.name,
                        throwable = error,
                        exitDetails = null,
                    )
                    // The fatal report now contains the active capture trace. Remove the
                    // marker so the next launch does not replace its real stack trace
                    // with a generic "capture interrupted" report.
                    if (persisted) {
                        activeCaptureIds.clear()
                        persistActiveMarkerLocked()
                    }
                }
            }.onFailure { loggingError ->
                Log.e(TAG, "Could not persist fatal crash diagnostics", loggingError)
            }

            if (previousHandler != null) {
                previousHandler.uncaughtException(thread, error)
            } else {
                Log.e(TAG, "Fatal uncaught exception", error)
                android.os.Process.killProcess(android.os.Process.myPid())
                System.exit(10)
            }
        }

        Thread.setDefaultUncaughtExceptionHandler(diagnosticsHandler)
        installedHandler = diagnosticsHandler
    }

    /** Begin only after Camera2 accepts and reserves the photo request. */
    fun beginPhotoCapture(captureId: String, details: Map<String, String>) {
        synchronized(lock) {
            if (app == null) return
            if (activeCaptureIds.isEmpty()) traceFile()?.delete()
            activeCaptureIds.add(captureId)
            persistActiveMarkerLocked()
            appendTraceLocked(
                buildString {
                    appendLine("========== PHOTO CAPTURE BEGIN ==========")
                    appendLine("time=" + now())
                    appendLine("photoId=" + captureId)
                    appendLine("appVersion=" + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")")
                    appendLine("device=" + Build.MANUFACTURER + " " + Build.MODEL)
                    appendLine("android=" + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")")
                    details.forEach { (key, value) -> appendLine(key + "=" + value) }
                }
            )
        }
    }

    fun recordEvent(event: String, details: String = "") {
        synchronized(lock) {
            if (activeCaptureIds.isEmpty()) return
            appendTraceLocked(now() + " I/PHOTO_CAPTURE [" + event + "] " + details.take(12_000))
        }
    }

    /** Called by PLog for every entry; persistence is dispatched off the caller thread. */
    fun recordLog(
        timestamp: Long,
        level: String,
        tag: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timestamp))
        val stack = throwable?.let { "\n" + Log.getStackTraceString(it).take(24_000) }.orEmpty()
        val line = time + " " + level + "/" + tag + ": " + message.take(8_000) + stack

        if (app != null) {
            runCatching {
                persistentLogWriter.execute { appendPersistentLog(line) }
            }.onFailure { Log.w(TAG, "Unable to queue recent diagnostic log", it) }
        }

        synchronized(lock) {
            if (activeCaptureIds.isNotEmpty()) appendTraceLocked(line)
        }
    }

    fun finishPhotoCapture(captureId: String, success: Boolean, failureReason: String? = null) {
        synchronized(lock) {
            if (!activeCaptureIds.contains(captureId)) return
            appendTraceLocked(
                now() + " I/PHOTO_CAPTURE [FINISH] photoId=" + captureId +
                    " success=" + success +
                    (failureReason?.let { " reason=" + it.take(4_000) } ?: "")
            )
            if (!success) {
                writeCrashReportLocked(
                    cause = failureReason ?: "Photo capture/processing failed",
                    threadName = Thread.currentThread().name,
                    throwable = null,
                    exitDetails = null,
                )
            }
            activeCaptureIds.remove(captureId)
            persistActiveMarkerLocked()
        }
    }

    /** Acknowledge the prompt but retain the report so it remains available in Settings. */
    fun dismissPendingReport() {
        synchronized(lock) {
            val report = _pendingCrashReport.value ?: readReportLocked()
            if (!report.isNullOrBlank()) {
                preferences().edit()
                    .putString(PREF_ACKNOWLEDGED_HASH, reportHash(report))
                    .commit()
            }
            _pendingCrashReport.value = null
        }
    }

    fun loadSavedReport(): String? = synchronized(lock) {
        readReportLocked()?.takeIf { it.isNotBlank() }
    }

    fun clearSavedReport() {
        synchronized(lock) {
            reportFile()?.delete()
            legacyReportFile()?.delete()
            preferences().edit().remove(PREF_ACKNOWLEDGED_HASH).commit()
            _pendingCrashReport.value = null
        }
    }

    private fun recoverInterruptedCaptureLocked() {
        val marker = activeMarkerFile() ?: return
        if (!marker.isFile) return
        val ids = runCatching { marker.readLines(Charsets.UTF_8).filter { it.isNotBlank() } }
            .getOrDefault(emptyList())
        if (ids.isEmpty()) {
            marker.delete()
            return
        }

        val exitInfo = latestProcessExitInfo()
        val priorReport = readReportLocked()
        val reportFile = reportFile()?.takeIf { it.isFile }
            ?: legacyReportFile()?.takeIf { it.isFile }
        val priorReportMatchesThisExit = reportFile != null && exitInfo != null &&
            abs(exitInfo.timestamp - reportFile.lastModified()) <= EXIT_REPORT_MATCH_WINDOW_MS

        if (priorReportMatchesThisExit && !priorReport.isNullOrBlank()) {
            // The uncaught-exception handler already saved the useful fatal stack.
            // Keep it instead of replacing it with a less useful interruption summary.
            if (reportHash(priorReport) != preferences().getString(PREF_ACKNOWLEDGED_HASH, null)) {
                _pendingCrashReport.value = priorReport
            }
        } else {
            writeCrashReportLocked(
                cause = "The previous app process ended before the photo capture finished.",
                threadName = "previous process",
                throwable = null,
                exitDetails = exitInfo?.let(::formatProcessExit),
                captureIds = ids,
            )
        }
        activeCaptureIds.clear()
        marker.delete()
    }

    /**
     * Native crashes and ANRs cannot be caught by a Java uncaught-exception handler.
     * Android exposes their exit reason and (where available) a tombstone/ANR trace
     * when the app is launched again.
     */
    private fun recoverUnexpectedProcessExitLocked() {
        val exitInfo = latestProcessExitInfo() ?: return
        val handledTimestamp = preferences().getLong(PREF_HANDLED_EXIT_TIMESTAMP, 0L)
        if (exitInfo.timestamp <= handledTimestamp) return

        val existingReport = reportFile()?.takeIf { it.isFile }
        val legacyReport = legacyReportFile()?.takeIf { it.isFile }
        val reportTimestamp = existingReport?.lastModified() ?: legacyReport?.lastModified() ?: 0L
        if (reportTimestamp > 0L &&
            abs(exitInfo.timestamp - reportTimestamp) <= EXIT_REPORT_MATCH_WINDOW_MS
        ) {
            markExitHandled(exitInfo.timestamp)
            return
        }

        if (!isUnexpectedExit(exitInfo.reason)) {
            markExitHandled(exitInfo.timestamp)
            return
        }

        writeCrashReportLocked(
            cause = "Previous process exited unexpectedly: " + reasonName(exitInfo.reason),
            threadName = "previous process",
            throwable = null,
            exitDetails = formatProcessExit(exitInfo),
        )
        markExitHandled(exitInfo.timestamp)
    }

    private fun latestProcessExitInfo(): ApplicationExitInfo? {
        val context = app ?: return null
        return runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return@runCatching null
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 1).firstOrNull()
        }.getOrElse {
            Log.w(TAG, "Unable to read Android process exit history", it)
            null
        }
    }

    private fun isUnexpectedExit(reason: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true
        else -> false
    }

    private fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java/Kotlin crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
        ApplicationExitInfo.REASON_ANR -> "Application not responding (ANR)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Initialization failure"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Excessive resource usage"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory"
        ApplicationExitInfo.REASON_SIGNALED -> "Process terminated by signal"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "User requested stop"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "App package updated"
        else -> "Android process exit reason " + reason
    }

    private fun formatProcessExit(exitInfo: ApplicationExitInfo): String = buildString {
        appendLine("reason=" + reasonName(exitInfo.reason) + " (" + exitInfo.reason + ")")
        appendLine("status=" + exitInfo.status)
        appendLine("importance=" + exitInfo.importance)
        appendLine("timestamp=" + Date(exitInfo.timestamp))
        appendLine("description=" + (exitInfo.description ?: "unavailable"))
        readExitTrace(exitInfo)?.takeIf { it.isNotBlank() }?.let {
            appendLine()
            appendLine("--- Android native/ANR diagnostic trace ---")
            appendLine(it)
        }
    }.trim()

    private fun readExitTrace(exitInfo: ApplicationExitInfo): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val input = exitInfo.traceInputStream ?: return@runCatching null
            input.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (total < MAX_EXIT_TRACE_BYTES) {
                    val count = stream.read(buffer)
                    if (count <= 0) break
                    val accepted = minOf(count, MAX_EXIT_TRACE_BYTES - total)
                    output.write(buffer, 0, accepted)
                    total += accepted
                }
                output.toString(Charsets.UTF_8.name())
            }
        }.onFailure { Log.w(TAG, "Unable to read Android process-exit trace", it) }.getOrNull()
    }

    private fun writeCrashReportLocked(
        cause: String,
        threadName: String,
        throwable: Throwable?,
        exitDetails: String?,
        captureIds: List<String> = activeCaptureIds.toList(),
    ): Boolean {
        if (app == null) return false

        val photoTrace = traceFile()?.let {
            runCatching { it.readText(Charsets.UTF_8) }.getOrDefault("Unable to read photo capture trace.")
        }.orEmpty()
        val recentPersistentLogs = readPersistentLogs()
        val inMemoryLogs = runCatching { PLog.getFormattedLogs() }
            .getOrElse { "Unable to snapshot in-memory logs: " + it.javaClass.simpleName + ": " + it.message }

        val report = buildString {
            appendLine("========== PHOTON APP CRASH DIAGNOSTIC REPORT ==========")
            appendLine("time=" + now())
            appendLine("cause=" + cause)
            appendLine("thread=" + threadName)
            appendLine("captureIds=" + captureIds.joinToString(",").ifBlank { "none" })
            appendLine("app=" + BuildConfig.APPLICATION_ID + " version=" + BuildConfig.VERSION_NAME +
                " code=" + BuildConfig.VERSION_CODE + " buildType=" + BuildConfig.BUILD_TYPE)
            appendLine("device=" + Build.MANUFACTURER + " " + Build.MODEL + " hardware=" + Build.HARDWARE)
            appendLine("android=" + Build.VERSION.RELEASE + " API=" + Build.VERSION.SDK_INT)
            appendLine("abis=" + Build.SUPPORTED_ABIS.joinToString(","))
            if (!exitDetails.isNullOrBlank()) {
                appendLine()
                appendLine("--- Android process exit details ---")
                appendLine(exitDetails)
            }
            if (throwable != null) {
                appendLine()
                appendLine("--- Fatal exception stack trace ---")
                appendLine(Log.getStackTraceString(throwable))
            }
            appendLine()
            appendLine("--- Recent in-memory application logs ---")
            appendLine(inMemoryLogs)
            appendLine()
            appendLine("--- Persisted recent application logs (background-flushed) ---")
            appendLine(recentPersistentLogs.ifBlank { "No persisted PLog entries were available." })
            appendLine()
            appendLine("--- Photo capture trace ---")
            appendLine(photoTrace.ifBlank { "No photo capture trace was active." })
            appendLine()
            appendLine("========== END DIAGNOSTIC REPORT ==========")
        }.take(MAX_REPORT_CHARS)

        val destination = reportFile() ?: return false
        try {
            writeDurableText(destination, report)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to persist app crash diagnostic report", error)
            return false
        }
        _pendingCrashReport.value = report
        Log.e(TAG, "Crash diagnostic report saved to " + destination.absolutePath + ": " + cause)
        return true
    }

    private fun appendPersistentLog(line: String) {
        synchronized(persistentLogLock) {
            val file = recentLogFile() ?: return
            appendBoundedLineLocked(file, line, MAX_RECENT_LOG_BYTES)
        }
    }

    private fun readPersistentLogs(): String = synchronized(persistentLogLock) {
        val file = recentLogFile() ?: return@synchronized ""
        if (!file.isFile) return@synchronized ""
        runCatching { file.readText(Charsets.UTF_8).takeLast(MAX_RECENT_LOG_BYTES) }.getOrDefault("")
    }

    private fun appendTraceLocked(text: String) {
        val file = traceFile() ?: return
        appendBoundedLineLocked(file, text, MAX_TRACE_BYTES)
    }

    private fun appendBoundedLineLocked(file: File, text: String, maximumBytes: Int) {
        runCatching {
            file.parentFile?.mkdirs()
            FileOutputStream(file, true).use { output ->
                output.write((text.trimEnd() + "\n").toByteArray(Charsets.UTF_8))
                output.flush()
            }
            if (file.length() > maximumBytes) {
                val bytes = file.readBytes()
                val start = (bytes.size - maximumBytes).coerceAtLeast(0)
                val nextLine = (start until bytes.size)
                    .firstOrNull { bytes[it] == '\n'.code.toByte() } ?: -1
                val tail = if (nextLine >= 0) bytes.copyOfRange(nextLine + 1, bytes.size)
                    else bytes.copyOfRange(start, bytes.size)
                file.writeBytes(tail)
            }
        }.onFailure { Log.w(TAG, "Unable to append bounded diagnostic log", it) }
    }

    private fun persistActiveMarkerLocked() {
        val marker = activeMarkerFile() ?: return
        runCatching {
            if (activeCaptureIds.isEmpty()) marker.delete()
            else writeDurableText(marker, activeCaptureIds.joinToString("\n"))
        }.onFailure { Log.w(TAG, "Unable to persist active photo marker", it) }
    }

    private fun readReportLocked(): String? {
        val file = reportFile()?.takeIf { it.isFile } ?: legacyReportFile()?.takeIf { it.isFile }
        return file?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
    }

    private fun reportHash(report: String): String = report.hashCode().toString()

    private fun preferences() =
        checkNotNull(app).getSharedPreferences(PREFS_FILE, android.content.Context.MODE_PRIVATE)

    private fun markExitHandled(timestamp: Long) {
        preferences().edit().putLong(PREF_HANDLED_EXIT_TIMESTAMP, timestamp).commit()
    }

    private fun writeDurableText(file: File, text: String) {
        file.parentFile?.mkdirs()
        FileOutputStream(file, false).use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
            output.flush()
            output.fd.sync()
        }
    }

    private fun activeMarkerFile() = app?.filesDir?.resolve(ACTIVE_FILE)
    private fun traceFile() = app?.filesDir?.resolve(TRACE_FILE)
    private fun reportFile() = app?.filesDir?.resolve(REPORT_FILE)
    private fun legacyReportFile() = app?.filesDir?.resolve(LEGACY_REPORT_FILE)
    private fun recentLogFile() = app?.filesDir?.resolve(RECENT_LOG_FILE)
    private fun now(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}
