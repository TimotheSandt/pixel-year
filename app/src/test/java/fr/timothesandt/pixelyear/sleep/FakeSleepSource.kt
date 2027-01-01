package fr.timothesandt.pixelyear.sleep

import fr.timothesandt.pixelyear.domain.SleepSession
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Un Santé Connect de papier. */
class FakeSleepSource : SleepSource {
    var access = SleepAccess.FULL
    var nights = listOf<SleepSession>()
    var broken = false
    var calls = 0

    override suspend fun access(): SleepAccess {
        calls++
        check(!broken) { "Santé Connect ne répond pas" }
        return access
    }

    override suspend fun permissions(): Set<String> = emptySet()

    override suspend fun sessions(from: Instant, to: Instant): List<SleepSession> {
        calls++
        if (!access.canRead) throw SecurityException("accord retiré")
        return nights.filter { it.end > from && it.start < to }
    }

    override suspend fun revoke() {
        access = SleepAccess.NOT_GRANTED
    }
}

fun night(start: LocalDateTime, end: LocalDateTime, source: String = "montre"): SleepSession {
    val zone = ZoneId.systemDefault()
    return SleepSession(start.atZone(zone).toInstant(), end.atZone(zone).toInstant(), source, title = "Nuit")
}
