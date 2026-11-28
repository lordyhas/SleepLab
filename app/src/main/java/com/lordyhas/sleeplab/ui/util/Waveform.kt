package com.lordyhas.sleeplab.ui.util

import java.util.Locale
import kotlin.math.pow
import kotlin.math.sqrt

/** Pure maths behind the clip player's waveform and time labels. */
object Waveform {

    /**
     * Folds a clip's samples into [bars] heights in 0..1: the RMS of each slice, relative to the
     * loudest slice and curved (power 0.6) so quiet breathing still shows next to a loud snore.
     */
    fun bars(samples: ShortArray, bars: Int): FloatArray {
        require(bars > 0)
        val out = FloatArray(bars)
        if (samples.isEmpty()) return out
        for (i in 0 until bars) {
            val from = (i.toLong() * samples.size / bars).toInt()
            val to = ((i + 1).toLong() * samples.size / bars).toInt().coerceAtLeast(from + 1).coerceAtMost(samples.size)
            if (from >= samples.size) continue
            var sum = 0.0
            for (j in from until to) {
                val s = samples[j].toDouble()
                sum += s * s
            }
            out[i] = sqrt(sum / (to - from)).toFloat()
        }
        val max = out.max()
        if (max <= 0f) return out
        for (i in out.indices) out[i] = (out[i] / max).toDouble().pow(0.6).toFloat()
        return out
    }

    /** Position in a clip for a touch at [x] across [width], clamped to the clip. */
    fun seekPosition(x: Float, width: Float, durationMs: Int): Int {
        if (width <= 0f || durationMs <= 0) return 0
        return ((x / width).coerceIn(0f, 1f) * durationMs).toInt()
    }

    /**
     * "0:07", "1:30". Elapsed time counts whole seconds; a total ([round]) is rounded, so a
     * 29.98 s clip reads 0:30.
     */
    fun formatTime(ms: Int, round: Boolean = false): String {
        val s = (ms.coerceAtLeast(0) + if (round) 500 else 0) / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }
}
