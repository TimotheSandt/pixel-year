package fr.timothesandt.pixelyear.ui.sleep

import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.domain.Score
import fr.timothesandt.pixelyear.domain.SleepScore
import fr.timothesandt.pixelyear.domain.SleepSession
import fr.timothesandt.pixelyear.domain.SleepStageKind
import fr.timothesandt.pixelyear.ui.components.BackHeader
import fr.timothesandt.pixelyear.ui.dayAndMonth
import fr.timothesandt.pixelyear.ui.label
import fr.timothesandt.pixelyear.ui.theme.PixelYearTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Tout ce que Santé Connect donne sur les dernières nuits, tel quel, pour vérifier avec une vraie montre. */
@Composable
fun SleepDataScreen(onBack: () -> Unit) {
    val model = sleepViewModel()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.load() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackHeader(R.string.sleep_data_title, onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp)) {
            Paragraph(R.string.sleep_data_intro)
            when (val reading = model.reading) {
                SleepReading.Loading -> Unit
                SleepReading.Failed -> Paragraph(R.string.sleep_data_failed)
                is SleepReading.Found -> {
                    if (reading.sessions.isEmpty()) Paragraph(R.string.sleep_data_empty)
                    reading.sessions.forEach { Session(it, used = it == reading.used) }
                }
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Session(session: SleepSession, used: Boolean) {
    val none = stringResource(R.string.sleep_data_none)
    Text(
        session.end.atZone(ZoneId.systemDefault()).toLocalDate().dayAndMonth(),
        Modifier.padding(top = 20.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    if (used) {
        Text(
            stringResource(R.string.sleep_data_used, Score.format(SleepScore.of(session))),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
        )
    }
    Line(R.string.sleep_data_source, sourceName(session.source))
    Line(R.string.sleep_data_device, session.device ?: none)
    Line(R.string.sleep_data_start, session.start.label())
    Line(R.string.sleep_data_end, session.end.label())
    Line(R.string.sleep_data_duration, session.duration.label())
    Line(R.string.sleep_data_name, session.title ?: none)
    Line(R.string.sleep_data_notes, session.notes ?: none)
    Line(R.string.sleep_data_modified, session.lastModified?.label() ?: none)
    if (session.stages.isEmpty()) {
        Line(R.string.sleep_data_stages, none)
    } else {
        Line(R.string.sleep_data_stages, "${session.stages.size}")
        SleepStageKind.entries.forEach { kind ->
            val stages = session.stages.filter { it.kind == kind }
            if (stages.isEmpty()) return@forEach
            Line(kind.label, stages.fold(Duration.ZERO) { total, stage -> total + stage.duration }.label())
        }
    }
    HorizontalDivider(Modifier.padding(top = 14.dp), color = PixelYearTheme.colors.line)
}

@Composable
private fun Line(@StringRes name: Int, value: String) = Column(
    Modifier.padding(top = 8.dp).semantics(mergeDescendants = true) {},
) {
    Text(stringResource(name), color = PixelYearTheme.colors.mutedText, style = MaterialTheme.typography.bodySmall)
    Text(value, style = MaterialTheme.typography.bodyMedium)
}

private fun Instant.label(): String =
    atZone(ZoneId.systemDefault()).run { "${toLocalDate().dayAndMonth()}, ${toLocalTime().label()}" }

private val SleepStageKind.label: Int
    @StringRes get() = when (this) {
        SleepStageKind.LIGHT -> R.string.sleep_stage_light
        SleepStageKind.DEEP -> R.string.sleep_stage_deep
        SleepStageKind.REM -> R.string.sleep_stage_rem
        SleepStageKind.SLEEPING -> R.string.sleep_stage_sleeping
        SleepStageKind.AWAKE -> R.string.sleep_stage_awake
        SleepStageKind.OUT_OF_BED -> R.string.sleep_stage_out_of_bed
        SleepStageKind.UNKNOWN -> R.string.sleep_stage_unknown
    }

/** Le nom de l'application si Android nous laisse la voir, et toujours son nom de paquet. */
@Composable
private fun sourceName(source: String): String {
    val packages = LocalContext.current.packageManager
    val name = try {
        packages.getApplicationLabel(packages.getApplicationInfo(source, 0))
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
    return if (name == null) source else "$name ($source)"
}
