package com.lordyhas.sleeplab.ui.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WaveformTest {

    @Test
    fun `loudest slice is full height and silence is flat`() {
        val samples = ShortArray(400)
        for (i in 200 until 300) samples[i] = if (i % 2 == 0) 10_000 else -10_000
        val bars = Waveform.bars(samples, 4)
        assertEquals(0f, bars[0], 0f)
        assertEquals(0f, bars[1], 0f)
        assertEquals(1f, bars[2], 1e-6f)
        assertEquals(0f, bars[3], 0f)
    }

    @Test
    fun `quiet parts are lifted by the curve but stay below loud ones`() {
        val samples = ShortArray(200)
        for (i in 0 until 100) samples[i] = 1_000
        for (i in 100 until 200) samples[i] = 10_000
        val bars = Waveform.bars(samples, 2)
        // linear would be 0.1; power 0.6 gives ≈ 0.25
        assertEquals(0.251f, bars[0], 0.01f)
        assertEquals(1f, bars[1], 1e-6f)
    }

    @Test
    fun `empty or silent clips give flat bars`() {
        assertArrayEquals(FloatArray(3), Waveform.bars(ShortArray(0), 3), 0f)
        assertArrayEquals(FloatArray(3), Waveform.bars(ShortArray(50), 3), 0f)
    }

    @Test
    fun `more bars than samples does not crash`() {
        val bars = Waveform.bars(shortArrayOf(100, -100), 5)
        assertEquals(5, bars.size)
        assertTrue(bars.all { it in 0f..1f })
    }

    @Test
    fun `seek position follows the touch and is clamped to the clip`() {
        assertEquals(15_000, Waveform.seekPosition(50f, 100f, 30_000))
        assertEquals(0, Waveform.seekPosition(-20f, 100f, 30_000))
        assertEquals(30_000, Waveform.seekPosition(140f, 100f, 30_000))
        assertEquals(0, Waveform.seekPosition(50f, 0f, 30_000))
    }

    @Test
    fun `times read as minutes and seconds`() {
        assertEquals("0:00", Waveform.formatTime(0))
        assertEquals("0:07", Waveform.formatTime(7_900))
        assertEquals("1:30", Waveform.formatTime(90_000))
        assertEquals("0:29", Waveform.formatTime(29_980))
        assertEquals("0:30", Waveform.formatTime(29_980, round = true))
    }
}
