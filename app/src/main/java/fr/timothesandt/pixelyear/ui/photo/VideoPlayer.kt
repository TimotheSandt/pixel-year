package fr.timothesandt.pixelyear.ui.photo

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.timothesandt.pixelyear.R
import kotlinx.coroutines.delay

/** Lit la vidéo [address], avec le lecteur d'Android : il respecte le sens, le son et le HDR du fichier. */
@Composable
fun VideoPlayer(address: Uri, label: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var duration by remember { mutableIntStateOf(0) }
    var position by rememberSaveable { mutableIntStateOf(0) }
    val view = remember(address) {
        VideoView(context).apply {
            setOnPreparedListener {
                duration = it.duration.coerceAtLeast(0)
                // Montre tout de suite une image, et reprend au même endroit après une rotation.
                seekTo(position.coerceAtLeast(1))
            }
            setOnCompletionListener {
                playing = false
                position = 0
                seekTo(1)
            }
            setOnErrorListener { _, _, _ ->
                failed = true
                playing = false
                true
            }
            setVideoURI(address)
        }
    }
    DisposableEffect(view) { onDispose { view.stopPlayback() } }
    fun pause() {
        if (playing) view.pause()
        playing = false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { pause() }
    LaunchedEffect(playing) {
        while (playing) {
            position = view.currentPosition
            delay(200)
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView({ view }, Modifier.fillMaxSize().semantics { contentDescription = label })
            if (failed) Text(stringResource(R.string.video_failed), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyMedium)
        }
        if (!failed) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = {
                        if (playing) {
                            pause()
                        } else {
                            view.start()
                            playing = true
                        }
                    },
                ) {
                    Icon(
                        painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                        stringResource(if (playing) R.string.video_pause else R.string.video_play),
                        Modifier.size(28.dp),
                    )
                }
                val time = "${position.toLong().clock()} / ${duration.toLong().clock()}"
                SeekBar(position, duration, time, Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    position = it
                    view.seekTo(it)
                }
                Text(time, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Où on en est, à toucher ou à glisser. Le geste ne passe pas à la page d'à côté. */
@Composable
private fun SeekBar(position: Int, duration: Int, time: String, modifier: Modifier, onSeek: (Int) -> Unit) {
    val label = stringResource(R.string.video_position)
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        modifier.height(48.dp)
            .semantics {
                contentDescription = label
                stateDescription = time
                progressBarRangeInfo = ProgressBarRangeInfo(position.toFloat(), 0f..duration.coerceAtLeast(1).toFloat())
                setProgress {
                    onSeek(it.toInt().coerceIn(0, duration))
                    true
                }
            }
            .pointerInput(duration) {
                awaitEachGesture {
                    fun seekTo(x: Float) = seek((x / size.width * duration).toInt().coerceIn(0, duration))
                    val down = awaitFirstDown()
                    down.consume()
                    seekTo(down.position.x)
                    while (true) {
                        val change = awaitPointerEvent().changes.find { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        seekTo(change.position.x)
                    }
                }
            },
    ) {
        val reached = size.width * if (duration > 0) position.toFloat() / duration else 0f
        val width = 4.dp.toPx()
        drawLine(Color.White.copy(alpha = 0.3f), Offset(0f, center.y), Offset(size.width, center.y), width, StrokeCap.Round)
        drawLine(Color.White, Offset(0f, center.y), Offset(reached, center.y), width, StrokeCap.Round)
        drawCircle(Color.White, 8.dp.toPx(), Offset(reached, center.y))
    }
}

/** « 0:07 », « 12:30 » ou « 1:02:05 », à partir de millisecondes. */
internal fun Long.clock(): String {
    val seconds = this / 1000
    val (h, m, s) = Triple(seconds / 3600, seconds / 60 % 60, seconds % 60)
    fun Long.two() = toString().padStart(2, '0')
    return if (h > 0) "$h:${m.two()}:${s.two()}" else "$m:${s.two()}"
}
