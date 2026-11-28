package com.lordyhas.sleeplab.service.clips

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Makes a clip loud enough to hear. The phone records a bedroom at a very low level (snores peak
 * around −40 dBFS), which is inaudible on a phone speaker, so each clip is scaled so that its loudest
 * sample reaches [TARGET_PEAK]. Peak-based, so nothing clips; the gain is capped at [MAX_GAIN]
 * (+40 dB) so a near-silent clip doesn't turn into loud hiss. Pure.
 */
object ClipGain {
    const val TARGET_PEAK = 29_000 // ≈ −1 dBFS
    const val MAX_GAIN = 100f

    fun gainFor(samples: ShortArray): Float {
        var peak = 0
        for (s in samples) peak = maxOf(peak, abs(s.toInt()))
        if (peak == 0) return 1f
        return (TARGET_PEAK.toFloat() / peak).coerceIn(1f, MAX_GAIN)
    }

    /** A louder copy of [samples]; the input is left untouched. */
    fun normalize(samples: ShortArray): ShortArray {
        val gain = gainFor(samples)
        if (gain == 1f) return samples.copyOf()
        return ShortArray(samples.size) { i ->
            (samples[i] * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }
}
