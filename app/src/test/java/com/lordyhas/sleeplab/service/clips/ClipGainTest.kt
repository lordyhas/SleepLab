package com.lordyhas.sleeplab.service.clips

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipGainTest {

    @Test
    fun `quiet clip is raised so its peak reaches the target`() {
        val quiet = shortArrayOf(0, 290, -145, 100) // peak 290 → gain 100
        val out = ClipGain.normalize(quiet)
        assertEquals(ClipGain.TARGET_PEAK.toShort(), out[1])
        assertEquals((-14_500).toShort(), out[2])
    }

    @Test
    fun `gain is capped so near silence stays quiet`() {
        val hiss = shortArrayOf(3, -2, 1)
        assertEquals(ClipGain.MAX_GAIN, ClipGain.gainFor(hiss))
        assertEquals(300.toShort(), ClipGain.normalize(hiss)[0])
    }

    @Test
    fun `loud clip and silence are left as they are`() {
        val loud = shortArrayOf(0, 31_000, -20_000)
        assertTrue(ClipGain.normalize(loud).contentEquals(loud))
        assertTrue(ClipGain.normalize(ShortArray(4)).contentEquals(ShortArray(4)))
    }
}
