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
import java.nio.ByteOrder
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

/** Owns the bundled U2NetP interpreter on one thread for its complete lifetime. */
object SharedSubjectMaskEstimator {
    private const val TAG = "SharedSubjectMaskEstimator"
    private const val MODEL_ASSET = "u2netp/u2netp.tflite"
    private const val MODEL_SIZE = 320
    private const val CHANNEL_COUNT = 3
    private const val MIN_OUTPUT_RANGE = 1e-6f
    private val INPUT_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val INPUT_STD = floatArrayOf(0.229f, 0.224f, 0.225f)
    private val mutex = Mutex()
    private val estimatorDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, TAG).apply { isDaemon = true }
    }.asCoroutineDispatcher()

    // Access, including initialization and destruction, is confined to the dispatcher.
    private var interpreter: Interpreter? = null
    private var outputTensorIndex = 0
    private var outputWidth = MODEL_SIZE
    private var outputHeight = MODEL_SIZE

    /** Loads and validates the packaged segmentation model before the first camera frame. */
    suspend fun prewarm(context: Context) {
        withContext(estimatorDispatcher) {
            mutex.withLock {
                ensureActive()
                if (interpreter == null) {
                    try {
                        interpreter = createInterpreter(context.applicationContext)
                    } catch (error: Throwable) {
                        PLog.e("CinematicAI", "U²-NetP interpreter initialization failed", error)
                        throw error
                    }
                }
            }
        }
    }

    suspend fun estimateMask(context: Context, inputBitmap: Bitmap, depthMap: RelativeDepthMap): SubjectMask? {
        return try {
            withContext(estimatorDispatcher) {
                mutex.withLock {
                    ensureActive()
                    val resolved = interpreter ?: createInterpreter(context.applicationContext).also {
                        interpreter = it
                    }
                    ensureActive()
                    val planStartedAt = SystemClock.elapsedRealtime()
                    val plan = DepthSubjectCropPlanner.plan(depthMap, inputBitmap.width, inputBitmap.height)
                    PLog.d(TAG, "U2NetP depth crop: reason=${plan.reason} crop=${plan.crop} " +
                        "gain=${plan.linearGain} foreground=${plan.foregroundFraction} separation=${plan.separation} " +
                        "plan=${SystemClock.elapsedRealtime() - planStartedAt}ms")
                    var result = runInference(resolved, inputBitmap, plan.crop)
                    ensureActive()
                    if (result.touchesInteriorCropBoundary()) {
                        // The local prediction provides evidence that the proposed extent is
                        // incomplete. Re-estimate from the complete image; never clip or fill it.
                        PLog.d(TAG, "U2NetP crop rejected: foreground reaches crop boundary; evaluating full image")
                        result = runInference(resolved, inputBitmap,
                            DepthSubjectCropPlanner.Crop(0, 0, inputBitmap.width, inputBitmap.height))
                    }
                    ensureActive()
                    result
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            PLog.e("CinematicAI", "U²-NetP subject mask inference failed", error)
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

    private data class MaskOutputCandidate(
        val index: Int,
        val name: String,
        val width: Int,
        val height: Int,
        val shape: IntArray,
    )

    private fun createInterpreter(context: Context): Interpreter {
        val startedAt = SystemClock.elapsedRealtime()
        val model = context.assets.openFd(MODEL_ASSET).use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.declaredLength)
            }
        }
        val options = Interpreter.Options().apply {
            setNumThreads(4)
            setUseXNNPACK(true)
        }
        val created = Interpreter(model, options)
        try {
            check(created.inputTensorCount == 1) {
                "U2NetP expects one RGB input; actual input count=${created.inputTensorCount}"
            }
            val input = created.getInputTensor(0)
            val inputShape = input.shape()
            check(input.dataType() == DataType.FLOAT32 &&
                inputShape.contentEquals(intArrayOf(1, MODEL_SIZE, MODEL_SIZE, CHANNEL_COUNT))
            ) {
                "Unexpected U2NetP input: type=${input.dataType()} shape=${inputShape.contentToString()}"
            }

            // The pinned U2-NetP graph exposes the fused saliency mask (tensor 1959)
            // plus auxiliary side outputs. Requiring outputTensorCount == 1 rejects the
            // real upstream model. Prefer the named fused output; exported TFLite builds
            // also preserve it as output zero when tensor names are rewritten.
            val outputs = (0 until created.outputTensorCount).map { index ->
                val tensor = created.getOutputTensor(index)
                val shape = tensor.shape()
                val dimensions = resolveMaskDimensions(shape)
                val name = tensor.name()
                if (tensor.dataType() == DataType.FLOAT32 && dimensions != null) {
                    MaskOutputCandidate(
                        index = index,
                        name = name,
                        width = dimensions.first,
                        height = dimensions.second,
                        shape = shape,
                    )
                } else {
                    null
                }
            }.filterNotNull()

            val outputSummary = (0 until created.outputTensorCount).joinToString("; ") { index ->
                val tensor = created.getOutputTensor(index)
                "#$index ${tensor.name()} ${tensor.dataType()} ${tensor.shape().contentToString()}"
            }
            val selected = outputs.firstOrNull {
                it.name.contains("1959", ignoreCase = true)
            } ?: outputs.firstOrNull { it.index == 0 }
                ?: outputs.maxByOrNull { it.width.toLong() * it.height.toLong() }

            check(selected != null) {
                "No compatible single-channel FLOAT32 U2NetP mask output. Outputs=[$outputSummary]"
            }
            outputTensorIndex = selected.index
            outputWidth = selected.width
            outputHeight = selected.height

            val diagnostic = "U2-NetP tensors: input=${inputShape.contentToString()} " +
                "outputs=[$outputSummary] selected=#${selected.index} " +
                "${selected.name} ${selected.shape.contentToString()}"
            PLog.i("CinematicAI", diagnostic)
            PLog.d(TAG, diagnostic)
            PLog.d(TAG, "U2NetP ready: backend=CPU/XNNPACK threads=4 " +
                "mask=${outputWidth}x$outputHeight init=${SystemClock.elapsedRealtime() - startedAt}ms")
            return created
        } catch (error: Throwable) {
            runCatching { created.close() }
            throw error
        }
    }

    private fun resolveMaskDimensions(shape: IntArray): Pair<Int, Int>? {
        if (shape.any { it <= 0 }) return null
        return when {
            // NHWC [1, H, W, 1]
            shape.size == 4 && shape[0] == 1 && shape[3] == 1 &&
                shape[1] > 1 && shape[2] > 1 -> shape[2] to shape[1]
            // NCHW [1, 1, H, W]
            shape.size == 4 && shape[0] == 1 && shape[1] == 1 &&
                shape[2] > 1 && shape[3] > 1 -> shape[3] to shape[2]
            // Rank-three saliency mask [1, H, W]
            shape.size == 3 && shape[0] == 1 &&
                shape[1] > 1 && shape[2] > 1 -> shape[2] to shape[1]
            else -> null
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
            // Resize and color-convert in one draw; never allocate a full-size SDR copy.
            val resized = Bitmap.createBitmap(
                MODEL_SIZE, MODEL_SIZE, Bitmap.Config.ARGB_8888, false,
                ColorSpace.get(ColorSpace.Named.SRGB),
            )
            guide = resized
            Canvas(resized).drawBitmap(
                inputBitmap, Rect(crop.left, crop.top, crop.right, crop.bottom), Rect(0, 0, MODEL_SIZE, MODEL_SIZE),
                Paint(Paint.FILTER_BITMAP_FLAG),
            )
            val pixels = IntArray(MODEL_SIZE * MODEL_SIZE)
            resized.getPixels(pixels, 0, MODEL_SIZE, 0, 0, MODEL_SIZE, MODEL_SIZE)
            val pixelCount = MODEL_SIZE * MODEL_SIZE
            val inputBuffer = LargeDirectBuffer.allocate(
                pixelCount.toLong() * CHANNEL_COUNT * Float.SIZE_BYTES, "U2NetP input",
            ) ?: throw IllegalStateException("Unable to allocate U2NetP input buffer")
            inputBytes = inputBuffer
            inputBuffer.order(ByteOrder.nativeOrder())
            val outputTensor = model.getOutputTensor(outputTensorIndex)
            check(outputTensor.dataType() == DataType.FLOAT32) {
                "Selected U2NetP mask output is not FLOAT32: ${outputTensor.dataType()}"
            }
            val outputElementCount = outputWidth.toLong() * outputHeight.toLong()
            check(outputTensor.numBytes().toLong() == outputElementCount * Float.SIZE_BYTES) {
                "U2NetP selected output byte count mismatch: tensorBytes=${outputTensor.numBytes()} " +
                    "expected=${outputElementCount * Float.SIZE_BYTES}"
            }
            val outputBuffer = LargeDirectBuffer.allocate(
                outputTensor.numBytes().toLong(), "U2NetP output",
            ) ?: throw IllegalStateException("Unable to allocate U2NetP output buffer")
            outputBytes = outputBuffer
            outputBuffer.order(ByteOrder.nativeOrder())

            // This model's published preprocessing divides RGB values by the brightest
            // channel in the frame before ImageNet normalization (not by a fixed 255).
            val brightestValue = pixels.maxOf { pixel ->
                maxOf((pixel ushr 16) and 0xff, (pixel ushr 8) and 0xff, pixel and 0xff)
            }.coerceAtLeast(1).toFloat()
            val input = inputBuffer.asFloatBuffer()
            for (pixel in pixels) {
                input.put((((pixel ushr 16) and 0xff) / brightestValue - INPUT_MEAN[0]) / INPUT_STD[0])
                input.put((((pixel ushr 8) and 0xff) / brightestValue - INPUT_MEAN[1]) / INPUT_STD[1])
                input.put(((pixel and 0xff) / brightestValue - INPUT_MEAN[2]) / INPUT_STD[2])
            }
            inputBuffer.rewind()
            outputBuffer.rewind()
            val runStartedAt = SystemClock.elapsedRealtime()
            model.runForMultipleInputsOutputs(
                arrayOf(inputBuffer),
                mapOf(outputTensorIndex to outputBuffer),
            )
            val runFinishedAt = SystemClock.elapsedRealtime()
            outputBuffer.rewind()
            val output = outputBuffer.asFloatBuffer()
            val values = FloatArray(outputWidth * outputHeight)
            check(output.remaining() >= values.size) {
                "U2NetP output buffer is too small: remaining=${output.remaining()} required=${values.size}"
            }
            output.get(values)
            var minimum = Float.POSITIVE_INFINITY
            var maximum = Float.NEGATIVE_INFINITY
            for ((index, value) in values.withIndex()) {
                check(value.isFinite() && value in 0f..1f) {
                    "Invalid U2NetP sigmoid output at $index: $value"
                }
                minimum = minOf(minimum, value)
                maximum = maxOf(maximum, value)
            }
            val range = maximum - minimum
            PLog.d(TAG, "U2NetP inference: backend=CPU/XNNPACK " +
                "run=${runFinishedAt - runStartedAt}ms " +
                "total=${SystemClock.elapsedRealtime() - startedAt}ms " +
                "rawMin=$minimum rawMax=$maximum inputScale=255 " +
                "source=${inputBitmap.width}x${inputBitmap.height} crop=$crop config=${inputBitmap.config}")
            check(range > MIN_OUTPUT_RANGE) { "U2NetP output has no usable dynamic range: $range" }
            // U2-NetP already returns sigmoid confidence in [0, 1]. Keep its calibrated
            // values; per-frame min/max stretching amplifies background noise and causes
            // mask boundaries to jump as scene exposure or subject size changes.
            return SubjectMask(MODEL_SIZE, MODEL_SIZE, values, SubjectMaskRegion(
                crop.left.toFloat() / inputBitmap.width, crop.top.toFloat() / inputBitmap.height,
                crop.right.toFloat() / inputBitmap.width, crop.bottom.toFloat() / inputBitmap.height,
            ))
        } finally {
            LargeDirectBuffer.free(outputBytes)
            LargeDirectBuffer.free(inputBytes)
            guide?.recycle()
        }
    }
}
