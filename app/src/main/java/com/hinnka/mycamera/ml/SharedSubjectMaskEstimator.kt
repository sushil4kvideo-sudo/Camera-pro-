package com.hinnka.mycamera.ml

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.hinnka.mycamera.utils.LargeDirectBuffer
import com.hinnka.mycamera.utils.PLog
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

/**
 * Shared lightweight person-segmentation model used by still-photo bokeh and live Cinematic.
 *
 * The bundled MediaPipe Selfie Segmenter model returns a foreground confidence mask. Depth
 * remains a separate input: it controls gradual background defocus, while this mask protects
 * the focused person and prevents subject colours bleeding into blurred pixels.
 */
object SharedSubjectMaskEstimator {
    private const val TAG = "SharedSubjectMaskEstimator"
    private const val MODEL_ASSET = "segmentation_models/selfie_segmenter.tflite"
    private const val MODEL_SIZE = 256
    private const val CHANNEL_COUNT = 3
    private const val MIN_OUTPUT_RANGE = 1e-6f

    private val mutex = Mutex()
    private val estimatorDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, TAG).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    // Interpreter creation, inference and close are confined to this dispatcher.
    private var interpreter: Interpreter? = null

    /** Load the small model before recording starts, avoiding first-frame initialization lag. */
    suspend fun prewarm(context: Context) {
        withContext(estimatorDispatcher) {
            mutex.withLock {
                ensureActive()
                if (interpreter == null) {
                    interpreter = createInterpreter(context.applicationContext)
                }
            }
        }
    }

    /**
     * Still photos may use a depth-guided subject crop for detail. Live video uses the full
     * frame so its mask stays in the same UV space as the corresponding depth map.
     */
    suspend fun estimateMask(
        context: Context,
        inputBitmap: Bitmap,
        depthMap: RelativeDepthMap,
        focusCrop: Boolean = true,
    ): SubjectMask? {
        return try {
            withContext(estimatorDispatcher) {
                mutex.withLock {
                    ensureActive()
                    val resolved = interpreter ?: createInterpreter(context.applicationContext).also {
                        interpreter = it
                    }
                    ensureActive()

                    val crop = if (focusCrop) {
                        val startedAt = SystemClock.elapsedRealtime()
                        val plan = DepthSubjectCropPlanner.plan(
                            depthMap,
                            inputBitmap.width,
                            inputBitmap.height,
                        )
                        PLog.d(
                            TAG,
                            "Selfie segmentation crop: reason=${plan.reason} crop=${plan.crop} " +
                                "foreground=${plan.foregroundFraction} separation=${plan.separation} " +
                                "plan=${SystemClock.elapsedRealtime() - startedAt}ms"
                        )
                        plan.crop
                    } else {
                        DepthSubjectCropPlanner.Crop(0, 0, inputBitmap.width, inputBitmap.height)
                    }

                    var result = runInference(resolved, inputBitmap, crop)
                    ensureActive()
                    if (result.touchesInteriorCropBoundary()) {
                        // A cut-off person is evidence that the local crop is incomplete.
                        PLog.d(TAG, "Segmentation crop rejected at foreground boundary; retrying full frame")
                        result = runInference(
                            resolved,
                            inputBitmap,
                            DepthSubjectCropPlanner.Crop(0, 0, inputBitmap.width, inputBitmap.height),
                        )
                    }
                    ensureActive()
                    result
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PLog.e(TAG, "Selfie segmentation inference failed", error)
            null
        }
    }

    suspend fun close() {
        withContext(estimatorDispatcher) {
            mutex.withLock {
                val current = interpreter
                interpreter = null
                current?.close()
            }
        }
    }

    private fun createInterpreter(context: Context): Interpreter {
        val startedAt = SystemClock.elapsedRealtime()
        val model = context.assets.openFd(MODEL_ASSET).use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    descriptor.startOffset,
                    descriptor.declaredLength,
                )
            }
        }
        val options = Interpreter.Options().apply {
            // This small model uses XNNPACK on CPU for predictable low-latency inference.
            setNumThreads(2)
            setUseXNNPACK(true)
        }
        val created = Interpreter(model, options)
        try {
            check(created.inputTensorCount == 1 && created.outputTensorCount == 1) {
                "Selfie Segmenter requires one RGB input and one confidence-mask output"
            }
            val input = created.getInputTensor(0)
            val output = created.getOutputTensor(0)
            check(
                input.dataType() == DataType.FLOAT32 &&
                    input.shape().contentEquals(intArrayOf(1, MODEL_SIZE, MODEL_SIZE, CHANNEL_COUNT))
            ) {
                "Unexpected Selfie Segmenter input: ${input.dataType()} ${input.shape().contentToString()}"
            }
            check(
                output.dataType() == DataType.FLOAT32 &&
                    output.shape().contentEquals(intArrayOf(1, MODEL_SIZE, MODEL_SIZE, 1))
            ) {
                "Unexpected Selfie Segmenter output: ${output.dataType()} ${output.shape().contentToString()}"
            }
            PLog.d(
                TAG,
                "Selfie Segmenter ready: backend=CPU/XNNPACK threads=2 " +
                    "input=${input.shape().contentToString()} output=${output.shape().contentToString()} " +
                    "init=${SystemClock.elapsedRealtime() - startedAt}ms"
            )
            return created
        } catch (error: Throwable) {
            created.close()
            throw error
        }
    }

    private fun runInference(
        model: Interpreter,
        inputBitmap: Bitmap,
        crop: DepthSubjectCropPlanner.Crop,
    ): SubjectMask {
        val startedAt = SystemClock.elapsedRealtime()
        var guide: Bitmap? = null
        var inputBytes: ByteBuffer? = null
        var outputBytes: ByteBuffer? = null
        try {
            // Resize and colour-convert in one draw, without allocating a full-resolution copy.
            val resized = Bitmap.createBitmap(
                MODEL_SIZE,
                MODEL_SIZE,
                Bitmap.Config.ARGB_8888,
                false,
                ColorSpace.get(ColorSpace.Named.SRGB),
            )
            guide = resized
            Canvas(resized).drawBitmap(
                inputBitmap,
                Rect(crop.left, crop.top, crop.right, crop.bottom),
                Rect(0, 0, MODEL_SIZE, MODEL_SIZE),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )

            val pixelCount = MODEL_SIZE * MODEL_SIZE
            val pixels = IntArray(pixelCount)
            resized.getPixels(pixels, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)

            val inputBuffer = LargeDirectBuffer.allocate(
                pixelCount.toLong() * CHANNEL_COUNT * Float.SIZE_BYTES,
                "Selfie Segmenter input",
            ) ?: throw IllegalStateException("Unable to allocate Selfie Segmenter input")
            inputBytes = inputBuffer
            val outputBuffer = LargeDirectBuffer.allocate(
                pixelCount.toLong() * Float.SIZE_BYTES,
                "Selfie Segmenter output",
            ) ?: throw IllegalStateException("Unable to allocate Selfie Segmenter output")
            outputBytes = outputBuffer

            // Model input normalization: RGB float values in [0, 1] (mean 0, std 255).
            val input = inputBuffer.asFloatBuffer()
            for (pixel in pixels) {
                input.put(((pixel ushr 16) and 0xff) / 255f)
                input.put(((pixel ushr 8) and 0xff) / 255f)
                input.put((pixel and 0xff) / 255f)
            }
            input.rewind()
            inputBuffer.rewind()
            outputBuffer.rewind()

            val inferenceStartedAt = SystemClock.elapsedRealtime()
            model.run(inputBuffer, outputBuffer)
            val inferenceFinishedAt = SystemClock.elapsedRealtime()

            outputBuffer.rewind()
            val output = outputBuffer.asFloatBuffer()
            val values = FloatArray(pixelCount)
            output.get(values)

            var minimum = Float.POSITIVE_INFINITY
            var maximum = Float.NEGATIVE_INFINITY
            for (index in values.indices) {
                val value = values[index]
                check(value.isFinite()) {
                    "Non-finite Selfie Segmenter confidence at pixel $index"
                }
                val confidence = value.coerceIn(0f, 1f)
                values[index] = confidence
                minimum = minOf(minimum, confidence)
                maximum = maxOf(maximum, confidence)
            }
            check(maximum - minimum > MIN_OUTPUT_RANGE) {
                "Selfie Segmenter returned a constant confidence mask"
            }

            PLog.d(
                TAG,
                "Selfie segmentation: backend=CPU/XNNPACK " +
                    "run=${inferenceFinishedAt - inferenceStartedAt}ms " +
                    "total=${SystemClock.elapsedRealtime() - startedAt}ms " +
                    "confidence=$minimum..$maximum source=${inputBitmap.width}x${inputBitmap.height} crop=$crop"
            )
            return SubjectMask(
                width = MODEL_SIZE,
                height = MODEL_SIZE,
                values = values,
                region = SubjectMaskRegion(
                    crop.left.toFloat() / inputBitmap.width,
                    crop.top.toFloat() / inputBitmap.height,
                    crop.right.toFloat() / inputBitmap.width,
                    crop.bottom.toFloat() / inputBitmap.height,
                ),
            )
        } finally {
            LargeDirectBuffer.free(outputBytes)
            LargeDirectBuffer.free(inputBytes)
            guide?.recycle()
        }
    }
}
