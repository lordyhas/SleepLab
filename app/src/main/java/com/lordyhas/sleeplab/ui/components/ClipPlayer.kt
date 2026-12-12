package com.lordyhas.sleeplab.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Build
import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lordyhas.sleeplab.R
import com.lordyhas.sleeplab.ui.util.Waveform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Plays snore clips, one at a time: starting a clip releases the previous one. The clip last
 * played stays loaded ([activePath]) while paused, so it keeps its position and can be resumed
 * or scrubbed.
 */
class ClipPlayer {
    var activePath by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set

    /** Waveform per clip, decoded once per screen visit. */
    internal val waveforms = mutableStateMapOf<String, ClipWaveform>()

    private var player: MediaPlayer? = null

    /** Play [path], or pause / resume it when it is the clip already loaded. */
    fun toggle(path: String) {
        val current = player
        if (path == activePath && current != null) {
            if (isPlaying) pause() else {
                current.start()
                isPlaying = true
            }
            return
        }
        if (load(path)) {
            player?.start()
            isPlaying = true
        }
    }

    fun pause() {
        if (!isPlaying) return
        tick()
        player?.pause()
        isPlaying = false
    }

    /** Moves [path] to [ms], loading it (paused) if another clip was loaded. */
    fun seekTo(path: String, ms: Int) {
        if (path != activePath && !load(path)) return
        val p = player ?: return
        val target = ms.coerceIn(0, durationMs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            p.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
        } else {
            p.seekTo(target)
        }
        positionMs = target
    }

    /** Refreshes [positionMs] from the player; called every frame while playing. */
    fun tick() {
        val p = player ?: return
        if (isPlaying) positionMs = p.currentPosition.coerceIn(0, durationMs)
    }

    fun release() {
        player?.release()
        player = null
        activePath = null
        isPlaying = false
        positionMs = 0
        durationMs = 0
    }

    private fun load(path: String): Boolean {
        release()
        return try {
            val p = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(path)
                setOnCompletionListener {
                    this@ClipPlayer.isPlaying = false
                    this@ClipPlayer.positionMs = this@ClipPlayer.durationMs
                }
                setOnErrorListener { _, what, extra ->
                    Log.w("ClipPlayer", "Playback error $what/$extra on $path")
                    release()
                    true
                }
                prepare()
            }
            player = p
            activePath = path
            durationMs = p.duration.coerceAtLeast(0)
            positionMs = 0
            true
        } catch (e: Exception) {
            Log.w("ClipPlayer", "Cannot play $path", e)
            release()
            false
        }
    }
}

/**
 * A [ClipPlayer] for the screen: its position follows playback frame by frame, it pauses when
 * the app goes to the background and is released when the composable leaves the screen.
 */
@Composable
fun rememberClipPlayer(): ClipPlayer {
    val player = remember { ClipPlayer() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) {
            withFrameMillis { }
            player.tick()
        }
    }
    return player
}

private const val WAVEFORM_BARS = 56

/**
 * The player of one clip: play / pause, its waveform with the part played in [color] and a
 * progress head, elapsed and total time. Tap or drag across the waveform to seek; seeking a
 * clip that is not loaded loads it paused, so a later part can be picked before playing.
 */
@Composable
fun ClipPlayerView(
    player: ClipPlayer,
    path: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val isActive = player.activePath == path
    val isPlaying = isActive && player.isPlaying
    val wave = player.waveforms[path]
    val duration = if (isActive && player.durationMs > 0) player.durationMs else wave?.durationMs ?: 0
    var scrubMs by remember(path) { mutableStateOf<Int?>(null) }
    val position = scrubMs ?: if (isActive) player.positionMs else 0
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    // Played part and head show once the clip has been started or scrubbed
    val showProgress = isActive || scrubMs != null

    LaunchedEffect(path) {
        if (player.waveforms[path] == null) {
            withContext(Dispatchers.Default) { ClipWaveformDecoder.decode(path, WAVEFORM_BARS) }
                ?.let { player.waveforms[path] = it }
        }
    }

    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(
            onClick = { player.toggle(path) },
            modifier = Modifier.size(40.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = color.copy(alpha = 0.16f),
                contentColor = color
            )
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(if (isPlaying) R.string.pause_clip else R.string.play_clip)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            val positionLabel = stringResource(R.string.clip_position)
            val elapsed = Waveform.formatTime(position)
            val total = if (duration > 0) Waveform.formatTime(duration, round = true) else "–:––"
            val timeLabel = stringResource(R.string.clip_time_of, elapsed, total)
            val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
            val head = MaterialTheme.colorScheme.onSurface
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .pointerInput(path, duration) {
                        detectTapGestures { offset ->
                            if (duration > 0) {
                                player.seekTo(path, Waveform.seekPosition(offset.x, size.width.toFloat(), duration))
                            } else {
                                player.toggle(path)
                            }
                        }
                    }
                    .pointerInput(path, duration) {
                        if (duration <= 0) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = { scrubMs = Waveform.seekPosition(it.x, size.width.toFloat(), duration) },
                            onDragEnd = {
                                scrubMs?.let { player.seekTo(path, it) }
                                scrubMs = null
                            },
                            onDragCancel = { scrubMs = null },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                scrubMs = Waveform.seekPosition(change.position.x, size.width.toFloat(), duration)
                            }
                        )
                    }
                    .semantics {
                        contentDescription = positionLabel
                        stateDescription = timeLabel
                        progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                        if (duration > 0) {
                            setProgress { value ->
                                player.seekTo(path, (value.coerceIn(0f, 1f) * duration).toInt())
                                true
                            }
                        }
                    }
            ) {
                val n = WAVEFORM_BARS
                val slot = size.width / n
                val barWidth = slot * 0.55f
                val minHeight = 2.dp.toPx()
                val headX = progress * size.width
                for (i in 0 until n) {
                    val level = wave?.bars?.getOrNull(i) ?: 0f
                    val h = (level * size.height).coerceAtLeast(minHeight)
                    val x = i * slot + (slot - barWidth) / 2
                    drawRoundRect(
                        color = if (showProgress && x + barWidth / 2 <= headX) color else track,
                        topLeft = Offset(x, (size.height - h) / 2),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2)
                    )
                }
                if (showProgress) {
                    val w = 2.dp.toPx()
                    drawRoundRect(
                        color = head,
                        topLeft = Offset((headX - w / 2).coerceIn(0f, size.width - w), 0f),
                        size = Size(w, size.height),
                        cornerRadius = CornerRadius(w / 2)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    elapsed,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (showProgress) color else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                Text(
                    total,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
