package com.hinnka.mycamera.awb

import android.graphics.Bitmap
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class TimeAwareAwbCaptureData(
    val iso: Int,
    val exposureTimeNs: Long,
    val flashFired: Boolean,
    val latitude: Double?,
    val longitude: Double?,
)

internal data class TimeAwareAwbEstimate(
    val illuminantRgb: FloatArray,
    val confidence: Float,
)

/**
 * SamsungLabs Time-Aware AWB feature construction and temporally-smoothed inference.
 *
 * Upstream training/demo inputs are linear, camera-RAW RGB statistics. Camera-pro supplies
 * an un-LUTed ISP preview, so this path linearizes the preview as a conservative approximation.
 * The published S24 Ultra weights are not sensor-calibrated for other phones; correction strength
 * is deliberately capped and the Camera2 native AWB path remains the fallback.
 */
internal class TimeAwareAwbProcessor {
    private val model: TimeAwareAwbModel? = null // Set by create(context) below.
    private var loadedModel: TimeAwareAwbModel? = null
    private var smoothedIlluminant: FloatArray? = null
    private var lastInferenceMs = 0L

    constructor(context: android.content.Context) {
        loadedModel = runCatching { TimeAwareAwbModel(context.applicationContext) }.getOrNull()
    }

    @Synchronized
    fun process(
        bitmap: Bitmap,
        capture: TimeAwareAwbCaptureData,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): TimeAwareAwbEstimate? {
        val activeModel = loadedModel ?: return null
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastInferenceMs < MIN_INFERENCE_INTERVAL_MS) return null
        lastInferenceMs = nowMs

        return runCatching {
            val histogram = buildHistogram(bitmap) ?: return null
            val features = buildCaptureFeatures(capture, now)
            val raw = activeModel.infer(histogram.first, features) ?: return null
            val smoothed = smooth(raw)
            TimeAwareAwbEstimate(smoothed, histogram.second)
        }.getOrNull()
    }

    @Synchronized
    fun reset() {
        smoothedIlluminant = null
        lastInferenceMs = 0L
    }

    private fun smooth(next: FloatArray): FloatArray {
        val previous = smoothedIlluminant
        val alpha = if (previous == null) 1f else SCENE_ADAPTATION_ALPHA
        val output = if (previous == null) {
            next.copyOf()
        } else {
            FloatArray(3) { index -> previous[index] * (1f - alpha) + next[index] * alpha }
        }
        val norm = sqrt(output.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-6f)
        for (i in output.indices) output[i] /= norm
        smoothedIlluminant = output
        return output.copyOf()
    }

    private fun buildHistogram(bitmap: Bitmap): Pair<FloatArray, Float>? {
        if (bitmap.isRecycled || bitmap.width < 16 || bitmap.height < 16) return null
        val targetWidth: Int
        val targetHeight: Int
        val scale = min(1f, MAX_SAMPLE_LONG_EDGE.toFloat() / max(bitmap.width, bitmap.height))
        targetWidth = max(24, (bitmap.width * scale).toInt())
        targetHeight = max(24, (bitmap.height * scale).toInt())
        val sample = if (targetWidth == bitmap.width && targetHeight == bitmap.height) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
        }
        try {
            val width = sample.width
            val height = sample.height
            val pixels = IntArray(width * height)
            sample.getPixels(pixels, 0, width, 0, 0, width, height)
            val linear = FloatArray(pixels.size * 3)
            var clipped = 0
            for (i in pixels.indices) {
                val pixel = pixels[i]
                val r8 = pixel ushr 16 and 0xff
                val g8 = pixel ushr 8 and 0xff
                val b8 = pixel and 0xff
                if (r8 >= 250 || g8 >= 250 || b8 >= 250) clipped++
                linear[i * 3] = SRGB_TO_LINEAR[r8]
                linear[i * 3 + 1] = SRGB_TO_LINEAR[g8]
                linear[i * 3 + 2] = SRGB_TO_LINEAR[b8]
            }

            val mainHistogram = FloatArray(HIST_SIZE * HIST_SIZE)
            val edgeHistogram = FloatArray(HIST_SIZE * HIST_SIZE)
            var accepted = 0
            for (y in 1 until height - 1) {
                for (x in 1 until width - 1) {
                    val index = y * width + x
                    val base = index * 3
                    val red = linear[base]
                    val green = linear[base + 1]
                    val blue = linear[base + 2]
                    if (green < MIN_GREEN) continue
                    val u = red / green
                    val v = blue / green
                    val mainBin = histogramBin(u, v) ?: continue
                    val brightness = sqrt(red * red + green * green + blue * blue)
                    mainHistogram[mainBin] += brightness
                    accepted++

                    var edgeR = 0f
                    var edgeG = 0f
                    var edgeB = 0f
                    for (dy in -1..1) {
                        for (dx in -1..1) {
                            if (dx == 0 && dy == 0) continue
                            val neighbor = ((y + dy) * width + (x + dx)) * 3
                            edgeR += abs(red - linear[neighbor])
                            edgeG += abs(green - linear[neighbor + 1])
                            edgeB += abs(blue - linear[neighbor + 2])
                        }
                    }
                    edgeR /= 8f
                    edgeG /= 8f
                    edgeB /= 8f
                    val edgeGreen = max(edgeG, MIN_GREEN)
                    histogramBin(edgeR / edgeGreen, edgeB / edgeGreen)?.let { edgeBin ->
                        edgeHistogram[edgeBin] += brightness
                    }
                }
            }
            if (accepted < MIN_VALID_PIXELS) return null

            val mainTotal = mainHistogram.sum().coerceAtLeast(1e-8f)
            val edgeTotal = edgeHistogram.sum().coerceAtLeast(1e-8f)
            val input = FloatArray(4 * HIST_SIZE * HIST_SIZE)
            val planeSize = HIST_SIZE * HIST_SIZE
            for (i in 0 until planeSize) {
                val x = i / HIST_SIZE
                val y = i % HIST_SIZE
                input[i] = sqrt(mainHistogram[i] / mainTotal)
                input[planeSize + i] = x.toFloat() / HIST_SIZE
                input[2 * planeSize + i] = y.toFloat() / HIST_SIZE
                input[3 * planeSize + i] = sqrt(edgeHistogram[i] / edgeTotal)
            }

            val clippedRatio = clipped.toFloat() / pixels.size.coerceAtLeast(1)
            val coverage = (accepted / 2500f).coerceIn(0.2f, 1f)
            val clippingQuality = (1f - clippedRatio * 1.5f).coerceIn(0.15f, 1f)
            // The published network does not emit confidence; this is a conservative input-quality gate.
            val confidence = (coverage * clippingQuality * 0.65f).coerceIn(0.15f, 0.65f)
            input to confidence
        } finally {
            if (sample !== bitmap && !sample.isRecycled) sample.recycle()
        }
    }

    private fun histogramBin(redOverGreen: Float, blueOverGreen: Float): Int? {
        if (!redOverGreen.isFinite() || !blueOverGreen.isFinite()) return null
        val x = ((redOverGreen - HIST_U_MIN) / (HIST_U_MAX - HIST_U_MIN) * HIST_SIZE).toInt()
        val y = ((blueOverGreen - HIST_V_MIN) / (HIST_V_MAX - HIST_V_MIN) * HIST_SIZE).toInt()
        if (x !in 0 until HIST_SIZE || y !in 0 until HIST_SIZE) return null
        return x * HIST_SIZE + y
    }

    private fun buildCaptureFeatures(capture: TimeAwareAwbCaptureData, now: ZonedDateTime): FloatArray {
        val iso = capture.iso.coerceAtLeast(1).toFloat()
        val exposureSeconds = (capture.exposureTimeNs.coerceAtLeast(1L) / 1_000_000_000.0).coerceAtLeast(1e-6)
        val reciprocalShutter = (1.0 / exposureSeconds).toFloat().coerceAtLeast(1f)
        val locationLatitude = capture.latitude?.takeIf { it.isFinite() && it in -90.0..90.0 } ?: FALLBACK_LATITUDE
        val locationLongitude = capture.longitude?.takeIf { it.isFinite() && it in -180.0..180.0 } ?: FALLBACK_LONGITUDE
        val sun = solarEvents(now, locationLatitude, locationLongitude)
        val events = listOf(sun.sunrise, sun.sunset, sun.dusk, sun.dawn, sun.noon, sun.midnight)
        val probabilities = events.map { event ->
            val seconds = abs(Duration.between(now.toInstant(), event).seconds.toDouble())
            (1.0 - seconds / SECONDS_PER_DAY).coerceIn(0.0, 1.0)
        }
        val isBefore = events.map { if (it.isAfter(now.toInstant())) 1.0 else 0.0 }
        val raw = FloatArray(15)
        raw[0] = if (capture.flashFired) 1f else 0f
        raw[1] = ln(iso.toDouble()).toFloat()
        raw[2] = ln(reciprocalShutter.toDouble().coerceAtLeast(1.0)).toFloat()
        for (i in 0 until 6) raw[3 + i] = sqrt(probabilities[i]).toFloat()
        for (i in 0 until 6) raw[9 + i] = isBefore[i].toFloat()

        for (i in raw.indices) {
            raw[i] = ((raw[i] - FEATURE_MIN[i]) / (FEATURE_MAX[i] - FEATURE_MIN[i] + 1e-7f))
                .coerceIn(-0.25f, 1.25f)
        }
        return raw
    }

    private data class SolarEvents(
        val sunrise: Instant,
        val sunset: Instant,
        val dawn: Instant,
        val dusk: Instant,
        val noon: Instant,
        val midnight: Instant,
    )

    private fun solarEvents(now: ZonedDateTime, latitude: Double, longitude: Double): SolarEvents {
        val date = now.toLocalDate()
        val zone = now.zone
        val sunrise = solarEvent(date, latitude, longitude, 90.833, true, zone)
            ?: date.atTime(6, 0).atZone(zone).toInstant()
        val sunset = solarEvent(date, latitude, longitude, 90.833, false, zone)
            ?: date.atTime(18, 0).atZone(zone).toInstant()
        val dawn = solarEvent(date, latitude, longitude, 96.0, true, zone)
            ?: sunrise.minusSeconds(30 * 60L)
        val dusk = solarEvent(date, latitude, longitude, 96.0, false, zone)
            ?: sunset.plusSeconds(30 * 60L)
        val noon = sunrise.plusMillis(Duration.between(sunrise, sunset).toMillis() / 2L)
        val midnight = date.atTime(23, 59, 59).atZone(zone).toInstant()
        return SolarEvents(sunrise, sunset, dawn, dusk, noon, midnight)
    }

    /** NOAA-style sunrise/sunset approximation, returning null for polar no-event days. */
    private fun solarEvent(
        date: LocalDate,
        latitude: Double,
        longitude: Double,
        zenith: Double,
        sunrise: Boolean,
        zone: ZoneId,
    ): Instant? {
        val day = date.dayOfYear.toDouble()
        val longitudeHour = longitude / 15.0
        val t = day + ((if (sunrise) 6.0 else 18.0) - longitudeHour) / 24.0
        val meanAnomaly = 0.9856 * t - 3.289
        val trueLongitude = normalizeDegrees(
            meanAnomaly + 1.916 * sin(Math.toRadians(meanAnomaly)) +
                0.020 * sin(2.0 * Math.toRadians(meanAnomaly)) + 282.634
        )
        var rightAscension = Math.toDegrees(atan(0.91764 * kotlin.math.tan(Math.toRadians(trueLongitude))))
        rightAscension = normalizeDegrees(rightAscension)
        rightAscension += floor(trueLongitude / 90.0) * 90.0 - floor(rightAscension / 90.0) * 90.0
        rightAscension /= 15.0
        val sinDeclination = 0.39782 * sin(Math.toRadians(trueLongitude))
        val cosDeclination = cos(asin(sinDeclination))
        val latitudeRadians = Math.toRadians(latitude)
        val cosHourAngle = (
            cos(Math.toRadians(zenith)) - sinDeclination * sin(latitudeRadians)
            ) / (cosDeclination * cos(latitudeRadians))
        if (!cosHourAngle.isFinite() || cosHourAngle > 1.0 || cosHourAngle < -1.0) return null
        val hourAngle = if (sunrise) 360.0 - Math.toDegrees(acos(cosHourAngle)) else
            Math.toDegrees(acos(cosHourAngle))
        val localMeanTime = hourAngle / 15.0 + rightAscension - 0.06571 * t - 6.622
        val utcHour = ((localMeanTime - longitudeHour) % 24.0 + 24.0) % 24.0
        val utcSeconds = (utcHour * 3600.0).toLong()
        val utcStart = date.atStartOfDay(ZoneId.of("UTC")).toInstant()
        // Apply the event's local date's UTC instant; date boundaries are normalized below.
        return utcStart.plusSeconds(utcSeconds)
            .let { instant ->
                val local = instant.atZone(zone)
                if (local.toLocalDate().isBefore(date)) instant.plusSeconds(86_400L)
                else if (local.toLocalDate().isAfter(date)) instant.minusSeconds(86_400L)
                else instant
            }
    }

    private fun normalizeDegrees(value: Double): Double = ((value % 360.0) + 360.0) % 360.0

    companion object {
        private const val MIN_INFERENCE_INTERVAL_MS = 900L
        private const val SCENE_ADAPTATION_ALPHA = 0.22f
        private const val MAX_SAMPLE_LONG_EDGE = 384
        private const val HIST_SIZE = 48
        private const val MIN_GREEN = 0.002f
        private const val MIN_VALID_PIXELS = 300
        private const val SECONDS_PER_DAY = 86_400.0
        private const val HIST_U_MIN = 0.3372347950935364f
        private const val HIST_V_MIN = 0.23453082889318466f
        private const val HIST_U_MAX = 1.1473755836486816f
        private const val HIST_V_MAX = 0.9018732309341431f
        private const val FALLBACK_LATITUDE = 43.641903
        private const val FALLBACK_LONGITUDE = -79.386707

        private val FEATURE_MIN = floatArrayOf(
            0.0f, 2.4849066734f, 2.30258512497f,
            0.61117404699f, 0.59759765863f, 0.57837402821f,
            0.59376436472f, 0.74187731743f, 0.23181550205f,
            0f, 0f, 0f, 0f, 0f, 1f
        )
        private val FEATURE_MAX = floatArrayOf(
            1f, 8.0709056854f, 7.6324009895f,
            0.99995690584f, 0.99998688698f, 0.99995446205f,
            0.99998933077f, 0.9997279644f, 0.9754331708f,
            1f, 1f, 1f, 1f, 1f, 1f
        )
        private val SRGB_TO_LINEAR = FloatArray(256) { index ->
            val value = index / 255f
            if (value <= 0.04045f) value / 12.92f
            else kotlin.math.pow((value + 0.055f) / 1.055f, 2.4f)
        }
    }
}
