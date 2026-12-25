package com.lordyhas.sleeplab.ui.screens.sessiondetail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lordyhas.sleeplab.ui.components.QuietBandColor
import com.lordyhas.sleeplab.ui.components.color
import com.lordyhas.sleeplab.ui.components.formatBandDuration
import com.lordyhas.sleeplab.ui.components.labelRes
import com.lordyhas.sleeplab.ui.util.NightTimeline
import com.lordyhas.sleeplab.ui.util.SnoreBand
import java.util.Calendar

/** dB levels are relative and a quiet room reads ~5–10, so the axis follows the night's own range. */
internal fun chartDbRange(values: List<Float>): Pair<Float, Float> {
    if (values.isEmpty()) return 0f to 40f
    val low = (kotlin.math.floor((values.min() - 2f) / 10f) * 10f).coerceAtLeast(0f)
    var high = kotlin.math.ceil((values.max() + 2f) / 10f) * 10f
    if (high - low < 20f) high = low + 20f
    return low to high
}

/** One point of the curve: where it is and the colour of the night there. */
private class CurvePoint(val x: Float, val y: Float, val color: Color)

/** Snoring rises to its level; quiet stays a low line so the eye goes to the snoring. */
private const val QUIET_CAP = 0.16f

/**
 * The whole night at a glance: a smooth curve of the night's loudness, low and slate while quiet,
 * rising and taking the colour of the snoring (green, amber, red) where it happened, with a fill
 * that fades downwards. [markers] (the recordings) are dots on the curve. Touch or slide along it
 * to pick a moment; [onSelect] gets the time under the finger.
 */
@Composable
fun NightIntensityChart(
    timeline: NightTimeline,
    selectedTime: Long?,
    onSelect: (Long) -> Unit,
    modifier: Modifier = Modifier,
    markers: List<Long> = emptyList()
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val gridColor = Color.White.copy(alpha = 0.05f)
    val markerColor = MaterialTheme.colorScheme.primary
    val surface = Color(0xFF0B1022)
    val (minDb, maxDb) = remember(timeline) { chartDbRange(timeline.slots.map { it.level }) }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val start = timeline.startTime
    val span = (timeline.endTime - start).coerceAtLeast(1)

    fun timeAt(x: Float, width: Float): Long = start + (x / width).coerceIn(0f, 1f).times(span).toLong()

    Canvas(
        modifier = modifier
            .pointerInput(timeline) {
                detectTapGestures { currentOnSelect(timeAt(it.x, size.width.toFloat())) }
            }
            .pointerInput(timeline) {
                detectHorizontalDragGestures(
                    onDragStart = { currentOnSelect(timeAt(it.x, size.width.toFloat())) }
                ) { change, _ ->
                    change.consume()
                    currentOnSelect(timeAt(change.position.x, size.width.toFloat()))
                }
            }
    ) {
        val labelHeight = 20.dp.toPx()
        val chartHeight = size.height - labelHeight
        val top = 12.dp.toPx()
        val plotHeight = chartHeight - top
        fun xFor(t: Long) = (t - start).toFloat() / span * size.width
        fun yFor(level: Float, band: SnoreBand): Float {
            val f = ((level - minDb) / (maxDb - minDb)).coerceIn(0.03f, 1f)
            return chartHeight - plotHeight * (if (band == SnoreBand.QUIET) f.coerceAtMost(QUIET_CAP) else f)
        }

        // Faint guides
        listOf(0.4f, 0.75f).forEach { f ->
            val y = chartHeight - plotHeight * f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        }

        // About one point every 3.5 dp: smooth, yet a 1 min stretch of snoring still shows
        val buckets = timeline.buckets((size.width / 3.5.dp.toPx()).toInt().coerceAtLeast(2))
        if (buckets.isEmpty()) return@Canvas
        val points = buckets.map { slot ->
            CurvePoint(
                x = (xFor(slot.startTime) + xFor(slot.endTime)) / 2f,
                y = yFor(slot.level, slot.band),
                color = if (slot.band == SnoreBand.QUIET) QuietBandColor else slot.band.color()
            )
        }.let { listOf(CurvePoint(0f, it.first().y, it.first().color)) + it + CurvePoint(size.width, it.last().y, it.last().color) }

        // Midpoint quadratic smoothing: soft curve that never overshoots the data
        val line = Path().apply {
            moveTo(points[0].x, points[0].y)
            for (i in 1 until points.size - 1) {
                val mx = (points[i].x + points[i + 1].x) / 2f
                val my = (points[i].y + points[i + 1].y) / 2f
                quadraticTo(points[i].x, points[i].y, mx, my)
            }
            lineTo(points.last().x, points.last().y)
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, chartHeight)
            lineTo(0f, chartHeight)
            close()
        }
        // Colour follows the night along x; neighbouring bands blend into each other
        val stops = points.map { (it.x / size.width).coerceIn(0f, 1f) to it.color }.toTypedArray()
        val alongNight = Brush.horizontalGradient(*stops, startX = 0f, endX = size.width)

        // Fill, faded towards the bottom through a mask on its own layer
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(0f, 0f, size.width, chartHeight), Paint())
            drawPath(fill, alongNight, alpha = 0.28f)
            drawRect(
                Brush.verticalGradient(0f to Color.Black, 0.85f to Color.Transparent, startY = top, endY = chartHeight),
                size = Size(size.width, chartHeight),
                blendMode = BlendMode.DstIn
            )
            canvas.restore()
        }
        drawPath(line, alongNight, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))

        fun curveYAt(x: Float): Float {
            val i = points.indexOfFirst { it.x >= x }
            if (i <= 0) return points.first().y
            val a = points[i - 1]
            val b = points[i]
            val t = if (b.x > a.x) (x - a.x) / (b.x - a.x) else 0f
            return a.y + (b.y - a.y) * t
        }
        fun colorAt(x: Float): Color = points.minBy { kotlin.math.abs(it.x - x) }.color

        // Recordings: small rings on the curve
        markers.forEach { t ->
            val x = xFor(t)
            val y = curveYAt(x)
            drawCircle(colorAt(x), radius = 4.dp.toPx(), center = Offset(x, y))
            drawCircle(surface, radius = 2.dp.toPx(), center = Offset(x, y))
        }

        // Hour ticks, thinned on long nights so the labels never touch
        val cal = Calendar.getInstance().apply {
            timeInMillis = start
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.HOUR_OF_DAY, 1)
        }
        val hours = (span / 3_600_000L).toInt()
        val step = when { hours > 10 -> 3; hours > 5 -> 2; else -> 1 }
        while (cal.timeInMillis < timeline.endTime) {
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            if (hour % step == 0) {
                val x = xFor(cal.timeInMillis)
                val label = textMeasurer.measure("%02d:00".format(hour), labelStyle)
                val lx = (x - label.size.width / 2f).coerceIn(0f, size.width - label.size.width)
                drawText(label, topLeft = Offset(lx, chartHeight + 4.dp.toPx()))
            }
            cal.add(Calendar.HOUR_OF_DAY, 1)
        }

        // Selected moment: a soft line and a dot riding the curve
        if (selectedTime != null) {
            val x = xFor(selectedTime)
            val y = curveYAt(x)
            drawLine(
                markerColor.copy(alpha = 0.6f), Offset(x, 0f), Offset(x, chartHeight),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            )
            drawCircle(markerColor.copy(alpha = 0.25f), radius = 10.dp.toPx(), center = Offset(x, y))
            drawCircle(markerColor, radius = 5.dp.toPx(), center = Offset(x, y))
            drawCircle(surface, radius = 2.5.dp.toPx(), center = Offset(x, y))
        }
    }
}

/** Colour key with the time spent in each band. */
@Composable
fun BandLegend(timeline: NightTimeline, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SnoreBand.entries.forEach { band ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 4.dp, height = 28.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .drawBehind { drawRect(band.color()) }
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        stringResource(band.labelRes()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatBandDuration(timeline.bandSeconds[band] ?: 0L),
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        }
    }
}

/** Shared height so the chart card keeps its size while data loads. */
val NightChartHeight = 220.dp
internal val ChartPlaceholderModifier = Modifier.fillMaxWidth().height(NightChartHeight)
