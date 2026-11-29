package com.hinnka.mycamera.camera

import kotlin.math.roundToInt

/**
 * Camera2 3A region 的变焦坐标空间。
 *
 * CONTROL_ZOOM_RATIO 使用变焦后的 active-array 坐标空间；SCALER_CROP_REGION
 * 则继续使用变焦前的 active-array 坐标空间，3A region 必须落在 crop 内。
 */
internal enum class PreviewMeteringZoomMode {
    POST_ZOOM_ACTIVE_ARRAY,
    SCALER_CROP_REGION,
}

internal data class CameraCoordinateRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int
        get() = (right - left).coerceAtLeast(0)

    val height: Int
        get() = (bottom - top).coerceAtLeast(0)

    val isEmpty: Boolean
        get() = width <= 0 || height <= 0

    fun intersect(other: CameraCoordinateRect): CameraCoordinateRect? {
        val intersection = CameraCoordinateRect(
            left = maxOf(left, other.left),
            top = maxOf(top, other.top),
            right = minOf(right, other.right),
            bottom = minOf(bottom, other.bottom),
        )
        return intersection.takeUnless { it.isEmpty }
    }
}

internal data class PreviewMeteringMapping(
    val centerX: Int,
    val centerY: Int,
    val visibleRegion: CameraCoordinateRect,
)

/**
 * 把最终显示画面的归一化坐标映射到 Camera2 AF/AE region 坐标。
 *
 * @param previewCropZoom Position Lock renderer 在 Camera2 zoom 之后追加的预览裁切倍率。
 */
internal object PreviewMeteringMapper {
    fun mapPoint(
        normalizedX: Float,
        normalizedY: Float,
        activeArray: CameraCoordinateRect,
        scalerCropRegion: CameraCoordinateRect?,
        zoomMode: PreviewMeteringZoomMode,
        previewViewAspectRatio: Float,
        sensorOrientationDegrees: Int,
        isFrontFacing: Boolean,
        previewCropZoom: Float = 1f,
        previewCropPanX: Float = 0f,
        previewCropPanY: Float = 0f,
    ): PreviewMeteringMapping? {
        if (activeArray.isEmpty) return null

        val zoomRegion = when (zoomMode) {
            PreviewMeteringZoomMode.POST_ZOOM_ACTIVE_ARRAY -> activeArray
            PreviewMeteringZoomMode.SCALER_CROP_REGION -> {
                scalerCropRegion?.intersect(activeArray) ?: activeArray
            }
        }
        val visibleRegion = cropToPreviewRegion(
            region = zoomRegion,
            previewViewAspectRatio = previewViewAspectRatio,
            sensorOrientationDegrees = sensorOrientationDegrees,
            zoomRatio = previewCropZoom,
            panX = previewCropPanX,
            panY = previewCropPanY,
        )

        val uiX = normalizedX.coerceIn(0f, 1f)
        val uiY = normalizedY.coerceIn(0f, 1f)
        val (rotatedX, rotatedY) = when (Math.floorMod(sensorOrientationDegrees, 360)) {
            0 -> uiX to uiY
            90 -> uiY to (1f - uiX)
            180 -> (1f - uiX) to (1f - uiY)
            270 -> (1f - uiY) to uiX
            else -> uiX to uiY
        }
        val sensorX = if (isFrontFacing) 1f - rotatedX else rotatedX
        val sensorY = rotatedY

        return PreviewMeteringMapping(
            centerX = mapNormalizedCoordinate(
                normalized = sensorX,
                start = visibleRegion.left,
                length = visibleRegion.width,
            ),
            centerY = mapNormalizedCoordinate(
                normalized = sensorY,
                start = visibleRegion.top,
                length = visibleRegion.height,
            ),
            visibleRegion = visibleRegion,
        )
    }

    fun buildCenteredRegion(
        mapping: PreviewMeteringMapping,
        widthFraction: Float,
        heightFraction: Float = widthFraction,
    ): CameraCoordinateRect {
        val bounds = mapping.visibleRegion
        val regionWidth = fractionToSize(widthFraction, bounds.width)
        val regionHeight = fractionToSize(heightFraction, bounds.height)
        val left = (mapping.centerX - regionWidth / 2)
            .coerceIn(bounds.left, bounds.right - regionWidth)
        val top = (mapping.centerY - regionHeight / 2)
            .coerceIn(bounds.top, bounds.bottom - regionHeight)
        return CameraCoordinateRect(
            left = left,
            top = top,
            right = left + regionWidth,
            bottom = top + regionHeight,
        )
    }

    /**
     * Calculate the exact software-visible crop used by Top-Off Zoom and Position Lock.
     * Fit the preview aspect ratio first, then apply the requested magnification and pan,
     * matching ZoomCropGeometry used by the preview/recording renderer.
     */
    private fun cropToPreviewRegion(
        region: CameraCoordinateRect,
        previewViewAspectRatio: Float,
        sensorOrientationDegrees: Int,
        zoomRatio: Float,
        panX: Float,
        panY: Float,
    ): CameraCoordinateRect {
        if (region.isEmpty) return region
        if (!previewViewAspectRatio.isFinite() || previewViewAspectRatio <= 0f) return region

        val orientation = Math.floorMod(sensorOrientationDegrees, 360)
        val swapsAxes = orientation == 90 || orientation == 270
        val targetSensorAspect = if (swapsAxes) {
            1f / previewViewAspectRatio
        } else {
            previewViewAspectRatio
        }
        if (!targetSensorAspect.isFinite() || targetSensorAspect <= 0f) return region

        val geometry = ZoomCropGeometry.calculate(
            sourceWidth = region.width.toFloat(),
            sourceHeight = region.height.toFloat(),
            outputAspectRatio = targetSensorAspect,
            zoomRatio = zoomRatio.takeIf { it.isFinite() }?.coerceIn(1f, 20f) ?: 1f,
            panX = panX.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f,
            panY = panY.takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f,
        )
        val left = (region.left + geometry.left * region.width)
            .roundToInt()
            .coerceIn(region.left, region.right - 1)
        val top = (region.top + geometry.top * region.height)
            .roundToInt()
            .coerceIn(region.top, region.bottom - 1)
        val right = (region.left + geometry.right * region.width)
            .roundToInt()
            .coerceIn(left + 1, region.right)
        val bottom = (region.top + geometry.bottom * region.height)
            .roundToInt()
            .coerceIn(top + 1, region.bottom)
        return CameraCoordinateRect(left, top, right, bottom)
    }

    private fun mapNormalizedCoordinate(normalized: Float, start: Int, length: Int): Int {
        if (length <= 1) return start
        return (start + normalized.coerceIn(0f, 1f) * (length - 1))
            .roundToInt()
            .coerceIn(start, start + length - 1)
    }

    private fun fractionToSize(fraction: Float, fullSize: Int): Int {
        if (fullSize <= 1) return fullSize.coerceAtLeast(1)
        val safeFraction = fraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
        return (fullSize * safeFraction).roundToInt().coerceIn(1, fullSize)
    }
}
