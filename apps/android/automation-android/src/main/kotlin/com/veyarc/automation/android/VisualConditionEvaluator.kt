package com.veyarc.automation.android

import com.veyarc.engine.CancellationSignal
import com.veyarc.engine.CancellationSignals
import com.veyarc.engine.ColorMatchObservation
import com.veyarc.engine.ConditionObservation
import com.veyarc.engine.ConditionObserver
import com.veyarc.engine.ImageSearch
import com.veyarc.engine.RuntimeImageCapture
import com.veyarc.model.AssetId
import com.veyarc.model.CapturedImageCondition
import com.veyarc.model.Condition
import com.veyarc.model.ImageAbsentCondition
import com.veyarc.model.ImageMatchMode
import com.veyarc.model.ImagePresentCondition
import com.veyarc.model.NormalizedCoordinate
import com.veyarc.model.NormalizedRect
import com.veyarc.model.PixelColorCondition
import com.veyarc.model.VariableName
import com.veyarc.model.capturedBackgroundName
import com.veyarc.model.capturedImageName
import java.io.Closeable
import java.util.concurrent.CancellationException
import kotlin.math.abs

/** Supplies a decoded, user-selected template without exposing how it is stored or decrypted. */
fun interface ImageTemplateSource {
    fun templateFor(assetId: AssetId): RgbaTemplate?
}

/**
 * A decoded RGBA template held in memory for the duration of condition evaluation.
 *
 * Saved templates come from encrypted assets. Runtime captures belong to one evaluator and are
 * wiped on replacement or close. Both are independent of the immediately released screen frame.
 */
class RgbaTemplate private constructor(
    val widthPx: Int,
    val heightPx: Int,
    private val rgbaBytes: ByteArray,
) {
    init {
        require(widthPx > 0) { "Template width must be positive" }
        require(heightPx > 0) { "Template height must be positive" }
        require(widthPx.toLong() * heightPx <= MAX_TEMPLATE_PIXELS) {
            "Template is too large to evaluate safely"
        }
        require(rgbaBytes.size == widthPx * heightPx * BYTES_PER_PIXEL) {
            "Template RGBA bytes do not match its dimensions"
        }
    }

    /** Returns a defensive copy so callers cannot mutate the evaluator's template. */
    fun copyRgbaBytes(): ByteArray = rgbaBytes.copyOf()

    /** Clears the decoded template after the run releases its condition assets. */
    fun clear() {
        rgbaBytes.fill(0)
    }

    internal fun <T> withRgbaBytes(block: (ByteArray) -> T): T = block(rgbaBytes)

    companion object {
        private const val BYTES_PER_PIXEL = 4
        const val MAX_TEMPLATE_PIXELS = 3_000_000L

        /** Creates a template from tightly packed RGBA bytes and takes ownership of a copy. */
        fun fromRgba(widthPx: Int, heightPx: Int, rgbaBytes: ByteArray): RgbaTemplate = RgbaTemplate(widthPx, heightPx, rgbaBytes.copyOf())

        /** Takes ownership of a caller-released pixel buffer. The caller must not reuse it. */
        fun fromOwnedRgba(widthPx: Int, heightPx: Int, rgbaBytes: ByteArray): RgbaTemplate = RgbaTemplate(widthPx, heightPx, rgbaBytes)
    }
}

/**
 * Evaluates pixel and image conditions against one temporary MediaProjection frame.
 *
 * The evaluator is intentionally platform-adapter code rather than engine code. It has no
 * persistence and no image decoding policy; [ImageTemplateSource] supplies already-decoded
 * templates after the later encrypted-asset layer has authenticated and decrypted them.
 */
class VisualConditionEvaluator(
    private val frameSource: (ScreenCaptureArea) -> EphemeralScreenFrame?,
    private val templateSource: ImageTemplateSource,
    private val maxSearchOrigins: Long = DEFAULT_MAX_SEARCH_ORIGINS,
    private val cancellation: CancellationSignal = CancellationSignals.NONE,
    private val maxRuntimeImageBytes: Long = 32L * 1024 * 1024,
) : ConditionObserver,
    RuntimeImageCapture,
    ImageSearch,
    Closeable {
    private val imageMatcher = lazy { OpenCvImageMatcher() }
    private val runtimeImages = mutableMapOf<VariableName, RgbaTemplate>()
    private val runtimeCaptureRegions = mutableMapOf<VariableName, NormalizedRect>()
    private var runtimeImageBytes = 0L
    private var cachedFrameGeneration = EphemeralScreenFrame.UNTRACKED_FRAME_GENERATION
    private val observationCache = HashMap<ObservationCacheKey, ConditionObservation>()

    @Volatile private var closed = false

    init {
        require(maxSearchOrigins > 0L) { "Visual search-origin budget must be positive" }
        require(maxRuntimeImageBytes > 0L) { "Runtime image memory must be positive" }
    }

    /** Evaluates only visual conditions; other condition types are owned by the engine/driver. */
    fun evaluate(condition: Condition): Boolean = observe(condition).result

    @Synchronized
    override fun observe(condition: Condition): ConditionObservation {
        checkCancellation()
        check(!closed) { "Visual evaluator is closed" }
        validateCaptureSource(condition)
        return when (condition) {
            is PixelColorCondition -> evaluatePixelColor(condition)

            is ImagePresentCondition -> evaluateImage(
                template = requireTemplate(condition.assetId, condition.capturedImage),
                assetId = condition.assetId,
                capturedImage = condition.capturedImage,
                capturedBackground = condition.capturedBackground,
                region = condition.region,
                threshold = condition.matchThreshold,
                present = true,
                matchMode = condition.matchMode,
                requireFit = condition.capturedImage != null,
            )

            is ImageAbsentCondition -> evaluateImage(
                template = requireTemplate(condition.assetId, condition.capturedImage),
                assetId = condition.assetId,
                capturedImage = condition.capturedImage,
                capturedBackground = condition.capturedBackground,
                region = condition.region,
                threshold = condition.matchThreshold,
                present = false,
                matchMode = ImageMatchMode.APPEARS_WITHIN_REGION,
                requireFit = condition.capturedImage != null,
            )

            is CapturedImageCondition -> evaluateImage(
                template = requireCapture(condition.name),
                assetId = null,
                capturedImage = condition.name,
                capturedBackground = null,
                region = condition.region,
                threshold = condition.matchThreshold,
                present = condition.present,
                matchMode = ImageMatchMode.APPEARS_WITHIN_REGION,
                requireFit = true,
            )

            else -> throw AndroidAutomationException(
                "Visual evaluator does not support ${condition::class.simpleName} conditions",
            )
        }
    }

    @Synchronized
    override fun findImage(condition: ImagePresentCondition): ConditionObservation {
        checkCancellation()
        check(!closed) { "Visual evaluator is closed" }
        validateCaptureSource(condition)
        return evaluateImage(
            template = requireTemplate(condition.assetId, condition.capturedImage),
            assetId = condition.assetId,
            capturedImage = condition.capturedImage,
            capturedBackground = condition.capturedBackground,
            region = condition.region,
            threshold = condition.matchThreshold,
            present = true,
            matchMode = condition.matchMode,
            requireFit = true,
            findBest = true,
        )
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        clearObservationCache()
        runtimeImages.values.forEach(RgbaTemplate::clear)
        runtimeImages.clear()
        runtimeCaptureRegions.clear()
        runtimeImageBytes = 0L
        if (imageMatcher.isInitialized()) imageMatcher.value.close()
    }

    @Synchronized
    override fun captureImage(name: VariableName, region: NormalizedRect) {
        checkCancellation()
        check(!closed) { "Visual evaluator is closed" }
        val frame = requireFrame(ScreenCaptureArea.Region(region))
        var replacement: RgbaTemplate? = null
        try {
            val bounds = FramePixelBounds.from(region, frame.widthPx, frame.heightPx)
            val previous = runtimeImages[name]
            val previousBytes = previous?.let { it.widthPx.toLong() * it.heightPx * 4 } ?: 0L
            val nextBytes = runtimeImageBytes - previousBytes + bounds.width.toLong() * bounds.height * 4
            if (nextBytes > maxRuntimeImageBytes) throw VisualConditionEvaluationException("Captured images do not fit in available memory. Reuse an image name or capture a smaller area.")
            replacement = frame.copyRegion(region)
            checkCancellation()
            runtimeImages.put(name, replacement)?.clear()
            runtimeCaptureRegions[name] = region
            runtimeImageBytes = nextBytes
            clearObservationCache()
            replacement = null
        } finally {
            replacement?.clear()
            frame.close()
        }
    }

    @Synchronized
    override fun releaseCapturedImages(names: Set<VariableName>) {
        if (names.isNotEmpty()) clearObservationCache()
        names.forEach { name ->
            runtimeCaptureRegions.remove(name)
            runtimeImages.remove(name)?.let { image ->
                runtimeImageBytes -= image.widthPx.toLong() * image.heightPx * 4
                image.clear()
            }
        }
    }

    private fun clearObservationCache() {
        cachedFrameGeneration = EphemeralScreenFrame.UNTRACKED_FRAME_GENERATION
        observationCache.clear()
    }

    private fun validateCaptureSource(condition: Condition) {
        if (condition.capturedBackgroundName() != null) throw VisualConditionEvaluationException("Captured images cannot be visual backgrounds. Choose a saved preview; checks use the current screen.")
        val name = condition.capturedImageName() ?: return
        val region = runtimeCaptureRegions[name] ?: return
        val full = region == NormalizedRect(0.0, 0.0, 1.0, 1.0)
        val screenState = condition is ImagePresentCondition && condition.matchMode == ImageMatchMode.SCREEN_STATE
        if (full != screenState) throw VisualConditionEvaluationException(if (full) "Full-screen captures can only be used for screen state checks." else "Screen state checks need a full-screen capture.")
    }

    private fun requireCapture(name: VariableName): RgbaTemplate = runtimeImages[name]
        ?: throw VisualConditionEvaluationException("Image ${name.value} has not been captured in this run. Run its Capture image block first.")

    private fun requireTemplate(assetId: AssetId?, captured: VariableName?): RgbaTemplate = captured?.let(::requireCapture)
        ?: assetId?.let(templateSource::templateFor)
        ?: throw VisualConditionEvaluationException("Choose a saved or captured target image.")

    private fun withObservedFrame(
        area: ScreenCaptureArea,
        cacheKey: (Int, Int, FramePixelBounds) -> ObservationCacheKey?,
        block: (Int, Int, FramePixelBounds, ByteArray) -> ConditionObservation,
    ): ConditionObservation {
        val frame = requireFrame(area)
        return try {
            checkCancellation()
            val generation = frame.frameGeneration
            val key = if (generation > 0L) cacheKey(frame.widthPx, frame.heightPx, frame.capturedBounds) else null
            if (key != null) {
                if (generation != cachedFrameGeneration) {
                    observationCache.clear()
                    cachedFrameGeneration = generation
                } else {
                    observationCache[key]?.let { return it }
                }
            } else if (cachedFrameGeneration > 0L) {
                clearObservationCache()
            }
            val observation = frame.withRgbaBytes { block(frame.widthPx, frame.heightPx, frame.capturedBounds, it) }
            if (key != null) {
                if (observationCache.size >= MAX_OBSERVATION_CACHE_ENTRIES) observationCache.clear()
                observationCache[key] = observation
            }
            observation
        } finally {
            frame.close()
        }
    }

    private fun checkCancellation() {
        if (cancellation.isCancellationRequested() || Thread.currentThread().isInterrupted) {
            throw CancellationException("Image check cancelled")
        }
    }

    private fun evaluatePixelColor(condition: PixelColorCondition): ConditionObservation {
        val area = condition.region?.let { ScreenCaptureArea.Region(it) } ?: ScreenCaptureArea.Pixel(condition.point)
        val canCache = condition.capturedBackground == null
        return withObservedFrame(
            area = area,
            cacheKey = { width, height, capturedBounds ->
                if (canCache) {
                    ObservationCacheKey.PixelColor(
                        point = condition.point,
                        expectedArgb = condition.expectedArgb,
                        tolerance = condition.tolerance,
                        region = condition.region,
                        widthPx = width,
                        heightPx = height,
                        capturedBounds = capturedBounds,
                    )
                } else {
                    null
                }
            },
        ) { width, height, capturedBounds, bytes ->
            val bounds = (
                condition.region?.let { FramePixelBounds.from(it, width, height) }
                    ?: FramePixelBounds.pixel(condition.point, width, height)
                ).relativeTo(capturedBounds)
            val er = ((condition.expectedArgb shr 16) and 0xFF).toInt()
            val eg = ((condition.expectedArgb shr 8) and 0xFF).toInt()
            val eb = (condition.expectedArgb and 0xFF).toInt()
            val ea = ((condition.expectedArgb shr 24) and 0xFF).toInt()
            val rowStrideBytes = capturedBounds.width * BYTES_PER_PIXEL
            val rowLengthBytes = bounds.width * BYTES_PER_PIXEL
            var rowStart = rgbaOffset(bounds.left, bounds.top, capturedBounds.width)
            var bestDifference = 256
            var bestOffset = rowStart
            var rMin = er - 255
            var rMax = er + 255
            search@ for (rowIndex in 0 until bounds.height) {
                if ((rowIndex and PIXEL_CANCELLATION_ROW_MASK) == 0) checkCancellation()
                var offset = rowStart
                val end = rowStart + rowLengthBytes
                while (offset < end) {
                    val r = bytes[offset].toInt() and 0xFF
                    if (r in rMin..rMax) {
                        var difference = abs(r - er)
                        val dg = abs((bytes[offset + 1].toInt() and 0xFF) - eg)
                        if (dg < bestDifference) {
                            if (dg > difference) difference = dg
                            val db = abs((bytes[offset + 2].toInt() and 0xFF) - eb)
                            if (db < bestDifference) {
                                if (db > difference) difference = db
                                val da = abs((bytes[offset + 3].toInt() and 0xFF) - ea)
                                if (da < bestDifference) {
                                    if (da > difference) difference = da
                                    bestDifference = difference
                                    bestOffset = offset
                                    // Only an exact colour can prove there is no better pixel later in the area.
                                    if (difference == 0) break@search
                                    val limit = difference - 1
                                    rMin = er - limit
                                    rMax = er + limit
                                }
                            }
                        }
                    }
                    offset += BYTES_PER_PIXEL
                }
                rowStart += rowStrideBytes
            }
            checkCancellation()
            val closestArgb = (channelValue(bytes, bestOffset + 3).toLong() shl 24) or
                (channelValue(bytes, bestOffset).toLong() shl 16) or
                (channelValue(bytes, bestOffset + 1).toLong() shl 8) or
                channelValue(bytes, bestOffset + 2).toLong()
            val match = ColorMatchObservation(condition.expectedArgb, closestArgb, bestDifference, condition.tolerance)
            ConditionObservation(match.difference <= match.tolerance, colorMatch = match)
        }
    }

    private fun evaluateImage(
        template: RgbaTemplate,
        assetId: AssetId?,
        capturedImage: VariableName?,
        capturedBackground: VariableName?,
        region: NormalizedRect,
        threshold: Double,
        present: Boolean,
        matchMode: ImageMatchMode,
        requireFit: Boolean = false,
        findBest: Boolean = false,
    ): ConditionObservation {
        val area = if (matchMode == ImageMatchMode.SCREEN_STATE) ScreenCaptureArea.FullScreen else ScreenCaptureArea.Region(region)
        val canCache = capturedBackground == null
        return withObservedFrame(
            area = area,
            cacheKey = { width, height, capturedBounds ->
                if (canCache) {
                    ObservationCacheKey.ImageMatch(
                        assetId = assetId,
                        capturedImage = capturedImage,
                        region = region,
                        threshold = threshold,
                        present = present,
                        matchMode = matchMode,
                        requireFit = requireFit,
                        findBest = findBest,
                        widthPx = width,
                        heightPx = height,
                        capturedBounds = capturedBounds,
                    )
                } else {
                    null
                }
            },
        ) { width, height, capturedBounds, frameBytes ->
            val bounds = if (matchMode == ImageMatchMode.SCREEN_STATE) {
                if (template.widthPx != width || template.heightPx != height || capturedBounds != FramePixelBounds(0, 0, width, height)) {
                    return@withObservedFrame ConditionObservation(!present, threshold = threshold)
                }
                FramePixelBounds(0, 0, width, height)
            } else {
                FramePixelBounds.from(region, width, height).relativeTo(capturedBounds)
            }
            if (template.widthPx > bounds.width || template.heightPx > bounds.height) {
                if (requireFit) throw VisualConditionEvaluationException("The captured image does not fit the search area. Enlarge the area or capture a smaller crop.")
                return@withObservedFrame ConditionObservation(!present, threshold = threshold)
            }
            val origins = (bounds.width - template.widthPx + 1).toLong() * (bounds.height - template.heightPx + 1)
            if (origins > maxSearchOrigins) throw VisualConditionEvaluationException("Image template search covers $origins positions, exceeding $maxSearchOrigins. Narrow the search area.")
            val match = if (findBest) imageMatcher.value.find(frameBytes, capturedBounds.width, capturedBounds.height, bounds, template, threshold, ::checkCancellation) else null
            val score = match?.score ?: imageMatcher.value.score(frameBytes, capturedBounds.width, capturedBounds.height, bounds, template, threshold, ::checkCancellation)
            val matchedArea = match?.takeIf { score >= threshold }?.let {
                val left = (capturedBounds.left + it.left).toDouble() / width
                val top = (capturedBounds.top + it.top).toDouble() / height
                NormalizedRect(left, top, (capturedBounds.left + it.left + template.widthPx).toDouble() / width - left, (capturedBounds.top + it.top + template.heightPx).toDouble() / height - top)
            }
            checkCancellation()
            ConditionObservation(
                result = if (present) score >= threshold else score < threshold,
                matchScore = score,
                threshold = threshold,
                matchedArea = matchedArea,
            )
        }
    }

    private fun requireFrame(area: ScreenCaptureArea): EphemeralScreenFrame = frameSource.invoke(area)
        ?: throw VisualConditionEvaluationException("No screen capture frame arrived. Restart the run and allow screen capture.")

    private sealed interface ObservationCacheKey {
        data class PixelColor(
            val point: NormalizedCoordinate,
            val expectedArgb: Long,
            val tolerance: Int,
            val region: NormalizedRect?,
            val widthPx: Int,
            val heightPx: Int,
            val capturedBounds: FramePixelBounds,
        ) : ObservationCacheKey

        data class ImageMatch(
            val assetId: AssetId?,
            val capturedImage: VariableName?,
            val region: NormalizedRect,
            val threshold: Double,
            val present: Boolean,
            val matchMode: ImageMatchMode,
            val requireFit: Boolean,
            val findBest: Boolean,
            val widthPx: Int,
            val heightPx: Int,
            val capturedBounds: FramePixelBounds,
        ) : ObservationCacheKey
    }

    companion object {
        /** Covers every origin in a supported capture; native work is cancellable between strips. */
        const val DEFAULT_MAX_SEARCH_ORIGINS = 16_777_216L
        private const val BYTES_PER_PIXEL = 4
        private const val PIXEL_CANCELLATION_ROW_MASK = 63
        private const val MAX_OBSERVATION_CACHE_ENTRIES = 64
    }
}

private fun channelValue(bytes: ByteArray, offset: Int): Int = bytes[offset].toInt() and 0xFF

private fun rgbaOffset(x: Int, y: Int, width: Int): Int = (y * width + x) * 4

class VisualConditionEvaluationException(
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)
