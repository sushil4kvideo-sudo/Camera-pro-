package com.hinnka.mycamera.awb

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Native CPU inference for SamsungLabs Time-Aware AWB (ICCV 2025).
 *
 * The original PyTorch checkpoint is exported into a flat, ordered float32 asset by
 * tools/export_time_aware_awb.py. This keeps the Android runtime small and avoids
 * shipping the Python/PyTorch runtime in the APK.
 *
 * Upstream: https://github.com/SamsungLabs/time-aware-awb
 * Copyright (c) 2025 Samsung Electronics Co., Ltd.
 * Licensed CC BY-NC-SA 4.0. This integration is experimental and retains attribution.
 */
internal class TimeAwareAwbModel(context: Context) {
    private val weights: FloatArray = context.assets.open(MODEL_ASSET).use { stream ->
        val bytes = stream.readBytes()
        require(bytes.size % Float.SIZE_BYTES == 0) { "Invalid Time-Aware AWB weights asset" }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        FloatArray(bytes.size / Float.SIZE_BYTES) { buffer.float }
    }

    private var weightsOffset = 0

    private val conv1W = take(8 * 4 * 3 * 3)
    private val conv1B = take(8)
    private val conv2W = take(8 * 8 * 3 * 3)
    private val conv2B = take(8)
    private val conv3W = take(16 * 8 * 3 * 3)
    private val conv3B = take(16)
    private val histFcW = take(16 * 16)
    private val histFcB = take(16)
    private val featureW = take(16 * CAPTURE_FEATURES)
    private val featureB = take(16)
    private val fc1W = take(32 * 32)
    private val fc1B = take(32)
    private val bnGamma = take(32)
    private val bnBeta = take(32)
    private val bnMean = take(32)
    private val bnVariance = take(32)
    private val fc2W = take(16 * 32)
    private val fc2B = take(16)
    private val fc3W = take(32 * 16)
    private val fc3B = take(32)
    private val fc4W = take(2 * 32)
    private val fc4B = take(2)

    init {
        require(weightsOffset == weights.size) {
            "Time-Aware AWB weight count mismatch: consumed $weightsOffset of ${weights.size}"
        }
    }

    private fun take(count: Int): FloatArray {
        require(weightsOffset + count <= weights.size) { "Truncated Time-Aware AWB model" }
        return weights.copyOfRange(weightsOffset, weightsOffset + count).also {
            weightsOffset += count
        }
    }

    /** hist is channel-first [4, 48, 48]; captureData is the normalized 15-value vector. */
    fun infer(hist: FloatArray, captureData: FloatArray): FloatArray? {
        if (hist.size != HIST_CHANNELS * HIST_SIZE * HIST_SIZE ||
            captureData.size != CAPTURE_FEATURES
        ) return null

        return runCatching {
            var x = conv2d(hist, 4, 8, conv1W, conv1B)
            eluInPlace(x)
            x = conv2d(x, 8, 8, conv2W, conv2B)
            eluInPlace(x)
            x = conv2d(x, 8, 16, conv3W, conv3B)
            eluInPlace(x)

            val pooled = FloatArray(16)
            val area = (HIST_SIZE * HIST_SIZE).toFloat()
            for (channel in 0 until 16) {
                var sum = 0f
                val offset = channel * HIST_SIZE * HIST_SIZE
                for (i in 0 until HIST_SIZE * HIST_SIZE) sum += x[offset + i]
                pooled[channel] = sum / area
            }

            val histLatent = dense(pooled, histFcW, histFcB, 16, 16)
            val captureLatent = dense(captureData, featureW, featureB, 16, CAPTURE_FEATURES)
            val combined = FloatArray(32)
            histLatent.copyInto(combined, 0)
            captureLatent.copyInto(combined, 16)

            var hidden = dense(combined, fc1W, fc1B, 32, 32)
            for (i in hidden.indices) {
                val normalized = (hidden[i] - bnMean[i]) / sqrt(bnVariance[i] + BN_EPSILON)
                hidden[i] = normalized * bnGamma[i] + bnBeta[i]
            }
            eluInPlace(hidden)
            hidden = dense(hidden, fc2W, fc2B, 16, 32)
            eluInPlace(hidden)
            hidden = dense(hidden, fc3W, fc3B, 32, 16)
            eluInPlace(hidden)
            val chromaticity = dense(hidden, fc4W, fc4B, 2, 32)

            val redOverGreen = chromaticity[0].coerceIn(0.2f, 5f)
            val blueOverGreen = chromaticity[1].coerceIn(0.2f, 5f)
            val norm = sqrt(redOverGreen * redOverGreen + 1f + blueOverGreen * blueOverGreen)
            floatArrayOf(redOverGreen / norm, 1f / norm, blueOverGreen / norm)
                .takeIf { it.all(Float::isFinite) }
        }.getOrNull()
    }

    private fun conv2d(
        input: FloatArray,
        inputChannels: Int,
        outputChannels: Int,
        kernel: FloatArray,
        bias: FloatArray,
    ): FloatArray {
        val output = FloatArray(outputChannels * HIST_SIZE * HIST_SIZE)
        for (oc in 0 until outputChannels) {
            val outputBase = oc * HIST_SIZE * HIST_SIZE
            val kernelOutputBase = oc * inputChannels * 9
            for (y in 0 until HIST_SIZE) {
                for (x in 0 until HIST_SIZE) {
                    var sum = bias[oc]
                    for (ic in 0 until inputChannels) {
                        val inputBase = ic * HIST_SIZE * HIST_SIZE
                        val kernelBase = kernelOutputBase + ic * 9
                        for (ky in -1..1) {
                            val iy = y + ky
                            if (iy !in 0 until HIST_SIZE) continue
                            val row = inputBase + iy * HIST_SIZE
                            val kr = kernelBase + (ky + 1) * 3
                            for (kx in -1..1) {
                                val ix = x + kx
                                if (ix in 0 until HIST_SIZE) {
                                    sum += input[row + ix] * kernel[kr + kx + 1]
                                }
                            }
                        }
                    }
                    output[outputBase + y * HIST_SIZE + x] = sum
                }
            }
        }
        return output
    }

    private fun dense(input: FloatArray, weights: FloatArray, bias: FloatArray, out: Int, inside: Int): FloatArray {
        val result = FloatArray(out)
        for (o in 0 until out) {
            var sum = bias[o]
            val base = o * inside
            for (i in 0 until inside) sum += weights[base + i] * input[i]
            result[o] = sum
        }
        return result
    }

    private fun eluInPlace(values: FloatArray) {
        for (i in values.indices) {
            val value = values[i]
            if (value < 0f) values[i] = exp(value.toDouble()).toFloat() - 1f
        }
    }

    companion object {
        const val MODEL_ASSET = "time_aware_awb.bin"
        const val HIST_SIZE = 48
        const val HIST_CHANNELS = 4
        const val CAPTURE_FEATURES = 15
        private const val BN_EPSILON = 1e-5f
    }
}
