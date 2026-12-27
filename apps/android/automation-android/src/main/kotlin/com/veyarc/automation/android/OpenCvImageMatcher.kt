package com.veyarc.automation.android

import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvException
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.Closeable
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** Session-owned native storage. Captured pixels are wiped after every observation. */
internal class OpenCvImageMatcher : Closeable {
    init {
        try {
            check(initialized) { "OpenCV initialization failed" }
        } catch (error: LinkageError) {
            throw VisualConditionEvaluationException("Image matching could not start on this device.", error)
        } catch (error: IllegalStateException) {
            throw VisualConditionEvaluationException("Image matching could not start on this device.", error)
        }
    }

    private val rgba = Mat()
    private val rgb = Mat()
    private val targetRgba = Mat()
    private val target = Mat()
    private val result = Mat()
    private val mask = Mat()
    private val locations = Mat()
    private val diff = Mat()
    private val diffGray = Mat()
    private val integral = Mat()
    private val boxSum = Mat()
    private val sameShift = Mat()
    private val dropMask = Mat()
    private val coarseRgb = Mat()
    private val coarseTarget = Mat()
    private val coarseResult = Mat()
    private val storage = listOf(
        rgba,
        rgb,
        targetRgba,
        target,
        result,
        mask,
        locations,
        diff,
        diffGray,
        integral,
        boxSum,
        sameShift,
        dropMask,
        coarseRgb,
        coarseTarget,
        coarseResult,
    )

    data class ImageMatch(val score: Double, val left: Int, val top: Int)

    fun score(bytes: ByteArray, width: Int, height: Int, bounds: FramePixelBounds, template: RgbaTemplate, threshold: Double, checkCancellation: () -> Unit): Double = match(bytes, width, height, bounds, template, threshold, checkCancellation, false).score

    fun find(bytes: ByteArray, width: Int, height: Int, bounds: FramePixelBounds, template: RgbaTemplate, threshold: Double, checkCancellation: () -> Unit): ImageMatch = match(bytes, width, height, bounds, template, threshold, checkCancellation, true)

    private fun match(bytes: ByteArray, width: Int, height: Int, bounds: FramePixelBounds, template: RgbaTemplate, threshold: Double, checkCancellation: () -> Unit, fullSearch: Boolean): ImageMatch {
        try {
            checkCancellation()
            rgba.create(height, width, CvType.CV_8UC4)
            check(rgba.put(0, 0, bytes) == bytes.size)
            val region = rgba.submat(Rect(bounds.left, bounds.top, bounds.width, bounds.height))
            try {
                Imgproc.cvtColor(region, rgb, Imgproc.COLOR_RGBA2RGB)
            } finally {
                region.release()
            }
            checkCancellation()
            targetRgba.create(template.heightPx, template.widthPx, CvType.CV_8UC4)
            template.withRgbaBytes { check(targetRgba.put(0, 0, it) == it.size) }
            Imgproc.cvtColor(targetRgba, target, Imgproc.COLOR_RGBA2RGB)
            checkCancellation()
            val maximumError = 3.0 * 255 * 255 * template.widthPx * template.heightPx
            val allowedError = (1.0 - threshold) * (1.0 - threshold) * maximumError
            val roundingMargin = maximumError * 0.00001
            var bestError = Double.POSITIVE_INFINITY
            var bestX = 0
            var bestY = 0
            fun record(error: Double, x: Int, y: Int) {
                if (error < bestError || (error == bestError && (y < bestY || (y == bestY && x < bestX)))) {
                    bestError = error
                    bestX = x
                    bestY = y
                }
            }
            fun found() = ImageMatch(similarity(bestError, maximumError), bounds.left + bestX, bounds.top + bestY)

            if (!fullSearch && tryCoarseFastPath(maximumError, threshold, checkCancellation, ::record)) {
                return found()
            }

            val originRows = rgb.rows() - target.rows() + 1
            val stripOrigins = maxOf(ORIGIN_ROWS_PER_STRIP, target.rows() * 2)
            var row = 0
            while (row < originRows) {
                checkCancellation()
                // One fixed-position comparison needs no correlation map or integral buffers.
                val count = minOf(stripOrigins, originRows - row)
                val strip = rgb.rowRange(row, row + count + target.rows() - 1)
                try {
                    if (count == 1 && rgb.cols() == target.cols()) {
                        record(Core.norm(strip, target, Core.NORM_L2SQR).roundToLong().toDouble(), 0, row)
                    } else {
                        Imgproc.matchTemplate(strip, target, result, Imgproc.TM_SQDIFF)
                        checkCancellation()
                        val minimum = Core.minMaxLoc(result)
                        if (!bestError.isFinite() || minimum.minVal <= bestError + roundingMargin) {
                            val x = minimum.minLoc.x.toInt()
                            val y = minimum.minLoc.y.toInt()
                            fun exactError(x: Int, y: Int): Double {
                                checkCancellation()
                                val candidate = strip.submat(Rect(x, y, target.cols(), target.rows()))
                                return try {
                                    Core.norm(candidate, target, Core.NORM_L2SQR).roundToLong().toDouble()
                                } finally {
                                    candidate.release()
                                }
                            }
                            // Eight-bit squared differences are integers; remove native norm rounding at cutoffs.
                            record(exactError(x, y), x, row + y)
                            if (!fullSearch && (bestError == 0.0 || similarity(bestError, maximumError) >= threshold)) return found()
                            if (fullSearch && bestError == 0.0 && x == 0 && y == 0) return found()

                            // FFT rounding can reorder nearly equal candidates. Verify those near the cutoff.
                            val cutoff = if (fullSearch) bestError else minOf(bestError, allowedError)
                            if (minimum.minVal <= cutoff + roundingMargin) {
                                Core.compare(result, Scalar(cutoff + roundingMargin), mask, Core.CMP_LE)
                                val candidateCount = Core.countNonZero(mask)
                                if (candidateCount > 1) {
                                    val verifyCount = if (candidateCount > DEDUP_CANDIDATE_THRESHOLD) {
                                        pruneUniformCandidates(strip, target.cols(), target.rows(), checkCancellation)
                                        Core.countNonZero(mask)
                                    } else {
                                        candidateCount
                                    }
                                    if (verifyCount > 0) {
                                        val coords = IntArray(verifyCount * 2)
                                        try {
                                            Core.findNonZero(mask, locations)
                                            check(locations.total().toInt() == verifyCount)
                                            locations.get(0, 0, coords)
                                            for (index in 0 until verifyCount) {
                                                val resultX = coords[index * 2]
                                                val resultY = coords[index * 2 + 1]
                                                if (bestError == 0.0 && (row + resultY > bestY || (row + resultY == bestY && resultX >= bestX))) break
                                                if (resultX == x && resultY == y) continue
                                                val candidateError = exactError(resultX, resultY)
                                                record(candidateError, resultX, row + resultY)
                                                if (!fullSearch && (bestError == 0.0 || similarity(bestError, maximumError) >= threshold)) return found()
                                                if (fullSearch && candidateError == 0.0) break
                                            }
                                        } finally {
                                            coords.fill(0)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    checkCancellation()
                    if (bestError == 0.0) break
                } finally {
                    strip.release()
                }
                row += count
            }
            checkCancellation()
            return found()
        } catch (error: CvException) {
            throw VisualConditionEvaluationException("Image matching failed. Try the image check again.", error)
        } finally {
            storage.forEach { if (!it.empty()) it.setTo(Scalar.all(0.0)) }
        }
    }

    /** Downsampled coarse hit detector with exact full-resolution verification around the coarse peak. */
    private fun tryCoarseFastPath(
        maximumError: Double,
        threshold: Double,
        checkCancellation: () -> Unit,
        record: (Double, Int, Int) -> Unit,
    ): Boolean {
        if (rgb.cols() < COARSE_MIN_IMAGE_DIM || rgb.rows() < COARSE_MIN_IMAGE_DIM) return false
        if (target.cols() < COARSE_MIN_TEMPLATE_DIM || target.rows() < COARSE_MIN_TEMPLATE_DIM) return false
        if (rgb.cols() == target.cols() && rgb.rows() == target.rows()) return false
        val coarseW = rgb.cols() / COARSE_SCALE
        val coarseH = rgb.rows() / COARSE_SCALE
        val coarseTw = target.cols() / COARSE_SCALE
        val coarseTh = target.rows() / COARSE_SCALE
        if (coarseTw <= 0 || coarseTh <= 0 || coarseTw > coarseW || coarseTh > coarseH) return false

        checkCancellation()
        val srcRgb = rgb.submat(0, coarseH * COARSE_SCALE, 0, coarseW * COARSE_SCALE)
        val srcTarget = target.submat(0, coarseTh * COARSE_SCALE, 0, coarseTw * COARSE_SCALE)
        try {
            Imgproc.resize(srcRgb, coarseRgb, Size(coarseW.toDouble(), coarseH.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
            checkCancellation()
            Imgproc.resize(srcTarget, coarseTarget, Size(coarseTw.toDouble(), coarseTh.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        } finally {
            srcRgb.release()
            srcTarget.release()
        }
        checkCancellation()
        Imgproc.matchTemplate(coarseRgb, coarseTarget, coarseResult, Imgproc.TM_SQDIFF)
        checkCancellation()
        val coarseMin = Core.minMaxLoc(coarseResult)
        val centerX = coarseMin.minLoc.x.toInt() * COARSE_SCALE
        val centerY = coarseMin.minLoc.y.toInt() * COARSE_SCALE
        val maxOriginX = rgb.cols() - target.cols()
        val maxOriginY = rgb.rows() - target.rows()
        val minX = (centerX - COARSE_REFINE_RADIUS).coerceIn(0, maxOriginX)
        val maxX = (centerX + COARSE_REFINE_RADIUS).coerceIn(0, maxOriginX)
        val minY = (centerY - COARSE_REFINE_RADIUS).coerceIn(0, maxOriginY)
        val maxY = (centerY + COARSE_REFINE_RADIUS).coerceIn(0, maxOriginY)

        val candX: Int
        val candY: Int
        if (minX == maxX && minY == maxY) {
            candX = minX
            candY = minY
        } else {
            val window = rgb.submat(Rect(minX, minY, (maxX - minX) + target.cols(), (maxY - minY) + target.rows()))
            try {
                Imgproc.matchTemplate(window, target, coarseResult, Imgproc.TM_SQDIFF)
            } finally {
                window.release()
            }
            checkCancellation()
            val refinedMin = Core.minMaxLoc(coarseResult)
            candX = minX + refinedMin.minLoc.x.toInt()
            candY = minY + refinedMin.minLoc.y.toInt()
        }
        checkCancellation()
        val candidate = rgb.submat(Rect(candX, candY, target.cols(), target.rows()))
        val error = try {
            Core.norm(candidate, target, Core.NORM_L2SQR).roundToLong().toDouble()
        } finally {
            candidate.release()
        }
        record(error, candX, candY)
        return error == 0.0 || similarity(error, maximumError) >= threshold
    }

    /**
     * Removes any candidate in [mask] whose Tw x Th patch is pixel-for-pixel identical to an
     * earlier-in-row-major neighbor (x - 1, y) or (x, y - 1) that is also present in [mask].
     * Preserves exact minimum error and exact row-major tie-breaking on every possible image.
     */
    private fun pruneUniformCandidates(strip: Mat, targetWidth: Int, targetHeight: Int, checkCancellation: () -> Unit) {
        val count = mask.rows()
        val originCols = mask.cols()
        dropMask.create(count, originCols, CvType.CV_8UC1)
        dropMask.setTo(ZERO_SCALAR)
        if (originCols > 1) {
            checkCancellation()
            val left = strip.colRange(0, strip.cols() - 1)
            val right = strip.colRange(1, strip.cols())
            try {
                computeIdenticalShiftMask(left, right, targetWidth, targetHeight, count, originCols - 1)
            } finally {
                left.release()
                right.release()
            }
            val maskLeft = mask.colRange(0, originCols - 1)
            val dropRight = dropMask.colRange(1, originCols)
            try {
                Core.bitwise_and(sameShift, maskLeft, sameShift)
                sameShift.copyTo(dropRight)
            } finally {
                maskLeft.release()
                dropRight.release()
            }
        }
        if (count > 1) {
            checkCancellation()
            val top = strip.rowRange(0, strip.rows() - 1)
            val bottom = strip.rowRange(1, strip.rows())
            try {
                computeIdenticalShiftMask(top, bottom, targetWidth, targetHeight, count - 1, originCols)
            } finally {
                top.release()
                bottom.release()
            }
            val maskUp = mask.rowRange(0, count - 1)
            val dropBottom = dropMask.rowRange(1, count)
            try {
                Core.bitwise_and(sameShift, maskUp, sameShift)
                Core.bitwise_or(dropBottom, sameShift, dropBottom)
            } finally {
                maskUp.release()
                dropBottom.release()
            }
        }
        Core.bitwise_not(dropMask, dropMask)
        Core.bitwise_and(mask, dropMask, mask)
    }

    private fun computeIdenticalShiftMask(a: Mat, b: Mat, targetWidth: Int, targetHeight: Int, outRows: Int, outCols: Int) {
        Core.absdiff(a, b, diff)
        Core.inRange(diff, ZERO_SCALAR, ZERO_SCALAR, diffGray)
        Imgproc.threshold(diffGray, diffGray, 0.0, 1.0, Imgproc.THRESH_BINARY_INV)
        Imgproc.integral(diffGray, integral, CvType.CV_32S)
        val br = integral.submat(targetHeight, targetHeight + outRows, targetWidth, targetWidth + outCols)
        val tr = integral.submat(0, outRows, targetWidth, targetWidth + outCols)
        val bl = integral.submat(targetHeight, targetHeight + outRows, 0, outCols)
        val tl = integral.submat(0, outRows, 0, outCols)
        try {
            Core.subtract(br, tr, boxSum)
            Core.subtract(boxSum, bl, boxSum)
            Core.add(boxSum, tl, boxSum)
            Core.compare(boxSum, ZERO_SCALAR, sameShift, Core.CMP_EQ)
        } finally {
            br.release()
            tr.release()
            bl.release()
            tl.release()
        }
    }

    override fun close() {
        storage.forEach { it.release() }
    }

    private companion object {
        const val ORIGIN_ROWS_PER_STRIP = 256
        const val DEDUP_CANDIDATE_THRESHOLD = 32
        const val COARSE_SCALE = 4
        const val COARSE_MIN_IMAGE_DIM = 256
        const val COARSE_MIN_TEMPLATE_DIM = 32
        const val COARSE_REFINE_RADIUS = 4
        val ZERO_SCALAR = Scalar.all(0.0)
        val initialized: Boolean by lazy {
            OpenCVLoader.initLocal().also {
                if (it) Core.setNumThreads(minOf(4, maxOf(1, Runtime.getRuntime().availableProcessors() / 2)))
            }
        }

        fun similarity(error: Double, maximumError: Double): Double = (1.0 - sqrt(error / maximumError)).coerceIn(0.0, 1.0)
    }
}
