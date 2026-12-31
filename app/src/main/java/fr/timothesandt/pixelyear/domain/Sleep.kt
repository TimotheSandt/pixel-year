package fr.timothesandt.pixelyear.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

enum class SleepStageKind(val awake: Boolean = false) {
    LIGHT,
    DEEP,
    REM,

    /** Endormi, sans plus de détail. */
    SLEEPING,
    AWAKE(awake = true),
    OUT_OF_BED(awake = true),
    UNKNOWN,
}

data class SleepStage(val kind: SleepStageKind, val start: Instant, val end: Instant) {
    val duration: Duration get() = Duration.between(start, end)
}

/** Une période de sommeil telle qu'une application l'a écrite. Jamais enregistrée par Pixel Year. */
data class SleepSession(
    val start: Instant,
    val end: Instant,
    /** Nom de paquet de l'application qui l'a écrite. */
    val source: String,
    val title: String? = null,
    val notes: String? = null,
    val device: String? = null,
    val lastModified: Instant? = null,
    val stages: List<SleepStage> = emptyList(),
) {
    val duration: Duration get() = Duration.between(start, end)

    /** Temps éveillé pendant la nuit ; nul si l'application n'a pas donné les phases. */
    val awake: Duration?
        get() = if (stages.isEmpty()) {
            null
        } else {
            minOf(duration, stages.filter { it.kind.awake }.fold(Duration.ZERO) { total, stage -> total + stage.duration })
        }
}

object SleepRules {
    /** En dessous, c'est une sieste. */
    val SHORTEST_NIGHT: Duration = Duration.ofHours(3)

    /** Une nuit qui vient de finir peut encore s'allonger : la montre l'envoie parfois en plusieurs fois. */
    val SETTLING: Duration = Duration.ofMinutes(15)

    /**
     * La nuit principale de [day] : la période la plus longue qui finit ce jour-là. Une seule période,
     * donc une seule source : deux applications décrivent souvent la même nuit, les ajouter la doublerait.
     */
    fun mainNight(sessions: List<SleepSession>, day: LocalDate, zone: ZoneId): SleepSession? = sessions
        .filter { it.end.atZone(zone).toLocalDate() == day && it.duration >= SHORTEST_NIGHT }
        .maxByOrNull { it.duration }

    /** La nuit est-elle finie depuis assez longtemps pour y croire ? */
    fun isSettled(night: SleepSession, now: Instant): Boolean = night.end + SETTLING <= now
}

/** Quand relire le sommeil, dans la plage du matin choisie. */
object SleepCheckRules {
    val EVERY: Duration = Duration.ofMinutes(15)

    /**
     * Le prochain passage après [now]. Une fois la nuit trouvée ([foundFor]), il n'en reste qu'un,
     * à la fin de la plage, au cas où la montre l'aurait corrigée.
     */
    fun next(now: LocalDateTime, from: LocalTime, to: LocalTime, foundFor: LocalDate?): LocalDateTime {
        val today = now.toLocalDate()
        val end = today.atTime(to)
        return when {
            now < today.atTime(from) -> today.atTime(from)
            now >= end -> today.plusDays(1).atTime(from)
            foundFor == today -> end
            else -> minOf(now + EVERY, end)
        }
    }
}

/**
 * Note proposée d'après une nuit. Ce n'est pas celle d'une montre ni d'une autre application :
 * Santé Connect n'en transmet pas.
 */
object SleepScore {
    /** Durée en minutes et note correspondante. Entre deux points, la note est proportionnelle. */
    private val BY_DURATION = listOf(
        3 * 60 to 10,
        5 * 60 to 35,
        6 * 60 to 55,
        7 * 60 to 80,
        7 * 60 + 30 to 90,
        9 * 60 to 90,
        10 * 60 to 75,
        12 * 60 to 50,
    )

    /** Quelques réveils courts sont normaux : ils ne comptent pas. */
    private const val NORMAL_AWAKE_MINUTES = 20
    private const val AWAKE_MINUTES_PER_POINT = 3
    private const val HIGHEST_AWAKE_PENALTY = 30

    fun of(night: SleepSession): Int {
        val awake = night.awake?.toMinutes() ?: 0
        val penalty = ((awake - NORMAL_AWAKE_MINUTES) / AWAKE_MINUTES_PER_POINT).toInt().coerceIn(0, HIGHEST_AWAKE_PENALTY)
        return (byDuration(night.duration.toMinutes().toInt()) - penalty).coerceIn(Score.MIN, Score.MAX)
    }

    private fun byDuration(minutes: Int): Int {
        if (minutes <= BY_DURATION.first().first) return BY_DURATION.first().second
        val (before, after) = BY_DURATION.zipWithNext().find { (_, next) -> minutes <= next.first }
            ?: return BY_DURATION.last().second
        val share = (minutes - before.first).toDouble() / (after.first - before.first)
        return (before.second + share * (after.second - before.second)).roundToInt()
    }
}
