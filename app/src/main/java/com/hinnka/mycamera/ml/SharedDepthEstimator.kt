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

    @Volatile
    private var estimator: DepthEstimator? = null
    private var estimatorInstallationRevision = -1L

    suspend fun prewarm(context: Context) {
        val appContext = context.applicationContext
        val bundledModelReady = withContext(estimatorDispatcher) {
            DepthModelManager.ensureBundledModelInstalled(appContext)
        }
        if (!bundledModelReady) {
            throw IllegalStateException("The bundled Depth Anything V2 model failed verification")
        }
        withEstimator(appContext) { }
    }

    suspend fun estimateDepth(
        context: Context,
        inputBitmap: Bitmap
    ): RelativeDepthMap? {
        val appContext = context.applicationContext
        val bundledModelReady = withContext(estimatorDispatcher) {
            DepthModelManager.ensureBundledModelInstalled(appContext)
        }
        if (!bundledModelReady) return null
        return try {
            withEstimator(appContext) { estimator ->
                estimator.estimateDepth(inputBitmap)
            }
        } catch (e: Exception) {
            PLog.e(TAG, "Depth model inference is unavailable", e)
            null
        }
    }

    private suspend fun <T> withEstimator(
        context: Context,
        block: (DepthEstimator) -> T
    ): T = withContext(estimatorDispatcher) {
        mutex.withLock {
            val currentRevision = DepthModelManager.installationRevision
            if (estimator != null && estimatorInstallationRevision != currentRevision) {
                estimator?.close()
                estimator = null
            }
            val resolved = estimator ?: DepthEstimator(context.applicationContext).also { created ->
                if (!created.isReady) {
                    created.close()
                    throw IllegalStateException("Depth model interpreter initialization failed")
                }
                estimator = created
                estimatorInstallationRevision = currentRevision
            }
            block(resolved)
        }
    }

    suspend fun close() {
        withContext(estimatorDispatcher) {
            mutex.withLock {
                estimator?.close()
                estimator = null
                estimatorInstallationRevision = -1L
            }
        }
    }
}
