package com.hinnka.mycamera.ml

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.hinnka.mycamera.utils.PLog
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * MediaPipe Hair Segmenter in VIDEO mode. VIDEO mode retains temporal state between guide frames;
 * calls are serialized on one owner thread and use strictly increasing timestamps.
 */
object SharedHairSegmenter {
    private const val TAG = "SharedHairSegmenter"
    private const val MODEL_ASSET = "cinematic_ai/hair_segmenter.tflite"
    private const val MAX_INPUT_EDGE = 512 // Preserve hair detail at the model's native input edge.
    private const val MIN_MASK_PIXELS = 16

    private val mutex = Mutex()
    private val dispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, TAG).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    private var segmenter: ImageSegmenter? = null
    private var hairMaskIndex = 1
    private var lastTimestampMs = 0L

    suspend fun prewarm(context: Context) {
        withContext(dispatcher) {
            mutex.withLock {
                ensureActive()
                if (segmenter == null) segmenter = createSegmenter(context.applicationContext)
            }
        }
    }

    suspend fun estimateHairMask(
        context: Context,
        inputBitmap: Bitmap,
        cameraTimestampMs: Long,
    ): SubjectMask? {
        return try {
            withContext(dispatcher) {
                mutex.withLock {
                    ensureActive()
                    val active = segmenter
                        ?: createSegmenter(context.applicationContext).also { segmenter = it }
                    val scale = minOf(
                        1f,
                        MAX_INPUT_EDGE.toFloat() / maxOf(inputBitmap.width, inputBitmap.height).coerceAtLeast(1),
                    )
                    val width = maxOf(1, (inputBitmap.width * scale).toInt())
                    val height = maxOf(1, (inputBitmap.height * scale).toInt())
                    val guide = if (width == inputBitmap.width && height == inputBitmap.height) {
                        inputBitmap
                    } else {
                        Bitmap.createScaledBitmap(inputBitmap, width, height, true)
                    }
                    try {
                        val timestamp = maxOf(cameraTimestampMs, lastTimestampMs + 1L)
                        val image = BitmapImageBuilder(guide).build()
                        val result = try {
                            active.segmentForVideo(image, timestamp)
                        } finally {
                            // MediaPipe MPImage keeps a reference-counted native bitmap wrapper.
                            image.close()
                        }
                        lastTimestampMs = timestamp
                        ensureActive()
                        val masks = result.confidenceMasks().orElse(null) ?: return@withLock null
                        try {
                            if (masks.isEmpty()) return@withLock null
                            val index = hairMaskIndex.takeIf { it in masks.indices } ?: masks.lastIndex
                            val hairImage = masks[index]
                            val floatBuffer = ByteBufferExtractor.extract(hairImage)
                                .order(ByteOrder.nativeOrder())
                                .asFloatBuffer()
                            val maskWidth = hairImage.width
                            val maskHeight = hairImage.height
                            val count = maskWidth * maskHeight
                            if (maskWidth <= 0 || maskHeight <= 0 ||
                                count < MIN_MASK_PIXELS || floatBuffer.capacity() < count
                            ) {
                                PLog.w(TAG, "Invalid hair confidence mask: ${maskWidth}x${maskHeight}")
                                return@withLock null
                            }
                            val values = FloatArray(count)
                            for (i in 0 until count) {
                                val value = floatBuffer.get(i)
                                values[i] = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
                            }
                            SubjectMask(maskWidth, maskHeight, values, SubjectMaskRegion.FULL)
                        } finally {
                            // ImageSegmenter returns copied CPU masks when no result listener is set.
                            // Release every native image as soon as its confidence data is copied.
                            masks.forEach { it.close() }
                            result.categoryMask().ifPresent { it.close() }
                        }
                    } finally {
                        if (guide !== inputBitmap && !guide.isRecycled) guide.recycle()
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PLog.e(TAG, "Hair confidence inference failed", error)
            null
        }
    }

    suspend fun close() {
        withContext(dispatcher) {
            mutex.withLock {
                val active = segmenter
                segmenter = null
                active?.close()
                lastTimestampMs = 0L
            }
        }
    }

    private fun createSegmenter(context: Context): ImageSegmenter {
        val startedAt = SystemClock.elapsedRealtime()
        val options = ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build())
            .setRunningMode(RunningMode.VIDEO)
            .setOutputCategoryMask(false)
            .setOutputConfidenceMasks(true)
            .build()
        val created = ImageSegmenter.createFromOptions(context, options)
        val labels = created.getLabels()
        val index = labels.indexOfFirst { it.equals("hair", ignoreCase = true) }
        if (index >= 0) {
            hairMaskIndex = index
        } else if (labels.isNotEmpty()) {
            created.close()
            error("Hair Segmenter model has no hair label: $labels")
        } else {
            // Pinned upstream model confidence channels are [background, hair].
            hairMaskIndex = 1
        }
        PLog.i(
            TAG,
            "Hair Segmenter ready: labels=$labels hairChannel=$hairMaskIndex mode=VIDEO " +
                "init=${SystemClock.elapsedRealtime() - startedAt}ms",
        )
        return created
    }
}
