package com.hinnka.mycamera.preview

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import java.io.Closeable
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.Detection
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import kotlin.math.hypot

/**
 * On-demand EfficientDet-Lite0 detector plus visual patch tracker for the live viewfinder.
 *
 * EfficientDet performs periodic object detection; the visual patch tracker follows the
 * selected target between detector frames. The Top-Off crop controller moves the preview
 * to keep the selected target near the centre. No model is initialized at app startup.
 * Input bitmaps are always consumed by this class.
 */
class PreviewSubjectTrackingProcessor(context: Context) : Closeable {

    data class Target(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val label: String,
        val confidence: Float,
    ) {
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
    }

    private data class Candidate(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val label: String,
        val confidence: Float,
        val detectorTrackingId: Int? = null,
    ) {
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
        val area: Float get() = ((right - left) * (bottom - top)).coerceAtLeast(0f)

        fun toTarget(): Target = Target(left, top, right, bottom, label, confidence)
    }

    companion object {
        private const val TAG = "PreviewSubjectTracking"
        private const val MIN_SCORE = 0.32f
        private const val LOST_FRAMES_BEFORE_RESET = 36
        private const val SMOOTHING_ALPHA = 0.55f
        private const val VISUAL_TRACK_INTERVAL_MS = 42L
        // OppoCam runs ML Kit Object Detection at roughly 8 FPS while the visual
        // tracker fills the gaps between detector frames.
        private const val DETECTION_INTERVAL_MS = 160L
        private const val MODEL_ASSET_PATH = "tracking_models/efficientdet_lite0_int8.tflite"
        private const val MAX_DETECTIONS = 15
        private const val MANUAL_DETECTION_MATCH_RADIUS = 0.24f
        private const val MAX_TARGET_CENTER_DISTANCE = 0.58f
    }

    private val lock = Any()
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CameraProSubjectTracking").apply {
            priority = Thread.NORM_PRIORITY - 1
            isDaemon = true
        }
    }
    private val detectorExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "CameraProEfficientDet").apply {
            // Detection is periodic and may be slower than the visual patch tracker.
            // Keep it below the frame-follow worker so camera UI stays responsive.
            priority = Thread.NORM_PRIORITY - 2
            isDaemon = true
        }
    }
    private val frameInFlight = AtomicBoolean(false)
    private val visualFrameInFlight = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val patchTracker = PreviewPatchTracker()
    @Volatile private var lastVisualFrameAtMs = 0L
    @Volatile private var lastDetectionFrameAtMs = 0L
    private val released = AtomicBoolean(false)

    @Volatile
    private var detectorInitializationFailed = false

    @Volatile
    var onTargetChanged: ((Target?) -> Unit)? = null

    @Volatile
    var onDetectionsChanged: ((List<Target>) -> Unit)? = null

    private var detector: ObjectDetector? = null
    private var pendingBitmap: Bitmap? = null
    private var pendingGeneration = 0
    private var activeDetectorTrackingId: Int? = null
    private var visualTrackingPaused = false
    private var lastBounds: Candidate? = null
    private var velocityX = 0f
    private var velocityY = 0f
    private var missingFrames = 0
    private var pendingVisualSeed: Target? = null
    private var manualSelectionActive = false
    private var latestCandidates: List<Candidate> = emptyList()

    /**
     * Consumes [frame.bitmap]. Busy frames are dropped immediately so inference never
     * queues stale images behind the current frame.
     */
    /**
     * The viewfinder stream is split into two lightweight paths:
     * - visual patch tracking runs continuously on fresh frames (throttled to 24 fps);
     * - EfficientDet-Lite0 runs less often and is used to identify/reacquire the selected subject.
     *
     * The incoming bitmap is consumed here. A second bitmap is made only for the slower
     * detector path, so detector latency never blocks visual tracking.
     */
    fun processFrame(frame: EyeFocusPreviewFrame) {
        val bitmap = frame.bitmap
        if (released.get()) {
            recycle(bitmap)
            return
        }

        val now = SystemClock.uptimeMillis()
        var detectorBitmap: Bitmap? = null
        if (
            !detectorInitializationFailed &&
            now - lastDetectionFrameAtMs >= DETECTION_INTERVAL_MS &&
            frameInFlight.compareAndSet(false, true)
        ) {
            detectorBitmap = runCatching {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }.getOrNull()
            if (detectorBitmap != null) {
                lastDetectionFrameAtMs = now
            } else {
                frameInFlight.set(false)
            }
        }

        val shouldTrack = now - lastVisualFrameAtMs >= VISUAL_TRACK_INTERVAL_MS &&
            visualFrameInFlight.compareAndSet(false, true)
        if (shouldTrack) {
            lastVisualFrameAtMs = now
            val frameGeneration = generation.get()
            try {
                executor.execute {
                    try {
                        updateVisualTracking(bitmap, frameGeneration)
                    } catch (error: RuntimeException) {
                        Log.w(TAG, "Visual subject tracking failed for this frame", error)
                    } finally {
                        recycle(bitmap)
                        visualFrameInFlight.set(false)
                    }
                }
            } catch (_: RejectedExecutionException) {
                recycle(bitmap)
                visualFrameInFlight.set(false)
            }
        } else {
            recycle(bitmap)
        }

        detectorBitmap?.let { detectionInput ->
            val frameGeneration = generation.get()
            try {
                detectorExecutor.execute {
                    submitFrame(detectionInput, frameGeneration)
                }
            } catch (_: RejectedExecutionException) {
                recycle(detectionInput)
                frameInFlight.set(false)
            }
        }
    }

    /**
     * Locks one visual region under a deliberate viewfinder long-press. Prefer the
     * detector box under the finger; use a local patch seed when the model has no class.
     */
    fun selectTargetAt(normalizedX: Float, normalizedY: Float) {
        if (released.get() || !normalizedX.isFinite() || !normalizedY.isFinite()) return
        val centerX = normalizedX.coerceIn(0.02f, 0.98f)
        val centerY = normalizedY.coerceIn(0.02f, 0.98f)
        val width = 0.32f
        val height = 0.36f
        val left = (centerX - width * 0.5f).coerceIn(0f, 1f - width)
        val top = (centerY - height * 0.5f).coerceIn(0f, 1f - height)
        val selected = synchronized(lock) {
            // Prefer the detector box under the finger. If the detector has not
            // recognised this item yet, seed a local visual patch around the hold point.
            val containing = latestCandidates
                .filter { centerX >= it.left && centerX <= it.right && centerY >= it.top && centerY <= it.bottom }
                .minByOrNull { it.area }
            val nearest = latestCandidates.minByOrNull { centerDistanceToPoint(it, centerX, centerY) }
                ?.takeIf { centerDistanceToPoint(it, centerX, centerY) <= 0.22f }
            val detected = containing ?: nearest
            val target = detected?.toTarget() ?: Target(
                left = left,
                top = top,
                right = left + width,
                bottom = top + height,
                label = "Selected target",
                confidence = 1f,
            )
            manualSelectionActive = detected == null
            activeDetectorTrackingId = null
            visualTrackingPaused = false
            lastBounds = Candidate(
                left = target.left,
                top = target.top,
                right = target.right,
                bottom = target.bottom,
                label = target.label,
                confidence = target.confidence,
            )
            pendingVisualSeed = target
            velocityX = 0f
            velocityY = 0f
            missingFrames = 0
            patchTracker.reset()
            target
        }
        dispatchTarget(selected)
    }

    fun resetTracking() {
        generation.incrementAndGet()
        synchronized(lock) {
            lastBounds = null
            pendingVisualSeed = null
            manualSelectionActive = false
            latestCandidates = emptyList()
            activeDetectorTrackingId = null
            visualTrackingPaused = false
            velocityX = 0f
            velocityY = 0f
            missingFrames = 0
            patchTracker.reset()
        }
        dispatchTarget(null)
        dispatchDetections(emptyList())
    }

    private fun updateVisualTracking(bitmap: Bitmap, frameGeneration: Int) {
        val nextTarget = synchronized(lock) {
            if (released.get() || frameGeneration != generation.get()) {
                return@synchronized null
            }
            val seed = pendingVisualSeed
            if (seed != null) {
                pendingVisualSeed = null
                patchTracker.initialize(bitmap, seed)
                visualTrackingPaused = false
                seed
            } else {
                val fallback = lastBounds?.toTarget() ?: return@synchronized null
                if (visualTrackingPaused) {
                    // Re-seed the lightweight tracker after an extended visual miss.
                    // EfficientDet can subsequently tighten/reassociate this region.
                    patchTracker.initialize(bitmap, fallback)
                    visualTrackingPaused = false
                    fallback
                } else {
                    val tracked = patchTracker.track(bitmap, fallback)
                    if (tracked == null) {
                        // Keep the last known region while the detector searches again.
                        // Dropping it here would lose the identity lock after a short
                        // occlusion or motion blur.
                        visualTrackingPaused = true
                        fallback
                    } else {
                        lastBounds = Candidate(
                            left = tracked.left,
                            top = tracked.top,
                            right = tracked.right,
                            bottom = tracked.bottom,
                            label = tracked.label,
                            confidence = tracked.confidence,
                            detectorTrackingId = activeDetectorTrackingId,
                        )
                        tracked
                    }
                }
            }
        }
        if (!released.get() && frameGeneration == generation.get()) {
            dispatchTarget(nextTarget)
        }
    }

    private fun submitFrame(sourceBitmap: Bitmap, frameGeneration: Int) {
        if (released.get()) {
            recycle(sourceBitmap)
            frameInFlight.set(false)
            return
        }

        val submittedBitmap = try {
            if (sourceBitmap.config == Bitmap.Config.ARGB_8888) {
                sourceBitmap
            } else {
                val converted = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Unable to convert subject-tracking frame")
                recycle(sourceBitmap)
                converted
            }
        } catch (error: RuntimeException) {
            recycle(sourceBitmap)
            frameInFlight.set(false)
            Log.w(TAG, "Unable to prepare tracking frame", error)
            return
        }

        val activeDetector = getOrCreateDetector()
        if (activeDetector == null || released.get()) {
            recycle(submittedBitmap)
            frameInFlight.set(false)
            return
        }

        val inputWidth = submittedBitmap.width
        val inputHeight = submittedBitmap.height
        synchronized(lock) {
            pendingBitmap = submittedBitmap
            pendingGeneration = frameGeneration
        }

        try {
            val mpImage = BitmapImageBuilder(submittedBitmap).build()
            val detections = try {
                activeDetector.detect(mpImage).detections()
            } finally {
                // Release the MPImage before handleResult recycles its source bitmap.
                mpImage.close()
            }
            handleResult(detections, inputWidth, inputHeight)
        } catch (error: Exception) {
            cleanupPendingInput()
            frameInFlight.set(false)
            Log.w(TAG, "EfficientDet Lite0 rejected a preview frame", error)
        }
    }

    private fun getOrCreateDetector(): ObjectDetector? {
        detector?.let { return it }
        if (detectorInitializationFailed || released.get()) return null

        return try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(MODEL_ASSET_PATH)
                .build()
            val options = ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(baseOptions)
                .setRunningMode(RunningMode.IMAGE)
                .setScoreThreshold(MIN_SCORE)
                .setMaxResults(MAX_DETECTIONS)
                .build()
            ObjectDetector.createFromOptions(appContext, options).also {
                detector = it
                Log.i(TAG, "Bundled EfficientDet-Lite0 INT8 object detector initialized on demand")
            }
        } catch (error: Exception) {
            detectorInitializationFailed = true
            Log.e(TAG, "EfficientDet-Lite0 initialization failed; camera preview remains active", error)
            dispatchTarget(null)
            null
        }
    }

    private fun handleResult(
        detectedObjects: List<Detection>,
        inputWidth: Int,
        inputHeight: Int,
    ) {
        val candidates = readCandidates(detectedObjects, inputWidth, inputHeight)
        val detections = candidates.map { it.toTarget() }
        val nextTarget: Target?
        val resultGeneration: Int

        synchronized(lock) {
            resultGeneration = pendingGeneration
            cleanupPendingInputLocked()
            latestCandidates = candidates
            nextTarget = if (released.get() || resultGeneration != generation.get()) {
                null
            } else {
                selectTargetLocked(candidates)
            }
        }
        frameInFlight.set(false)

        if (!released.get() && resultGeneration == generation.get()) {
            dispatchDetections(detections)
            dispatchTarget(nextTarget)
        }
    }

    private fun readCandidates(
        detectedObjects: List<Detection>,
        inputWidth: Int,
        inputHeight: Int,
    ): List<Candidate> {
        if (inputWidth <= 0 || inputHeight <= 0) return emptyList()
        return detectedObjects.mapNotNull { detection ->
            val box = detection.boundingBox()
            val category = detection.categories().maxByOrNull { it.score() }
            val confidence = category?.score() ?: 0f
            if (!confidence.isFinite() || confidence < MIN_SCORE) return@mapNotNull null

            val left = (box.left / inputWidth.toFloat()).coerceIn(0f, 1f)
            val top = (box.top / inputHeight.toFloat()).coerceIn(0f, 1f)
            val right = (box.right / inputWidth.toFloat()).coerceIn(0f, 1f)
            val bottom = (box.bottom / inputHeight.toFloat()).coerceIn(0f, 1f)
            if (right - left < 0.015f || bottom - top < 0.015f) return@mapNotNull null

            Candidate(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                label = category?.categoryName()?.takeIf { it.isNotBlank() } ?: "Object",
                confidence = confidence.coerceIn(0f, 1f),
                detectorTrackingId = null,
            )
        }
    }

    private fun selectTargetLocked(candidates: List<Candidate>): Target? {
        // Only the one explicitly long-pressed object is allowed to become the active target.
        // The detector may still publish visible candidates before selection.
        val previous = lastBounds ?: return null

        val selected = when {
            manualSelectionActive -> {
                val nearest = candidates.minByOrNull { centerDistance(previous, it) }
                val match = nearest?.takeIf {
                    centerDistance(previous, it) <= MANUAL_DETECTION_MATCH_RADIUS
                }
                if (match == null) {
                    // Keep the held visual ROI even when EfficientDet has no category for it.
                    missingFrames = 0
                    return previous.toTarget()
                }
                manualSelectionActive = false
                match
            }
            else -> {
                // EfficientDet is stateless; use motion/overlap association between detections
                // when the detector temporarily changes or omits a tracking ID.
                val predictionFrames = 1f + missingFrames.coerceAtMost(5) * 0.65f
                val predicted = previous.translated(
                    velocityX * predictionFrames,
                    velocityY * predictionFrames,
                )
                val maxDistance = (MAX_TARGET_CENTER_DISTANCE + missingFrames * 0.025f)
                    .coerceAtMost(0.82f)
                val identityMatch = activeDetectorTrackingId?.let { activeId ->
                    candidates.firstOrNull { candidate ->
                        candidate.detectorTrackingId == activeId &&
                            centerDistance(predicted, candidate) <= maxDistance
                    }
                }
                identityMatch ?: candidates.maxByOrNull { candidate ->
                    val overlap = intersectionOverUnion(predicted, candidate)
                    val distance = centerDistance(predicted, candidate)
                    val motionSimilarity = 1f - (distance / maxDistance).coerceIn(0f, 1f)
                    val sizeSimilarity = minOf(predicted.area, candidate.area) /
                        maxOf(predicted.area, candidate.area, 1e-4f)
                    overlap * 2.4f +
                        motionSimilarity * 2.1f +
                        sizeSimilarity * 0.35f +
                        candidate.confidence * 0.15f
                }?.takeIf { candidate ->
                    intersectionOverUnion(predicted, candidate) >= 0.001f ||
                        centerDistance(predicted, candidate) <= maxDistance
                }
            }
        }

        if (selected == null) {
            missingFrames++
            if (missingFrames >= LOST_FRAMES_BEFORE_RESET) {
                lastBounds = null
                pendingVisualSeed = null
                activeDetectorTrackingId = null
                visualTrackingPaused = false
                manualSelectionActive = false
                velocityX = 0f
                velocityY = 0f
                missingFrames = 0
                patchTracker.reset()
                return null
            }

            // Predict through short detector dropouts while visual tracking fills gaps.
            velocityX *= 0.82f
            velocityY *= 0.82f
            val predicted = previous.translated(velocityX, velocityY)
            lastBounds = predicted
            return predicted.toTarget()
        }

        missingFrames = 0
        selected.detectorTrackingId?.let { activeDetectorTrackingId = it }
        visualTrackingPaused = false

        val observedX = selected.centerX - previous.centerX
        val observedY = selected.centerY - previous.centerY
        velocityX = (velocityX * 0.35f + observedX * 0.65f).coerceIn(-0.20f, 0.20f)
        velocityY = (velocityY * 0.35f + observedY * 0.65f).coerceIn(-0.20f, 0.20f)

        val movement = centerDistance(previous, selected)
        val smoothing = if (movement > 0.075f) 0.68f else SMOOTHING_ALPHA
        val smoothed = Candidate(
            left = lerp(previous.left, selected.left, smoothing),
            top = lerp(previous.top, selected.top, smoothing),
            right = lerp(previous.right, selected.right, smoothing),
            bottom = lerp(previous.bottom, selected.bottom, smoothing),
            label = selected.label,
            confidence = selected.confidence,
            detectorTrackingId = selected.detectorTrackingId ?: activeDetectorTrackingId,
        )
        lastBounds = smoothed
        pendingVisualSeed = smoothed.toTarget()
        return smoothed.toTarget()
    }

    private fun handleError(error: Exception) {
        cleanupPendingInput()
        frameInFlight.set(false)
        Log.w(TAG, "ML Kit object detection failed; skipping this frame", error)
    }

    private fun cleanupPendingInput() {
        synchronized(lock) {
            cleanupPendingInputLocked()
        }
    }

    private fun cleanupPendingInputLocked() {
        pendingBitmap?.let(::recycle)
        pendingBitmap = null
    }

    private fun dispatchTarget(target: Target?) {
        mainHandler.post {
            if (!released.get()) onTargetChanged?.invoke(target)
        }
    }

    private fun dispatchDetections(detections: List<Target>) {
        val snapshot = detections.toList()
        mainHandler.post {
            if (!released.get()) onDetectionsChanged?.invoke(snapshot)
        }
    }

    override fun close() {
        if (!released.compareAndSet(false, true)) return
        generation.incrementAndGet()
        onTargetChanged = null
        onDetectionsChanged = null
        // Stop accepting visual work immediately; finish and close the detector on
        // its own worker so interpreter teardown never blocks the preview tracker.
        executor.shutdown()
        try {
            detectorExecutor.execute {
                cleanupPendingInput()
                runCatching { detector?.close() }
                detector = null
                frameInFlight.set(false)
            }
            detectorExecutor.shutdown()
        } catch (_: RejectedExecutionException) {
            cleanupPendingInput()
            runCatching { detector?.close() }
            detector = null
            frameInFlight.set(false)
        }
    }

    private fun recycle(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) bitmap.recycle()
    }

    private fun centerDistanceToPoint(candidate: Candidate, x: Float, y: Float): Float =
        hypot(candidate.centerX - x, candidate.centerY - y)

    private fun intersectionOverUnion(a: Candidate, b: Candidate): Float {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        val intersection = (right - left).coerceAtLeast(0f) * (bottom - top).coerceAtLeast(0f)
        val union = a.area + b.area - intersection
        return if (union > 0f) intersection / union else 0f
    }

    private fun centerDistance(a: Candidate, b: Candidate): Float =
        hypot(a.centerX - b.centerX, a.centerY - b.centerY)

    private fun Candidate.translated(dx: Float, dy: Float): Candidate {
        val width = (right - left).coerceIn(0.015f, 1f)
        val height = (bottom - top).coerceIn(0.015f, 1f)
        val centerX = (this.centerX + dx).coerceIn(width * 0.5f, 1f - width * 0.5f)
        val centerY = (this.centerY + dy).coerceIn(height * 0.5f, 1f - height * 0.5f)
        return copy(
            left = centerX - width * 0.5f,
            top = centerY - height * 0.5f,
            right = centerX + width * 0.5f,
            bottom = centerY + height * 0.5f,
        )
    }

    private fun lerp(start: Float, end: Float, amount: Float): Float =
        start + (end - start) * amount
}
