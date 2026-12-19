package com.lxpure.music.ui.karaoke

import com.lxpure.music.core.karaoke.midiNoteName
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokePitchCanvasLayoutTest {
    @Test
    fun midiNoteNameMapsStandardNotes() {
        assertEquals("C-1", midiNoteName(0f))
        assertEquals("B2", midiNoteName(47f))
        assertEquals("B3", midiNoteName(59f))
        assertEquals("C4", midiNoteName(60f))
        assertEquals("C♯4", midiNoteName(61f))
        assertEquals("F4", midiNoteName(65f))
        assertEquals("F♯4", midiNoteName(66f))
        assertEquals("G4", midiNoteName(67f))
        assertEquals("A4", midiNoteName(69f))
        assertEquals("G9", midiNoteName(127f))
        assertEquals("C4", midiNoteName(60.4f))
        assertEquals("C♯4", midiNoteName(60.6f))
    }

    @Test
    fun midiNoteNameRejectsInvalidInput() {
        assertNull(midiNoteName(null))
        assertNull(midiNoteName(Float.NaN))
        assertNull(midiNoteName(Float.POSITIVE_INFINITY))
        assertNull(midiNoteName(Float.NEGATIVE_INFINITY))
        assertNull(midiNoteName(-0.01f))
        assertNull(midiNoteName(127.01f))
        assertNull(midiNoteName(128f))
        assertNull(midiNoteName(-1f))
    }

    @Test
    fun noteGutterWidthFitsWidestMeasuredLabelAndIsZeroWhenEmpty() {
        val widths = mapOf("C4" to 24f, "G♯10" to 42f)
        val gutter = pitchNoteGutterWidth(
            noteNames = listOf("C4", "G♯10"),
            leftPadPx = 10f,
            rightGapPx = 6f,
            measureWidthPx = { widths.getValue(it) },
        )
        assertEquals(10f + 42f + 6f, gutter, 1e-4f)
        assertEquals(0f, pitchNoteGutterWidth(emptyList(), 10f, 6f) { widths.getValue(it) }, 1e-4f)
        assertEquals(0f, pitchNoteGutterWidth(listOf(" "), 10f, 6f) { 99f }, 1e-4f)
    }

    @Test
    fun noteLabelSelectionDedupesThinsCollisionsAndPrioritizesCurrentTarget() {
        val candidates = listOf(
            PitchNoteCandidate(60, "C4", 20f),
            PitchNoteCandidate(60, "C4", 20f),
            PitchNoteCandidate(61, "C♯4", 28f),
            PitchNoteCandidate(62, "D4", 41f),
            PitchNoteCandidate(63, "D♯4", 70f),
        )

        val prioritized = selectPitchNoteLabels(
            candidates = candidates,
            plotTop = 10f,
            plotBottom = 100f,
            minSpacing = 16f,
            priorityMidi = 61,
        )
        assertEquals(listOf(61, 63), prioritized.map { it.midi })
        assertEquals(listOf("C♯4", "D♯4"), prioritized.map { it.text })
        assertTrue(abs(prioritized[0].y - 28f) < 1e-4f)

        val regular = selectPitchNoteLabels(
            candidates = candidates,
            plotTop = 10f,
            plotBottom = 100f,
            minSpacing = 16f,
            priorityMidi = null,
        )
        assertEquals(listOf(60, 62, 63), regular.map { it.midi })

        val missingPriority = selectPitchNoteLabels(
            candidates = candidates,
            plotTop = 10f,
            plotBottom = 100f,
            minSpacing = 16f,
            priorityMidi = 69,
        )
        assertEquals(listOf(60, 62, 63), missingPriority.map { it.midi })
    }

    @Test
    fun noteLabelSelectionRespectsViewportBoundsAndEmptyTrack() {
        assertEquals(
            emptyList<PitchNoteLabel>(),
            selectPitchNoteLabels(emptyList(), 0f, 100f, 12f, null),
        )
        val candidates = listOf(
            PitchNoteCandidate(60, "C4", 9.9f),
            PitchNoteCandidate(61, "C♯4", 10f),
            PitchNoteCandidate(62, "D4", 100f),
            PitchNoteCandidate(63, "D♯4", 100.1f),
        )
        val selected = selectPitchNoteLabels(
            candidates = candidates,
            plotTop = 10f,
            plotBottom = 100f,
            minSpacing = 12f,
            priorityMidi = null,
        )
        assertEquals(listOf(61, 62), selected.map { it.midi })
    }

    @Test
    fun plotMappingSharesGutterBetweenBarsPlayheadTrailAndLabels() {
        val plot = pitchCanvasPlot(
            width = 360f,
            height = 180f,
            gutterWidth = 48f,
            padY = 18f,
            usableHeight = 144f,
            minMidi = 50f,
            maxMidi = 68f,
            positionMs = 2_000L,
            windowStartMs = 320L,
            windowEndMs = 6_320L,
        )
        assertEquals(48f, plot.plotLeft, 1e-4f)
        assertEquals(312f, plot.plotWidth, 1e-4f)
        assertEquals(18f, plot.midiToY(68f), 1e-4f)
        assertEquals(162f, plot.midiToY(50f), 1e-4f)
        assertEquals(90f, plot.midiToY(59f), 1e-4f)

        val playheadX = plot.playheadX
        val expectedPlayhead = 48f + 312f * 0.28f
        assertEquals(expectedPlayhead, playheadX, 1e-4f)
        assertEquals(playheadX, plot.timeToX(2_000L), 1e-4f)
        assertTrue(abs(playheadX - 360f * 0.28f) > 1f)

        val barX = plot.timeToX(3_000L)
        val trailX = plot.timeToX(1_000L)
        assertEquals(playheadX + 1_000f * 312f / 6000f, barX, 1e-4f)
        assertEquals(playheadX - 1_000f * 312f / 6000f, trailX, 1e-4f)
        assertEquals(playheadX - 1_680f * 312f / 6000f, plot.timeToX(320L), 1e-4f)
    }
}
