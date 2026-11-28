package com.lordyhas.sleeplab.ui.components

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.lordyhas.sleeplab.ui.util.Waveform
import java.nio.ByteOrder

/** A clip's waveform [bars] (0..1) and its length. */
class ClipWaveform(val bars: FloatArray, val durationMs: Int)

/** Decodes a clip (AAC `.m4a`) to PCM and folds it into waveform bars. Call off the main thread. */
object ClipWaveformDecoder {

    fun decode(path: String, bars: Int): ClipWaveform? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
            var floatPcm = false
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }

            var samples = ShortArray(16_000 * 32)
            var count = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val out = codec.outputFormat
                        channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        sampleRate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(1)
                        floatPcm = out.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            out.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    outIndex >= 0 -> {
                        val buffer = codec.getOutputBuffer(outIndex)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.order(ByteOrder.nativeOrder())
                        // Keep the first channel only: the clips are mono, this is just a guard
                        if (floatPcm) {
                            val fb = buffer.asFloatBuffer()
                            var i = 0
                            while (i < fb.remaining()) {
                                if (count == samples.size) samples = samples.copyOf(samples.size * 2)
                                samples[count++] = (fb.get(i).coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().toShort()
                                i += channels
                            }
                        } else {
                            val sb = buffer.asShortBuffer()
                            var i = 0
                            while (i < sb.remaining()) {
                                if (count == samples.size) samples = samples.copyOf(samples.size * 2)
                                samples[count++] = sb.get(i)
                                i += channels
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }
            ClipWaveform(Waveform.bars(samples.copyOf(count), bars), (count * 1000L / sampleRate).toInt())
        } catch (e: Exception) {
            Log.w("ClipWaveform", "Cannot decode $path", e)
            null
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }
}
