package com.lxpure.music.core.musicsdk

import com.lxpure.music.domain.model.LyricLine
import com.lxpure.music.domain.model.LyricWord
import com.lxpure.music.domain.model.ParsedLyrics
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import kotlin.math.abs

object LrcParser {
    private const val MAX_KRC_OUTPUT_BYTES = 16 * 1024 * 1024
    private val krcKey = byteArrayOf(
        64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45,
        206.toByte(), 210.toByte(), 110, 105
    )
    private val timeTagRegex = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d+))?]")
    private val offsetTagRegex = Regex("^\\[offset:([+-]?\\d+)]$", RegexOption.IGNORE_CASE)
    private val yrcLineRegex = Regex("^\\[(\\d+),(-?\\d+)]")
    private val yrcWordRegex = Regex("\\(-?\\d+,-?\\d+(?:,-?\\d+)?\\)")
    private val qishuiWordRegex = Regex("<-?\\d+,-?\\d+(?:,-?\\d+)?>")
    private val yrcWordTagRegex = Regex("\\((-?\\d+),(-?\\d+)(?:,-?\\d+)?\\)")
    private val angleWordTagRegex = Regex("<(-?\\d+),(-?\\d+)(?:,-?\\d+)?>")

    fun parse(rawLrc: String?, rawTranslation: String? = null): ParsedLyrics {
        val (primary, primaryOffsetMs) = parseSingle(rawLrc)
        if (primary.isEmpty()) return ParsedLyrics()

        // Inherit primary [offset:] when translation track omits its own [offset:] tag
        val (rawTranslations, _) = parseSingle(rawTranslation, defaultOffsetMs = primaryOffsetMs)
        val translations = rawTranslations
            .filter { it.text.isNotBlank() && it.text != "//" }
        if (translations.isEmpty()) {
            return ParsedLyrics(lines = primary, hasTranslation = false)
        }

        // 1-to-1 nearest timestamp matching prevents a single translation line from bleeding onto neighbors
        val usedTransIndices = HashSet<Int>()
        val merged = primary.map { line ->
            var bestIdx = -1
            var bestDiff = Long.MAX_VALUE
            for (i in translations.indices) {
                if (i in usedTransIndices) continue
                val diff = abs(translations[i].timeMs - line.timeMs)
                if (diff <= 450L && diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            val matchedText = if (bestIdx >= 0) {
                usedTransIndices.add(bestIdx)
                translations[bestIdx].text
            } else {
                null
            }
            line.copy(translation = matchedText)
        }
        return ParsedLyrics(
            lines = merged,
            hasTranslation = merged.any { !it.translation.isNullOrBlank() }
        )
    }

    fun decryptKrc(raw: ByteArray): String? {
        if (raw.size < 4) return null
        if (raw[0] != 'k'.code.toByte() || raw[1] != 'r'.code.toByte() ||
            raw[2] != 'c'.code.toByte() || raw[3] != '1'.code.toByte()
        ) {
            return null
        }
        return runCatching {
            val payload = ByteArray(raw.size - 4)
            for (i in payload.indices) {
                val keyByte = krcKey[i % krcKey.size].toInt() and 0xFF
                payload[i] = (((raw[i + 4].toInt() and 0xFF) xor keyByte) and 0xFF).toByte()
            }
            val inflater = Inflater()
            try {
                inflater.setInput(payload)
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (!inflater.finished()) {
                    val count = inflater.inflate(buf)
                    if (count > 0) {
                        if (out.size() + count > MAX_KRC_OUTPUT_BYTES) return null
                        out.write(buf, 0, count)
                    } else if (inflater.needsInput() || inflater.needsDictionary() || inflater.finished()) {
                        break
                    } else {
                        break
                    }
                }
                if (!inflater.finished()) return null
                String(out.toByteArray(), Charsets.UTF_8)
            } finally {
                inflater.end()
            }
        }.getOrNull()
    }

    fun parseKrc(decrypted: String): ParsedLyrics {
        if (decrypted.isBlank()) return ParsedLyrics()
        val cleaned = decrypted.removePrefix("\uFEFF").replace("\r", "")
        val result = mutableListOf<LyricLine>()

        cleaned.lineSequence().forEach { rawLine ->
            val line = rawLine.removePrefix("\uFEFF").trim()
            if (line.isEmpty() || line.startsWith("{\"")) return@forEach

            val lineMatch = yrcLineRegex.find(line) ?: return@forEach
            val lineStartMs = lineMatch.groupValues[1].toLongOrNull() ?: return@forEach
            val content = line.substring(lineMatch.range.last + 1)
            val (text, words) = parseWordSegments(
                content = content,
                tagRegex = angleWordTagRegex,
                absoluteTags = false,
                lineTimeMs = lineStartMs
            )
            if (text.isNotEmpty()) {
                result.add(LyricLine(timeMs = lineStartMs, text = text, words = words))
            }
        }
        return ParsedLyrics(lines = result.sortedBy { it.timeMs })
    }

    private fun parseSingle(raw: String?, defaultOffsetMs: Long = 0L): Pair<List<LyricLine>, Long> {
        if (raw.isNullOrBlank()) return emptyList<LyricLine>() to defaultOffsetMs
        val cleanedRaw = raw.removePrefix("\uFEFF").replace("\r", "")
        val result = mutableListOf<LyricLine>()
        var offsetMs = defaultOffsetMs

        cleanedRaw.lineSequence().forEach { rawLine ->
            val line = rawLine.removePrefix("\uFEFF").trim()
            if (line.isEmpty() || line.startsWith("{\"")) return@forEach

            val offsetMatch = offsetTagRegex.matchEntire(line)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            // Support NetEase YRC `[startMs,duration](word...)` and Qishui `[startMs,duration]<word...>` lines
            val yrcMatch = yrcLineRegex.find(line)
            if (yrcMatch != null) {
                val rawTimeMs = yrcMatch.groupValues[1].toLongOrNull() ?: return@forEach
                val timeMs = (rawTimeMs - offsetMs).coerceAtLeast(0L)
                val content = line.substring(yrcMatch.range.last + 1)
                val (text, words) = if (yrcWordRegex.containsMatchIn(content)) {
                    parseWordSegments(
                        content = content,
                        tagRegex = yrcWordTagRegex,
                        absoluteTags = true,
                        lineTimeMs = timeMs,
                        offsetMs = offsetMs
                    )
                } else {
                    parseWordSegments(
                        content = content,
                        tagRegex = angleWordTagRegex,
                        absoluteTags = false,
                        lineTimeMs = timeMs
                    )
                }
                if (text.isNotEmpty()) {
                    result.add(LyricLine(timeMs = timeMs, text = text, words = words))
                }
                return@forEach
            }

            val matches = timeTagRegex.findAll(line).toList()
            if (matches.isEmpty()) return@forEach

            val content = line.replace(timeTagRegex, "")
            val hasWordTags = qishuiWordRegex.containsMatchIn(content)

            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = m.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val shifted = (min * 60_000L + sec * 1_000L + ms - offsetMs).coerceAtLeast(0L)
                val (text, words) = if (hasWordTags) {
                    parseWordSegments(
                        content = content,
                        tagRegex = angleWordTagRegex,
                        absoluteTags = false,
                        lineTimeMs = shifted
                    )
                } else {
                    FormatUtils.decodeHtml(content.replace(qishuiWordRegex, "").trim()) to emptyList<LyricWord>()
                }
                if (text.isEmpty()) return@forEach
                result.add(LyricLine(timeMs = shifted, text = text, words = words))
            }
        }

        return result.sortedBy { it.timeMs } to offsetMs
    }

    private fun parseWordSegments(
        content: String,
        tagRegex: Regex,
        absoluteTags: Boolean,
        lineTimeMs: Long,
        offsetMs: Long = 0L
    ): Pair<String, List<LyricWord>> {
        val plainText = FormatUtils.decodeHtml(
            content.replace(yrcWordRegex, "")
                .replace(qishuiWordRegex, "")
                .trim()
        )
        val matches = tagRegex.findAll(content).toList()
        if (matches.isEmpty()) return plainText to emptyList()

        val words = mutableListOf<LyricWord>()
        matches.forEachIndexed { index, match ->
            val rawEnd = if (index + 1 < matches.size) matches[index + 1].range.first else content.length
            val rawText = content.substring(match.range.last + 1, rawEnd)
            val wordText = decodePreservingWhitespace(rawText)
            if (wordText.isNotEmpty()) {
                val tagStart = match.groupValues[1].toLongOrNull() ?: 0L
                val durationMs = (match.groupValues[2].toLongOrNull() ?: 0L).coerceAtLeast(0L)
                val startMs = if (absoluteTags) {
                    (tagStart - offsetMs).coerceAtLeast(0L)
                } else {
                    (lineTimeMs + tagStart).coerceAtLeast(0L)
                }
                words.add(LyricWord(startMs = startMs, durationMs = durationMs, text = wordText))
            }
        }
        return plainText to words
    }

    private fun decodePreservingWhitespace(raw: String): String {
        if (raw.isBlank()) return raw
        val start = raw.indexOfFirst { !it.isWhitespace() }
        val end = raw.indexOfLast { !it.isWhitespace() } + 1
        return raw.substring(0, start) +
            FormatUtils.decodeHtml(raw.substring(start, end)) +
            raw.substring(end)
    }
}
