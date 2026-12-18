package com.hinnka.mycamera.lut

import java.util.ArrayDeque

/**
 * Low-overhead live metrics shared by the encoder GL thread, codec drain thread and debug UI.
 * GPU timings are available only when GL_EXT_disjoint_timer_query is really supported.
 * Encoder FPS is calculated from timestamps of emitted MediaCodec video output buffers.
 */
internal object CinematicPerformanceMonitor {
    data class Snapshot(
        val gpuTimerAvailable: Boolean,
        val gpuRenderAverageMs: Float?,
        val gpuRenderP95Ms: Float?,
        val eglSwapAverageMs: Float?,
        val encoderOutputFps: Float,
    )

    private const val MAX_SAMPLES = 60
    private val lock = Any()
    private val gpuSamplesNs = ArrayDeque<Long>()
    private val swapSamplesNs = ArrayDeque<Long>()

    private var gpuTimerAvailable = false
    private var encoderWindowStartPtsUs = Long.MIN_VALUE
    private var lastEncoderPtsUs = Long.MIN_VALUE
    private var encoderWindowFrames = 0
    private var encoderOutputFps = 0f

    fun resetRecording() = synchronized(lock) {
        gpuSamplesNs.clear()
        swapSamplesNs.clear()
        encoderWindowStartPtsUs = Long.MIN_VALUE
        lastEncoderPtsUs = Long.MIN_VALUE
        encoderWindowFrames = 0
        encoderOutputFps = 0f
        gpuTimerAvailable = false
    }

    fun setGpuTimerAvailable(available: Boolean) = synchronized(lock) {
        gpuTimerAvailable = available
    }

    fun recordGpuRenderTime(elapsedNs: Long) = synchronized(lock) {
        if (elapsedNs <= 0L) return@synchronized
        gpuSamplesNs.addLast(elapsedNs)
        while (gpuSamplesNs.size > MAX_SAMPLES) gpuSamplesNs.removeFirst()
    }

    fun recordEglSwapTime(elapsedNs: Long) = synchronized(lock) {
        if (elapsedNs <= 0L) return@synchronized
        swapSamplesNs.addLast(elapsedNs)
        while (swapSamplesNs.size > MAX_SAMPLES) swapSamplesNs.removeFirst()
    }

    fun recordEncoderOutputFrame(presentationTimeUs: Long) = synchronized(lock) {
        if (presentationTimeUs <= 0L) return@synchronized
        if (lastEncoderPtsUs != Long.MIN_VALUE && presentationTimeUs <= lastEncoderPtsUs) {
            if (presentationTimeUs < lastEncoderPtsUs) {
                encoderWindowStartPtsUs = presentationTimeUs
                encoderWindowFrames = 1
            }
            lastEncoderPtsUs = presentationTimeUs
            return@synchronized
        }
        lastEncoderPtsUs = presentationTimeUs
        if (encoderWindowStartPtsUs == Long.MIN_VALUE) {
            encoderWindowStartPtsUs = presentationTimeUs
            encoderWindowFrames = 1
            return@synchronized
        }
        encoderWindowFrames += 1
        val elapsedUs = presentationTimeUs - encoderWindowStartPtsUs
        if (elapsedUs >= 1_000_000L) {
            encoderOutputFps = (encoderWindowFrames - 1).coerceAtLeast(0) *
                1_000_000f / elapsedUs.toFloat()
            encoderWindowStartPtsUs = presentationTimeUs
            encoderWindowFrames = 1
        }
    }

    fun snapshot(): Snapshot = synchronized(lock) {
        val gpu = gpuSamplesNs.toList()
        val swaps = swapSamplesNs.toList()
        Snapshot(
            gpuTimerAvailable = gpuTimerAvailable,
            gpuRenderAverageMs = gpu.takeIf { it.isNotEmpty() }
                ?.average()?.toFloat()?.div(1_000_000f),
            gpuRenderP95Ms = gpu.takeIf { it.isNotEmpty() }?.let {
                val sorted = it.sorted()
                sorted[((sorted.size - 1) * 0.95f).toInt().coerceIn(0, sorted.lastIndex)]
                    .toFloat() / 1_000_000f
            },
            eglSwapAverageMs = swaps.takeIf { it.isNotEmpty() }
                ?.average()?.toFloat()?.div(1_000_000f),
            encoderOutputFps = encoderOutputFps,
        )
    }
}
