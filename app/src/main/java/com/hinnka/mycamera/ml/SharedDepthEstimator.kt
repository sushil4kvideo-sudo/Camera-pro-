package com.hinnka.mycamera.ml

import android.content.Context
import android.graphics.Bitmap
import com.hinnka.mycamera.utils.PLog
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

object SharedDepthEstimator {
    private const val TAG = "SharedDepthEstimator"
    private val mutex = Mutex()
    private val estimatorDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SharedDepthEstimator").apply {
            isDaemon = true
        }
    }.asCoroutineDispatcher()

    private val estimators = mutableMapOf<DepthEngine, DepthEstimator>()
    private var estimatorInstallationRevision = -1L

    suspend fun prewarm(
        context: Context,
        engine: DepthEngine = DepthEngine.DEPTH_ANYTHING_V2,
    ) {
        if (!DepthModelManager.isInstalled(context, engine)) {
            throw IllegalStateException("A compatible ${engine.displayName} depth model is not installed")
        }
        withEstimator(context, engine) { }
    }

    suspend fun estimateDepth(
        context: Context,
        inputBitmap: Bitmap,
        engine: DepthEngine = DepthEngine.DEPTH_ANYTHING_V2,
    ): RelativeDepthMap? {
        if (!DepthModelManager.isInstalled(context, engine)) {
            return null
        }
        return try {
            withEstimator(context, engine) { estimator ->
                estimator.estimateDepth(inputBitmap)
            }
        } catch (e: Exception) {
            PLog.e(TAG, "Depth model inference is unavailable", e)
            null
        }
    }

    private suspend fun <T> withEstimator(
        context: Context,
        engine: DepthEngine,
        block: (DepthEstimator) -> T,
    ): T = withContext(estimatorDispatcher) {
        mutex.withLock {
            val currentRevision = DepthModelManager.installationRevision
            if (estimatorInstallationRevision != currentRevision) {
                estimators.values.forEach(DepthEstimator::close)
                estimators.clear()
                estimatorInstallationRevision = currentRevision
            }
            val resolved = estimators[engine] ?: DepthEstimator(context.applicationContext, engine).also { created ->
                if (!created.isReady) {
                    created.close()
                    throw IllegalStateException("${engine.displayName} depth model interpreter initialization failed")
                }
                estimators[engine] = created
            }
            block(resolved)
        }
    }

    suspend fun close() {
        withContext(estimatorDispatcher) {
            mutex.withLock {
                estimators.values.forEach(DepthEstimator::close)
                estimators.clear()
                estimatorInstallationRevision = -1L
            }
        }
    }
}
