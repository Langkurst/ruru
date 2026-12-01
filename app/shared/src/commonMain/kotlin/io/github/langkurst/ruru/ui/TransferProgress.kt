package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.transfer.Readout
import io.github.langkurst.ruru.app.transfer.SmoothProgress
import io.github.langkurst.ruru.app.transfer.TimeLeft
import io.github.langkurst.ruru.app.transfer.TimeUnitKind
import io.github.langkurst.ruru.app.transfer.TransferReadout
import io.github.langkurst.ruru.app.transfer.TransferText
import io.github.langkurst.ruru.ui.res.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource
import kotlin.time.TimeSource

/**
 * The one progress display for a download: the bar, "12.3 of 22.0 MB", the speed and the time left. Ruru's own
 * update and the Equalizer APO download both use it.
 *
 * The bar is drawn on every frame (it asks for the next frame itself) and eases toward the real fraction with
 * [SmoothProgress.step], so it looks the same at 60 and at 240 Hz, never jumps when bytes arrive in bursts and never
 * goes back. With reduced motion it shows the real fraction as it is. The speed and time left are an average over about a
 * second and change at most four times a second. A bar that has caught up sleeps: no frames are asked for until the
 * real fraction moves again.
 *
 * [doneBytes] and [totalBytes] give the sizes and speed (leave them -1 when not known); [fraction] is used for the bar
 * when they are not known.
 */
@Composable
fun TransferProgress(doneBytes: Long, totalBytes: Long, fraction: Float, modifier: Modifier = Modifier) {
    val c = Ruru.colors
    val reduce = LocalReduceMotion.current
    val sized = totalBytes > 0 && doneBytes >= 0
    val real = (if (sized) doneBytes.toFloat() / totalBytes else fraction).coerceIn(0f, 1f)
    val latest by rememberUpdatedState(real)
    val shown = remember { mutableFloatStateOf(real) }

    LaunchedEffect(reduce) {
        if (reduce) {
            // The real fraction as it is, though still never backwards.
            snapshotFlow { latest }.collect { shown.floatValue = maxOf(shown.floatValue, it) }
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        while (true) {
            if (shown.floatValue >= latest) {
                // Caught up: sleep until the real fraction moves, asking for no frames meanwhile.
                snapshotFlow { latest }.first { it > shown.floatValue }
                last = withFrameNanos { it }
                continue
            }
            withFrameNanos { now ->
                shown.floatValue = SmoothProgress.step(shown.floatValue, latest, (now - last) / 1e9)
                last = now
            }
        }
    }

    val latestDone by rememberUpdatedState(doneBytes)
    val latestTotal by rememberUpdatedState(totalBytes)
    val readoutMaker = remember { TransferReadout() }
    var readout by remember { mutableStateOf(Readout(null, null)) }
    LaunchedEffect(sized) {
        if (!sized) return@LaunchedEffect
        val clock = TimeSource.Monotonic.markNow()
        while (true) {
            val r = readoutMaker.update(clock.elapsedNow().inWholeNanoseconds, latestDone, latestTotal)
            if (r !== readout) readout = r
            delay(READOUT_POLL_MS)
        }
    }

    val decimal = stringResource(Res.string.transfer_decimal)
    val percent = (real * 100).toInt().coerceIn(0, 100)
    val amount = if (sized) {
        val unit = TransferText.unitFor(totalBytes)
        stringResource(Res.string.transfer_of, TransferText.number(doneBytes, unit, decimal), TransferText.number(totalBytes, unit, decimal), unit)
    } else {
        null
    }
    val track = c.ink4.copy(alpha = 0.4f)
    val fill = c.ink
    val corner = with(LocalDensity.current) { 2.dp.toPx() }
    Column(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            progressBarRangeInfo = ProgressBarRangeInfo(real, 0f..1f)
            stateDescription = if (amount != null) "$percent%, $amount" else "$percent%"
        },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(4.dp)) {
            val radius = CornerRadius(corner, corner)
            drawRoundRect(track, size = size, cornerRadius = radius)
            val width = size.width * shown.floatValue.coerceIn(0f, 1f)
            if (width > 0f) drawRoundRect(fill, size = Size(width, size.height), cornerRadius = CornerRadius(minOf(corner, width / 2), corner))
        }
        if (amount != null) {
            val figures = Ruru.type.small.copy(fontFeatureSettings = "tnum")
            Row(Modifier.fillMaxWidth()) {
                Txt(amount, figures, c.ink2, Modifier.weight(1f), maxLines = 1)
                readout.bytesPerSecond?.let { Txt(TransferText.speed(it, decimal), figures, c.ink2, maxLines = 1) }
            }
            readout.timeLeft?.let { Txt(timeLeftText(it), figures, c.ink3, maxLines = 1) }
        }
    }
}

@Composable
private fun timeLeftText(t: TimeLeft): String = stringResource(
    when (t.unit) {
        TimeUnitKind.SECONDS -> Res.string.transfer_left_seconds
        TimeUnitKind.MINUTES -> Res.string.battery_left_minutes
        TimeUnitKind.HOURS -> Res.string.battery_left_hours
    },
    t.value,
)

/** How often the speed readout is offered new byte counts; it passes on a new reading at most four times a second. */
private const val READOUT_POLL_MS = 100L
