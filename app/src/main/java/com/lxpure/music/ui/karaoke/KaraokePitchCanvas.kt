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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lxpure.music.core.karaoke.PitchBar
import com.lxpure.music.core.karaoke.PitchVerdict
import com.lxpure.music.core.karaoke.midiNoteName
import com.lxpure.music.core.karaoke.midiSemitoneOrNull
import kotlin.math.abs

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
    var noteLabels: List<PitchNoteLabel> = emptyList()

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

internal data class PitchNoteCandidate(
    val midi: Int,
    val text: String,
    val y: Float,
)

internal data class PitchNoteLabel(
    val midi: Int,
    val text: String,
    val y: Float,
)

/**
 * 从可见参考音高候选中去重并按纵向碰撞间距抽稀；当前目标音优先保留。
 * 空列表/越界 y/无效 MIDI 或空文本不产生标签。
 */
internal fun selectPitchNoteLabels(
    candidates: List<PitchNoteCandidate>,
    plotTop: Float,
    plotBottom: Float,
    minSpacing: Float,
    priorityMidi: Int?,
): List<PitchNoteLabel> {
    if (candidates.isEmpty() || !plotTop.isFinite() || !plotBottom.isFinite() || plotBottom < plotTop) {
        return emptyList()
    }
    val spacing = if (minSpacing.isFinite() && minSpacing > 0f) minSpacing else 0f
    val unique = LinkedHashMap<Int, PitchNoteCandidate>()
    for (candidate in candidates) {
        if (candidate.midi !in 0..127 || candidate.text.isBlank()) continue
        if (!candidate.y.isFinite() || candidate.y < plotTop || candidate.y > plotBottom) continue
        unique.putIfAbsent(candidate.midi, candidate)
    }
    if (unique.isEmpty()) return emptyList()

    val selected = ArrayList<PitchNoteLabel>(unique.size)
    fun tryAdd(candidate: PitchNoteCandidate) {
        if (selected.any { it.midi == candidate.midi }) return
        if (spacing > 0f && selected.any { abs(it.y - candidate.y) < spacing }) return
        selected += PitchNoteLabel(candidate.midi, candidate.text, candidate.y)
    }

    priorityMidi?.let { unique[it] }?.let(::tryAdd)
    val ordered = unique.values.sortedWith(compareBy<PitchNoteCandidate> { it.y }.thenBy { it.midi })
    for (candidate in ordered) tryAdd(candidate)
    return selected.sortedBy { it.y }
}

/** 依据实际测量宽度计算最左侧音名栏宽度；无标签或宽度无效时返回 0。 */
internal fun pitchNoteGutterWidth(
    noteNames: Iterable<String>,
    leftPadPx: Float,
    rightGapPx: Float,
    measureWidthPx: (String) -> Float,
): Float {
    var maxWidth = 0f
    for (name in noteNames) {
        if (name.isBlank()) continue
        val width = measureWidthPx(name)
        if (width.isFinite() && width > maxWidth) maxWidth = width
    }
    if (maxWidth <= 0f) return 0f
    val leftPad = if (leftPadPx.isFinite()) leftPadPx.coerceAtLeast(0f) else 0f
    val rightGap = if (rightGapPx.isFinite()) rightGapPx.coerceAtLeast(0f) else 0f
    return leftPad + maxWidth + rightGap
}

internal data class PitchCanvasPlot(
    val width: Float,
    val height: Float,
    val plotLeft: Float,
    val padY: Float,
    val usableHeight: Float,
    val minMidi: Float,
    val maxMidi: Float,
    val positionMs: Long,
    val windowStartMs: Long,
    val windowEndMs: Long,
) {
    val plotWidth: Float get() = (width - plotLeft).coerceAtLeast(1f)
    val plotTop: Float get() = padY
    val plotBottom: Float get() = padY + usableHeight
    val playheadX: Float get() = plotLeft + plotWidth * PLAYHEAD_FRACTION

    fun midiToY(midi: Float): Float {
        val midiRange = (maxMidi - minMidi).coerceAtLeast(MIN_SEMITONE_RANGE)
        val norm = ((midi - minMidi) / midiRange).coerceIn(0f, 1f)
        return padY + (1f - norm) * usableHeight
    }

    fun timeToX(ms: Long): Float = playheadX + (ms - positionMs) * plotWidth / WINDOW_MS.toFloat()
}

internal fun pitchCanvasPlot(
    width: Float,
    height: Float,
    gutterWidth: Float,
    padY: Float,
    usableHeight: Float,
    minMidi: Float,
    maxMidi: Float,
    positionMs: Long,
    windowStartMs: Long,
    windowEndMs: Long,
): PitchCanvasPlot {
    val plotLeft = if (gutterWidth.isFinite()) gutterWidth.coerceIn(0f, (width - 1f).coerceAtLeast(0f)) else 0f
    return PitchCanvasPlot(
        width = width,
        height = height,
        plotLeft = plotLeft,
        padY = padY,
        usableHeight = usableHeight,
        minMidi = minMidi,
        maxMidi = maxMidi,
        positionMs = positionMs,
        windowStartMs = windowStartMs,
        windowEndMs = windowEndMs,
    )
}

private fun cachedPitchNoteLayout(
    cache: MutableMap<String, TextLayoutResult>,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    text: String,
): TextLayoutResult = cache.getOrPut(text) {
    textMeasurer.measure(
        text = AnnotatedString(text),
        style = style,
        maxLines = 1,
        softWrap = false,
    )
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
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val noteNameStyle = remember(density) {
        TextStyle(
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
        )
    }
    val labelLayouts = remember(textMeasurer, density) { mutableMapOf<String, TextLayoutResult>() }
    val noteNames = remember(bars) {
        bars.mapNotNull { midiNoteName(it.midi) }.distinct()
    }
    val noteLeftPadPx = with(density) { 8.dp.toPx() }
    val noteRightGapPx = with(density) { 8.dp.toPx() }
    val noteGutterPx = remember(noteNames, noteLeftPadPx, noteRightGapPx, textMeasurer, density) {
        pitchNoteGutterWidth(noteNames, noteLeftPadPx, noteRightGapPx) { name ->
            cachedPitchNoteLayout(labelLayouts, textMeasurer, noteNameStyle, name).size.width.toFloat()
        }
    }
    val noteLineHeightPx = remember(textMeasurer, noteNameStyle, density) {
        cachedPitchNoteLayout(labelLayouts, textMeasurer, noteNameStyle, "C4").size.height.toFloat()
    }

    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    // Edge fade applies to track content only; labels are drawn afterwards in the same DrawScope.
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
                    for (label in holder.noteLabels) {
                        val layout = cachedPitchNoteLayout(labelLayouts, textMeasurer, noteNameStyle, label.text)
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(noteLeftPadPx, label.y - layout.size.height * 0.5f),
                        )
                    }
                }
        ) {
            holder.updateFrame(bars, positionMs, sungMidi, hitVerdict)

            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) {
                holder.noteLabels = emptyList()
                return@Canvas
            }

            val windowStartMs = positionMs - (WINDOW_MS * PLAYHEAD_FRACTION).toLong()
            val windowEndMs = windowStartMs + WINDOW_MS

            val padY = 18.dp.toPx().coerceAtMost(h * 0.18f)
            val usableH = (h - padY * 2f).coerceAtLeast(1f)
            val minMidi = holder.smoothedCenterMidi - holder.smoothedHalfSpan
            val maxMidi = holder.smoothedCenterMidi + holder.smoothedHalfSpan
            val plot = pitchCanvasPlot(
                width = w,
                height = h,
                gutterWidth = noteGutterPx,
                padY = padY,
                usableHeight = usableH,
                minMidi = minMidi,
                maxMidi = maxMidi,
                positionMs = positionMs,
                windowStartMs = windowStartMs,
                windowEndMs = windowEndMs,
            )

            val candidates = bars.mapNotNull { bar ->
                if (bar.endMs < windowStartMs || bar.startMs > windowEndMs) return@mapNotNull null
                val semitone = midiSemitoneOrNull(bar.midi) ?: return@mapNotNull null
                val name = midiNoteName(bar.midi) ?: return@mapNotNull null
                PitchNoteCandidate(
                    midi = semitone,
                    text = name,
                    y = plot.midiToY(bar.midi),
                )
            }
            val priorityMidi = bars.firstOrNull {
                positionMs >= it.startMs && positionMs < it.endMs
            }?.let { midiSemitoneOrNull(it.midi) }
            val noteLabels = selectPitchNoteLabels(
                candidates = candidates,
                plotTop = plot.plotTop,
                plotBottom = plot.plotBottom,
                minSpacing = noteLineHeightPx + 2.dp.toPx(),
                priorityMidi = priorityMidi,
            )
            // Same synchronous draw call as drawWithContent reads below; updateFrame still runs once per frame.
            holder.noteLabels = noteLabels
            // Only draw thin guide lines at actual selected semitone label positions.
            val guideColor = Color.White.copy(alpha = 0.08f)
            val guideStroke = 1.dp.toPx()
            for (label in noteLabels) {
                drawLine(
                    color = guideColor,
                    start = Offset(plot.plotLeft, label.y),
                    end = Offset(w, label.y),
                    strokeWidth = guideStroke,
                )
            }

            clipRect(left = plot.plotLeft, top = 0f, right = w, bottom = h) {
                // 2. Reference pitch bars (capsule pills).
                val barHeight = 10.dp.toPx()
                val barHalfH = barHeight * 0.5f
                val cornerRadius = CornerRadius(barHalfH, barHalfH)
                val upcomingColor = Color.White.copy(alpha = 0.28f)
                val playheadX = plot.playheadX
                val sungBrush = Brush.horizontalGradient(
                    colors = listOf(
                        PerfectColor.copy(alpha = 0.88f),
                        GoodColor.copy(alpha = 0.92f),
                    ),
                    startX = plot.plotLeft,
                    endX = playheadX,
                )

                for (bar in bars) {
                    if (bar.endMs < windowStartMs || bar.startMs > windowEndMs) continue
                    val leftX = plot.timeToX(bar.startMs)
                    val rightX = plot.timeToX(bar.endMs)
                    val barW = (rightX - leftX).coerceAtLeast(barHeight)
                    val centerY = plot.midiToY(bar.midi)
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

                // 3. Playhead vertical gradient glow line.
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
                        val x0 = plot.timeToX(prev.positionMs)
                        val x1 = plot.timeToX(curr.positionMs)
                        if (x1 < plot.plotLeft || x0 > playheadX + 4f) continue
                        val progressAlpha = (i.toFloat() / totalSegments) * 0.72f + 0.08f
                        drawLine(
                            color = verdictColor(curr.verdict).copy(alpha = progressAlpha),
                            start = Offset(x0, plot.midiToY(prev.midi)),
                            end = Offset(x1, plot.midiToY(curr.midi)),
                            strokeWidth = trailStroke,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                // 5. Real-time glowing vocal cursor dot on the playhead.
                if (sungMidi != null && sungMidi.isFinite()) {
                    val cursorY = plot.midiToY(holder.smoothedMidi ?: sungMidi)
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
