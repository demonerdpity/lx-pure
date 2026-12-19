package com.lxpure.music

import com.lxpure.music.core.musicsdk.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class WordLyricsParserTest {

    @Test
    fun parseYrcLinesKeepsWordTimings() {
        val yrc = """
            {"t":0,"c":[{"tx":"作词: Test"}]}
            [1230,2000](1230,500,0)Hello (1730,600,0)World
            [4500,1500](4500,800,0)Second
        """.trimIndent()

        val parsed = LrcParser.parse(yrc)

        assertEquals(2, parsed.lines.size)
        val first = parsed.lines[0]
        assertEquals(1230L, first.timeMs)
        assertEquals("Hello World", first.text)
        assertEquals(2, first.words.size)
        assertEquals(1230L, first.words[0].startMs)
        assertEquals(500L, first.words[0].durationMs)
        assertEquals("Hello ", first.words[0].text)
        assertEquals(1730L, first.words[1].startMs)
        assertEquals(600L, first.words[1].durationMs)
        assertEquals("World", first.words[1].text)

        val second = parsed.lines[1]
        assertEquals(4500L, second.timeMs)
        assertEquals(1, second.words.size)
        assertEquals(4500L, second.words[0].startMs)
        assertEquals(800L, second.words[0].durationMs)
    }

    @Test
    fun parseYrcRespectsOffsetForLineAndWords() {
        val parsed = LrcParser.parse("[offset:300]\n[1230,1000](1230,200,0)Hi")

        assertEquals(1, parsed.lines.size)
        assertEquals(930L, parsed.lines[0].timeMs)
        assertEquals(1, parsed.lines[0].words.size)
        assertEquals(930L, parsed.lines[0].words[0].startMs)
        assertEquals(200L, parsed.lines[0].words[0].durationMs)
    }

    @Test
    fun decryptKrcAndParseWordTimings() {
        val plain = """
            [1000,2000]<0,400,0>Hello <400,600,0>World
            [3500,1200]<0,300,0>Next <300,500,0>line
        """.trimIndent()
        val encrypted = encryptKrc(plain)

        val decrypted = LrcParser.decryptKrc(encrypted)
        assertNotNull(decrypted)
        assertEquals(plain, decrypted)

        val parsed = LrcParser.parseKrc(decrypted!!)
        assertEquals(2, parsed.lines.size)
        val first = parsed.lines[0]
        assertEquals(1000L, first.timeMs)
        assertEquals("Hello World", first.text)
        assertEquals(2, first.words.size)
        assertEquals(1000L, first.words[0].startMs)
        assertEquals(400L, first.words[0].durationMs)
        assertEquals("Hello ", first.words[0].text)
        assertEquals(1400L, first.words[1].startMs)
        assertEquals(600L, first.words[1].durationMs)
        assertEquals("World", first.words[1].text)

        val second = parsed.lines[1]
        assertEquals(3500L, second.timeMs)
        assertEquals("Next line", second.text)
        assertEquals(3500L, second.words[0].startMs)
        assertEquals(3800L, second.words[1].startMs)
    }

    @Test
    fun decryptKrcRejectsInvalidInput() {
        assertNull(LrcParser.decryptKrc(ByteArray(0)))
        assertNull(LrcParser.decryptKrc("lrc1xxxx".toByteArray(Charsets.US_ASCII)))
        assertNull(LrcParser.decryptKrc("krc1notzlib".toByteArray(Charsets.US_ASCII)))
        assertTrue(LrcParser.parseKrc("").isEmpty)
    }

    @Test
    fun parseQishuiAngleWordTags() {
        val qishuiLrc = """
            [45410,5900]<0,510,0>Cold <510,340,0>rain <850,850,0>fell
            [01:02.50]<0,200,0>Rock &lt;Live>
        """.trimIndent()

        val parsed = LrcParser.parse(qishuiLrc)
        assertEquals(2, parsed.lines.size)

        val first = parsed.lines[0]
        assertEquals(45_410L, first.timeMs)
        assertEquals("Cold rain fell", first.text)
        assertEquals(3, first.words.size)
        assertEquals(45_410L, first.words[0].startMs)
        assertEquals(510L, first.words[0].durationMs)
        assertEquals("Cold ", first.words[0].text)
        assertEquals(45_920L, first.words[1].startMs)
        assertEquals(340L, first.words[1].durationMs)
        assertEquals("rain ", first.words[1].text)
        assertEquals(46_260L, first.words[2].startMs)
        assertEquals(850L, first.words[2].durationMs)
        assertEquals("fell", first.words[2].text)

        val second = parsed.lines[1]
        assertEquals(62_500L, second.timeMs)
        assertEquals("Rock <Live>", second.text)
        assertEquals(1, second.words.size)
        assertEquals(62_500L, second.words[0].startMs)
        assertEquals(200L, second.words[0].durationMs)
        assertEquals("Rock <Live>", second.words[0].text)
    }

    @Test
    fun parseQishuiTwoFieldWordTagOnRegularTimestamp() {
        val parsed = LrcParser.parse("[00:01.00]<0,200>Hello<200,300> World")

        assertEquals(1, parsed.lines.size)
        val line = parsed.lines[0]
        assertEquals(1000L, line.timeMs)
        assertEquals("Hello World", line.text)
        assertEquals(2, line.words.size)
        assertEquals(1000L, line.words[0].startMs)
        assertEquals(200L, line.words[0].durationMs)
        assertEquals("Hello", line.words[0].text)
        assertEquals(1200L, line.words[1].startMs)
        assertEquals(300L, line.words[1].durationMs)
        assertEquals(" World", line.words[1].text)
    }

    @Test
    fun plainLrcAndTranslationRemainBackwardCompatible() {
        val lrc = """
            [00:01.50]First line
            [00:05.20]Second line
        """.trimIndent()
        val trans = """
            [00:01.55]第一句
            [00:05.25]第二句
        """.trimIndent()

        val parsed = LrcParser.parse(lrc, trans)

        assertEquals(2, parsed.lines.size)
        assertTrue(parsed.hasTranslation)
        assertEquals("First line", parsed.lines[0].text)
        assertEquals("第一句", parsed.lines[0].translation)
        assertEquals("第二句", parsed.lines[1].translation)
        assertTrue(parsed.lines.all { it.words.isEmpty() })
    }

    private fun encryptKrc(plain: String): ByteArray {
        val deflater = Deflater()
        val compressed = ByteArrayOutputStream()
        try {
            deflater.setInput(plain.toByteArray(Charsets.UTF_8))
            deflater.finish()
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count > 0) compressed.write(buf, 0, count)
            }
        } finally {
            deflater.end()
        }
        val key = byteArrayOf(
            64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45,
            206.toByte(), 210.toByte(), 110, 105
        )
        val out = ByteArrayOutputStream()
        out.write("krc1".toByteArray(Charsets.US_ASCII))
        val raw = compressed.toByteArray()
        for (i in raw.indices) {
            val keyByte = key[i % key.size].toInt() and 0xFF
            out.write(((raw[i].toInt() and 0xFF) xor keyByte) and 0xFF)
        }
        return out.toByteArray()
    }
}
