package com.hinnka.mycamera.ml

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Motion-compensated confidence-mask stabilizer. A sparse block-matching field warps the previous
 * mask into the current guide frame before temporal smoothing, reducing silhouette trails.
 */
class TemporalSubjectMaskFilter {
    data class MotionGuide(val width: Int, val height: Int, val luminance: FloatArray) {
        init {
            require(width > 0 && height > 0 && luminance.size == width * height)
        }
    }

    private data class MotionField(
        val columns: Int,
        val rows: Int,
        val dx: FloatArray,
        val dy: FloatArray,
        val confidence: FloatArray,
    )

    private data class MotionVector(val dx: Float, val dy: Float, val confidence: Float)

    private var previous: SubjectMask? = null
    private var previousLuma: FloatArray? = null
    private var previousLumaWidth = 0
    private var previousLumaHeight = 0

    fun reset() {
        previous = null
        previousLuma = null
        previousLumaWidth = 0
        previousLumaHeight = 0
    }

    /** Compatibility path for callers that do not provide a motion guide. */
    fun update(current: SubjectMask): SubjectMask = update(current, FloatArray(0), 0, 0)

    fun update(
        current: SubjectMask,
        currentLuma: FloatArray,
        lumaWidth: Int,
        lumaHeight: Int,
    ): SubjectMask {
        require(
            (lumaWidth == 0 && lumaHeight == 0 && currentLuma.isEmpty()) ||
                (lumaWidth > 0 && lumaHeight > 0 &&
                    currentLuma.size.toLong() == lumaWidth.toLong() * lumaHeight.toLong()),
        ) { "Motion guide dimensions do not match its luminance buffer" }

        val priorMask = previous
        val priorLuma = previousLuma
        val canTrackMotion = priorMask != null &&
            priorLuma != null &&
            priorMask.width == current.width &&
            priorMask.height == current.height &&
            priorMask.region == current.region &&
            lumaWidth > 0 &&
            lumaHeight > 0 &&
            previousLumaWidth == lumaWidth &&
            previousLumaHeight == lumaHeight &&
            priorLuma.size == currentLuma.size

        if (priorMask == null || priorMask.width != current.width ||
            priorMask.height != current.height || priorMask.region != current.region
        ) {
            return remember(current, currentLuma, lumaWidth, lumaHeight)
        }

        val field = if (canTrackMotion) {
            estimateBackwardMotion(requireNotNull(priorLuma), currentLuma, lumaWidth, lumaHeight)
        } else {
            null
        }
        val output = FloatArray(current.values.size)
        for (y in 0 until current.height) {
            val localV = (y + 0.5f) / current.height
            val globalV = current.region.top + localV * current.region.height
            for (x in 0 until current.width) {
                val index = y * current.width + x
                val localU = (x + 0.5f) / current.width
                val globalU = current.region.left + localU * current.region.width
                val flow = if (field != null) {
                    sampleMotion(field, globalU, globalV)
                } else {
                    MotionVector(0f, 0f, 0f)
                }
                // The vector maps a current pixel back to its location in the previous frame.
                val oldU = (globalU + flow.dx / lumaWidth.coerceAtLeast(1)).coerceIn(0f, 1f)
                val oldV = (globalV + flow.dy / lumaHeight.coerceAtLeast(1)).coerceIn(0f, 1f)
                val oldValue = priorMask.sample(oldU, oldV)
                val newValue = current.values[index]
                val response = when {
                    flow.confidence < 0.15f -> 0.78f
                    abs(newValue - oldValue) > 0.16f -> 0.86f
                    else -> 0.42f
                }
                output[index] = (oldValue + (newValue - oldValue) * response).coerceIn(0f, 1f)
            }
        }
        return remember(
            SubjectMask(current.width, current.height, output, current.region),
            currentLuma,
            lumaWidth,
            lumaHeight,
        )
    }

    private fun remember(
        mask: SubjectMask,
        luma: FloatArray,
        width: Int,
        height: Int,
    ): SubjectMask {
        val copy = mask.copy(values = mask.values.copyOf())
        previous = copy
        previousLuma = if (width > 0 && height > 0 && luma.size.toLong() == width.toLong() * height) {
            luma.copyOf()
        } else {
            null
        }
        previousLumaWidth = width
        previousLumaHeight = height
        return copy
    }

    private fun estimateBackwardMotion(
        previousLuma: FloatArray,
        currentLuma: FloatArray,
        width: Int,
        height: Int,
    ): MotionField? {
        if (width < 16 || height < 16) return null
        val columns = min(GRID_COLUMNS, max(2, (width - 1) / 12))
        val rows = min(GRID_ROWS, max(2, (height - 1) / 12))
        val dx = FloatArray(columns * rows)
        val dy = FloatArray(columns * rows)
        val confidence = FloatArray(columns * rows)
        val search = min(SEARCH_RADIUS, max(2, min(width, height) / 12))

        for (row in 0 until rows) {
            val cy = PATCH_RADIUS + row * (height - PATCH_RADIUS * 2 - 1) / (rows - 1)
            for (column in 0 until columns) {
                val cx = PATCH_RADIUS + column * (width - PATCH_RADIUS * 2 - 1) / (columns - 1)
                val index = row * columns + column
                var bestCost = Float.POSITIVE_INFINITY
                var bestDx = 0
                var bestDy = 0
                for (offsetY in -search..search) {
                    val oldY = cy + offsetY
                    if (oldY - PATCH_RADIUS < 0 || oldY + PATCH_RADIUS >= height) continue
                    for (offsetX in -search..search) {
                        val oldX = cx + offsetX
                        if (oldX - PATCH_RADIUS < 0 || oldX + PATCH_RADIUS >= width) continue
                        val cost = patchCost(
                            previousLuma, currentLuma, width, cx, cy, oldX, oldY,
                        ) + (offsetX * offsetX + offsetY * offsetY) * MOTION_TIE_BREAK
                        if (cost < bestCost) {
                            bestCost = cost
                            bestDx = offsetX
                            bestDy = offsetY
                        }
                    }
                }
                if (bestCost <= MAX_NORMALIZED_PATCH_ERROR) {
                    dx[index] = bestDx.toFloat()
                    dy[index] = bestDy.toFloat()
                    confidence[index] = (1f - bestCost / MAX_NORMALIZED_PATCH_ERROR).coerceIn(0f, 1f)
                }
            }
        }
        return MotionField(columns, rows, dx, dy, confidence)
    }

    /** Mean-normalized SAD is less sensitive to global exposure changes than raw SAD. */
    private fun patchCost(
        previous: FloatArray,
        current: FloatArray,
        width: Int,
        currentX: Int,
        currentY: Int,
        previousX: Int,
        previousY: Int,
    ): Float {
        var currentMean = 0f
        var previousMean = 0f
        var count = 0
        for (py in -PATCH_RADIUS..PATCH_RADIUS) {
            for (px in -PATCH_RADIUS..PATCH_RADIUS) {
                currentMean += current[(currentY + py) * width + currentX + px]
                previousMean += previous[(previousY + py) * width + previousX + px]
                count++
            }
        }
        currentMean /= count
        previousMean /= count
        var cost = 0f
        for (py in -PATCH_RADIUS..PATCH_RADIUS) {
            for (px in -PATCH_RADIUS..PATCH_RADIUS) {
                val now = current[(currentY + py) * width + currentX + px] - currentMean
                val old = previous[(previousY + py) * width + previousX + px] - previousMean
                cost += abs(now - old)
            }
        }
        return cost / count
    }

    private fun sampleMotion(field: MotionField, u: Float, v: Float): MotionVector {
        val x = u.coerceIn(0f, 1f) * (field.columns - 1)
        val y = v.coerceIn(0f, 1f) * (field.rows - 1)
        val x0 = x.toInt().coerceIn(0, field.columns - 1)
        val y0 = y.toInt().coerceIn(0, field.rows - 1)
        val x1 = min(field.columns - 1, x0 + 1)
        val y1 = min(field.rows - 1, y0 + 1)
        val fx = x - x0
        val fy = y - y0
        fun interpolate(values: FloatArray): Float {
            val top = values[y0 * field.columns + x0] +
                (values[y0 * field.columns + x1] - values[y0 * field.columns + x0]) * fx
            val bottom = values[y1 * field.columns + x0] +
                (values[y1 * field.columns + x1] - values[y1 * field.columns + x0]) * fx
            return top + (bottom - top) * fy
        }
        return MotionVector(interpolate(field.dx), interpolate(field.dy), interpolate(field.confidence))
    }

    companion object {
        private const val GRID_COLUMNS = 9
        private const val GRID_ROWS = 7
        private const val PATCH_RADIUS = 2
        private const val SEARCH_RADIUS = 6
        private const val MOTION_TIE_BREAK = 0.0005f
        private const val MAX_NORMALIZED_PATCH_ERROR = 0.22f

        /** Create a compact luma-only guide; the original camera bitmap stays untouched. */
        fun createMotionGuide(bitmap: Bitmap, maximumEdge: Int = 160): MotionGuide {
            val scale = minOf(
                1f,
                maximumEdge.coerceAtLeast(32).toFloat() / max(bitmap.width, bitmap.height).coerceAtLeast(1),
            )
            val width = max(1, (bitmap.width * scale).roundToInt())
            val height = max(1, (bitmap.height * scale).roundToInt())
            val scaled = if (width == bitmap.width && height == bitmap.height) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, width, height, true)
            }
            try {
                val pixels = IntArray(width * height)
                scaled.getPixels(pixels, 0, width, 0, 0, width, height)
                val luma = FloatArray(pixels.size)
                for (index in pixels.indices) {
                    val pixel = pixels[index]
                    val red = (pixel ushr 16) and 0xff
                    val green = (pixel ushr 8) and 0xff
                    val blue = pixel and 0xff
                    luma[index] = (0.2126f * red + 0.7152f * green + 0.0722f * blue) / 255f
                }
                return MotionGuide(width, height, luma)
            } finally {
                if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
            }
        }
    }
}

/** Robust per-frame focus reference computed from pixels covered by the primary subject mask. */
fun resolveCinematicFocusDepth(depth: RelativeDepthMap, mask: SubjectMask): Float {
    val samples = FloatArray(depth.values.size)
    var sampleCount = 0
    for (y in 0 until depth.height) {
        val v = (y + 0.5f) / depth.height
        for (x in 0 until depth.width) {
            val index = y * depth.width + x
            val value = depth.values[index]
            if (value.isFinite() && mask.sample((x + 0.5f) / depth.width, v) >= 0.65f) {
                samples[sampleCount++] = value.coerceIn(0f, 1f)
            }
        }
    }
    if (sampleCount < 12) return 0.5f
    samples.sort(0, sampleCount)
    return samples[sampleCount / 2]
}
