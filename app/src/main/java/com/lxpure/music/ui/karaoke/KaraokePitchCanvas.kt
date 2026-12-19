package com.lxpure.music.ui.karaoke

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lxpure.music.core.karaoke.PitchBar
import com.lxpure.music.core.karaoke.PitchVerdict

private const val WINDOW_MS = 6000L
private const val PLAYHEAD_FRACTION = 0.28f
private const val MAX_TRAIL_POINTS = 40
private const val TRAIL_MAX_GAP_MS = 260L
private const val MIN_SEMITONE_RANGE = 18f
private const val DEFAULT_MIN_MIDI = 52f
private const val DEFAULT_MAX_MIDI = 74f

private val PerfectColor = Color(0xFF38BDF8)
private val GoodColor = Color(0xFFFBBF24)
private val MissColor = Color(0xFFFB7185)
private val NeutralCursorColor = Color(0xFF7DD3FC)

private data class VocalTrailPoint(
    val positionMs: Long,
    val midi: Float,
    val verdict: PitchVerdict?,
)

private class PitchCanvasHolder {
    val trail = ArrayDeque<VocalTrailPoint>(MAX_TRAIL_POINTS + 4)
    private val midiWindow = ArrayDeque<Float>(3)
    var smoothedMidi: Float? = null
        private set
    var lastPositionMs: Long = Long.MIN_VALUE
    var smoothedCenterMidi: Float = (DEFAULT_MIN_MIDI + DEFAULT_MAX_MIDI) * 0.5f
    var smoothedHalfSpan: Float = (DEFAULT_MAX_MIDI - DEFAULT_MIN_MIDI) * 0.5f
    var initializedRange: Boolean = false
    var lastComboVerdict: PitchVerdict = PitchVerdict.PERFECT

    private fun medianMidi(values: List<Float>): Float {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) * 0.5f
    }

    fun updateFrame(
        bars: List<PitchBar>,
        positionMs: Long,
        sungMidi: Float?,
        hitVerdict: PitchVerdict?,
    ) {
        if (lastPositionMs != Long.MIN_VALUE && positionMs < lastPositionMs - 200L) {
            trail.clear()
            midiWindow.clear()
            smoothedMidi = null
        }
        if (hitVerdict == PitchVerdict.PERFECT || hitVerdict == PitchVerdict.GOOD) {
            lastComboVerdict = hitVerdict
        }

        if (sungMidi != null && sungMidi.isFinite()) {
            midiWindow.addLast(sungMidi)
            while (midiWindow.size > 3) {
                midiWindow.removeFirst()
            }
            val filteredMidi = medianMidi(midiWindow)
            smoothedMidi = filteredMidi
            if (positionMs != lastPositionMs &&
                (trail.isEmpty() || positionMs - trail.last().positionMs >= 20L)
            ) {
                trail.addLast(VocalTrailPoint(positionMs, filteredMidi, hitVerdict))
                while (trail.size > MAX_TRAIL_POINTS) {
                    trail.removeFirst()
                }
            }
        } else {
            midiWindow.clear()
            smoothedMidi = null
        }
        val minKeepMs = positionMs - (WINDOW_MS * PLAYHEAD_FRACTION).toLong() - 400L
        while (trail.isNotEmpty() && trail.first().positionMs < minKeepMs) {
            trail.removeFirst()
        }
        lastPositionMs = positionMs

        // Dynamically center pitch range around bars in and near the visible window.
        val lookBehindMs = positionMs - 2000L
        val lookAheadMs = positionMs + 5000L
        var sum = 0.0
        var count = 0
        var minMidi = Float.POSITIVE_INFINITY
        var maxMidi = Float.NEGATIVE_INFINITY
        for (bar in bars) {
            if (bar.endMs >= lookBehindMs && bar.startMs <= lookAheadMs) {
                sum += bar.midi
                count++
                if (bar.midi < minMidi) minMidi = bar.midi
                if (bar.midi > maxMidi) maxMidi = bar.midi
            }
        }
        val targetCenter: Float
        val targetHalfSpan: Float
        if (count > 0) {
            targetCenter = (sum / count).toFloat()
            val span = (maxMidi - minMidi + 6f).coerceAtLeast(MIN_SEMITONE_RANGE)
            targetHalfSpan = span * 0.5f
        } else if (!initializedRange && bars.isNotEmpty()) {
            var allSum = 0.0
            for (bar in bars) allSum += bar.midi
            targetCenter = (allSum / bars.size).toFloat()
            targetHalfSpan = (DEFAULT_MAX_MIDI - DEFAULT_MIN_MIDI) * 0.5f
        } else {
            targetCenter = smoothedCenterMidi
            targetHalfSpan = smoothedHalfSpan
        }

        if (!initializedRange) {
            smoothedCenterMidi = targetCenter
            smoothedHalfSpan = targetHalfSpan
            initializedRange = true
        } else {
            smoothedCenterMidi += (targetCenter - smoothedCenterMidi) * 0.08f
            smoothedHalfSpan += (targetHalfSpan - smoothedHalfSpan) * 0.06f
        }
    }
}

private fun verdictColor(verdict: PitchVerdict?): Color = when (verdict) {
    PitchVerdict.PERFECT -> PerfectColor
    PitchVerdict.GOOD -> GoodColor
    PitchVerdict.MISS -> MissColor
    null -> NeutralCursorColor
}

@Composable
fun KaraokePitchCanvas(
    bars: List<PitchBar>,
    positionMs: Long,
    sungMidi: Float?,
    hitVerdict: PitchVerdict?,
    combo: Int,
    modifier: Modifier = Modifier,
) {
    val holder = remember { PitchCanvasHolder() }
    val comboVerdict = if (hitVerdict == PitchVerdict.PERFECT || hitVerdict == PitchVerdict.GOOD) {
        hitVerdict
    } else {
        holder.lastComboVerdict
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0f to Color.Transparent,
                                0.10f to Color.Black,
                                0.90f to Color.Black,
                                1f to Color.Transparent,
                            )
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
        ) {
            holder.updateFrame(bars, positionMs, sungMidi, hitVerdict)

            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val playheadX = w * PLAYHEAD_FRACTION
            val pxPerMs = w / WINDOW_MS.toFloat()
            val windowStartMs = positionMs - (WINDOW_MS * PLAYHEAD_FRACTION).toLong()
            val windowEndMs = windowStartMs + WINDOW_MS

            val padY = 18.dp.toPx().coerceAtMost(h * 0.18f)
            val usableH = (h - padY * 2f).coerceAtLeast(1f)
            val minMidi = holder.smoothedCenterMidi - holder.smoothedHalfSpan
            val maxMidi = holder.smoothedCenterMidi + holder.smoothedHalfSpan
            val midiRange = (maxMidi - minMidi).coerceAtLeast(MIN_SEMITONE_RANGE)

            fun midiToY(midi: Float): Float {
                val norm = ((midi - minMidi) / midiRange).coerceIn(0f, 1f)
                return padY + (1f - norm) * usableH
            }

            fun timeToX(ms: Long): Float = playheadX + (ms - positionMs) * pxPerMs

            // 1. Five subtle horizontal staff lines.
            val staffLineColor = Color.White.copy(alpha = 0.07f)
            val staffStroke = 1.dp.toPx()
            for (i in 0 until 5) {
                val y = padY + usableH * (i / 4f)
                drawLine(
                    color = staffLineColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = staffStroke,
                )
            }

            // 2. Reference pitch bars (capsule pills).
            val barHeight = 10.dp.toPx()
            val barHalfH = barHeight * 0.5f
            val cornerRadius = CornerRadius(barHalfH, barHalfH)
            val upcomingColor = Color.White.copy(alpha = 0.28f)
            val sungBrush = Brush.horizontalGradient(
                colors = listOf(
                    PerfectColor.copy(alpha = 0.88f),
                    GoodColor.copy(alpha = 0.92f),
                ),
                startX = 0f,
                endX = playheadX,
            )

            for (bar in bars) {
                if (bar.endMs < windowStartMs || bar.startMs > windowEndMs) continue
                val leftX = timeToX(bar.startMs)
                val rightX = timeToX(bar.endMs)
                val barW = (rightX - leftX).coerceAtLeast(barHeight)
                val centerY = midiToY(bar.midi)
                val topY = centerY - barHalfH
                val isActiveBar = positionMs >= bar.startMs && positionMs < bar.endMs
                val isHit = isActiveBar && (hitVerdict == PitchVerdict.PERFECT || hitVerdict == PitchVerdict.GOOD)

                // Soft outer glow on the currently hit bar.
                if (isHit) {
                    val glowColor = verdictColor(hitVerdict)
                    val glowPad = 5.dp.toPx()
                    drawRoundRect(
                        color = glowColor.copy(alpha = 0.30f),
                        topLeft = Offset(leftX - glowPad, topY - glowPad),
                        size = Size(barW + glowPad * 2f, barHeight + glowPad * 2f),
                        cornerRadius = CornerRadius(barHalfH + glowPad, barHalfH + glowPad),
                    )
                }

                // Base upcoming capsule.
                drawRoundRect(
                    color = upcomingColor,
                    topLeft = Offset(leftX, topY),
                    size = Size(barW, barHeight),
                    cornerRadius = cornerRadius,
                )

                // Highlighted sung portion (left of playhead).
                if (leftX < playheadX) {
                    val clipRight = rightX.coerceAtMost(playheadX)
                    if (clipRight > leftX) {
                        clipRect(left = leftX, top = topY - 1f, right = clipRight, bottom = topY + barHeight + 1f) {
                            drawRoundRect(
                                brush = sungBrush,
                                topLeft = Offset(leftX, topY),
                                size = Size(barW, barHeight),
                                cornerRadius = cornerRadius,
                            )
                        }
                    }
                }
            }

            // 3. Playhead vertical gradient glow line at x = width * 0.28f.
            val haloWidth = 10.dp.toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        PerfectColor.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.30f),
                        PerfectColor.copy(alpha = 0.22f),
                        Color.Transparent,
                    )
                ),
                topLeft = Offset(playheadX - haloWidth * 0.5f, 0f),
                size = Size(haloWidth, h),
            )
            drawLine(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xFFA5F3FC).copy(alpha = 0.85f),
                        Color.White.copy(alpha = 0.95f),
                        Color(0xFFA5F3FC).copy(alpha = 0.85f),
                        Color.Transparent,
                    )
                ),
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, h),
                strokeWidth = 1.8.dp.toPx(),
            )

            // 4. Real-time vocal trail polyline.
            val trail = holder.trail
            if (trail.size >= 2) {
                val trailStroke = 3.dp.toPx()
                val totalSegments = (trail.size - 1).coerceAtLeast(1)
                for (i in 1 until trail.size) {
                    val prev = trail[i - 1]
                    val curr = trail[i]
                    if (curr.positionMs - prev.positionMs > TRAIL_MAX_GAP_MS) continue
                    val x0 = timeToX(prev.positionMs)
                    val x1 = timeToX(curr.positionMs)
                    if (x1 < 0f || x0 > playheadX + 4f) continue
                    val progressAlpha = (i.toFloat() / totalSegments) * 0.72f + 0.08f
                    drawLine(
                        color = verdictColor(curr.verdict).copy(alpha = progressAlpha),
                        start = Offset(x0, midiToY(prev.midi)),
                        end = Offset(x1, midiToY(curr.midi)),
                        strokeWidth = trailStroke,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // 5. Real-time glowing vocal cursor dot on the playhead.
            if (sungMidi != null && sungMidi.isFinite()) {
                val cursorY = midiToY(holder.smoothedMidi ?: sungMidi)
                val dotColor = verdictColor(hitVerdict)
                val center = Offset(playheadX, cursorY)
                val outerRadius = 15.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            dotColor.copy(alpha = 0.58f),
                            dotColor.copy(alpha = 0.16f),
                            Color.Transparent,
                        ),
                        center = center,
                        radius = outerRadius,
                    ),
                    radius = outerRadius,
                    center = center,
                )
                drawCircle(
                    color = dotColor,
                    radius = 5.5.dp.toPx(),
                    center = center,
                )
                drawCircle(
                    color = Color.White,
                    radius = 2.6.dp.toPx(),
                    center = center,
                )
            }
        }

        // 6. Compact luminous combo pill in top-right when combo >= 2.
        if (combo >= 2) {
            val badgeColor = if (comboVerdict == PitchVerdict.GOOD) GoodColor else PerfectColor
            val label = if (comboVerdict == PitchVerdict.GOOD) "GOOD ×$combo" else "PERFECT ×$combo"
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 12.dp)
                    .background(
                        color = badgeColor.copy(alpha = 0.22f),
                        shape = RoundedCornerShape(999.dp),
                    )
                    .border(
                        width = 1.dp,
                        color = badgeColor.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(999.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 0.4.sp,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}
