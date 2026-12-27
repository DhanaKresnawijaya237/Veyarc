package com.veyarc.automation.android

import kotlin.math.hypot

internal data class AccessibilityGestureSegment(
    val points: List<ScreenPoint>,
    val durationMillis: Long,
)

/** Splits a gesture into bounded, exactly connected pieces without dropping path corners. */
internal object AccessibilityGestureSegmenter {
    fun split(
        points: List<ScreenPoint>,
        durationMillis: Long,
        maximumSegmentDurationMillis: Long,
    ): List<AccessibilityGestureSegment> {
        require(points.isNotEmpty()) { "A gesture needs at least one point" }
        require(durationMillis > 0L) { "A gesture duration must be positive" }
        require(maximumSegmentDurationMillis > 0L) { "A segment duration must be positive" }
        if (durationMillis <= maximumSegmentDurationMillis) {
            return listOf(AccessibilityGestureSegment(points, durationMillis))
        }

        val pointCount = points.size
        val cumulativeDistances = FloatArray(pointCount)
        var distance = 0f
        for (i in 1 until pointCount) {
            val start = points[i - 1]
            val end = points[i]
            distance += hypot(end.x - start.x, end.y - start.y)
            cumulativeDistances[i] = distance
        }
        val totalDistance = cumulativeDistances[pointCount - 1]
        val segmentCount = ((durationMillis - 1L) / maximumSegmentDurationMillis + 1L).toInt()
        val segments = ArrayList<AccessibilityGestureSegment>(segmentCount)
        val durationFloat = durationMillis.toFloat()
        val firstPoint = points[0]
        val lastPoint = points[pointCount - 1]
        val lastInteriorIndex = pointCount - 1

        var remainingMillis = durationMillis
        var elapsedMillis = 0L
        var prevDistance = 0f
        var prevPoint = firstPoint
        var interpCursor = 1
        var interiorCursor = 1

        for (segmentIndex in 0 until segmentCount) {
            val segmentDuration = minOf(maximumSegmentDurationMillis, remainingMillis)
            remainingMillis -= segmentDuration
            elapsedMillis += segmentDuration

            val endDistance = if (totalDistance == 0f) 0f else totalDistance * elapsedMillis.toFloat() / durationFloat
            val endPoint = when {
                endDistance <= 0f || pointCount == 1 -> firstPoint

                endDistance >= totalDistance -> lastPoint

                else -> {
                    while (interpCursor < lastInteriorIndex && cumulativeDistances[interpCursor] < endDistance) {
                        interpCursor++
                    }
                    val startDist = cumulativeDistances[interpCursor - 1]
                    val endDist = cumulativeDistances[interpCursor]
                    if (endDist <= startDist) {
                        points[interpCursor]
                    } else {
                        val fraction = (endDistance - startDist) / (endDist - startDist)
                        val start = points[interpCursor - 1]
                        val end = points[interpCursor]
                        ScreenPoint(
                            x = start.x + (end.x - start.x) * fraction,
                            y = start.y + (end.y - start.y) * fraction,
                        )
                    }
                }
            }

            while (interiorCursor < lastInteriorIndex && cumulativeDistances[interiorCursor] <= prevDistance) {
                interiorCursor++
            }
            val segmentPoints = if (interiorCursor >= lastInteriorIndex || cumulativeDistances[interiorCursor] >= endDistance) {
                if (prevPoint == endPoint) {
                    listOf(prevPoint)
                } else {
                    ArrayList<ScreenPoint>(2).apply {
                        add(prevPoint)
                        add(endPoint)
                    }
                }
            } else {
                val list = ArrayList<ScreenPoint>(4)
                list.add(prevPoint)
                while (interiorCursor < lastInteriorIndex && cumulativeDistances[interiorCursor] < endDistance) {
                    list.add(points[interiorCursor])
                    interiorCursor++
                }
                if (list[list.lastIndex] != endPoint) {
                    list.add(endPoint)
                }
                list
            }

            segments.add(AccessibilityGestureSegment(segmentPoints, segmentDuration))
            prevDistance = endDistance
            prevPoint = endPoint
        }

        return segments
    }
}
