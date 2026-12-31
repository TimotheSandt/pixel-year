package fr.timothesandt.pixelyear.sleep

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import fr.timothesandt.pixelyear.domain.SleepSession
import fr.timothesandt.pixelyear.domain.SleepStage
import fr.timothesandt.pixelyear.domain.SleepStageKind
import java.time.Instant

/** Lit les nuits dans Santé Connect. N'y écrit jamais. */
class HealthConnectSource(private val context: Context) : SleepSource {
    private val client by lazy { HealthConnectClient.getOrCreate(context) }

    override suspend fun access(): SleepAccess {
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_UNAVAILABLE -> return SleepAccess.UNAVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> return SleepAccess.UPDATE_NEEDED
        }
        val granted = client.permissionController.getGrantedPermissions()
        return when {
            READ !in granted -> SleepAccess.NOT_GRANTED
            !backgroundSupported() -> SleepAccess.BACKGROUND_UNSUPPORTED
            BACKGROUND !in granted -> SleepAccess.BACKGROUND_REFUSED
            else -> SleepAccess.FULL
        }
    }

    override suspend fun permissions(): Set<String> = if (backgroundSupported()) setOf(READ, BACKGROUND) else setOf(READ)

    override suspend fun sessions(from: Instant, to: Instant): List<SleepSession> {
        val found = mutableListOf<SleepSession>()
        var page: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(SleepSessionRecord::class, TimeRangeFilter.between(from, to), pageToken = page),
            )
            found += response.records.map { it.toSession() }
            page = response.pageToken
        } while (page != null)
        return found
    }

    override suspend fun revoke() = client.permissionController.revokeAllPermissions()

    private fun backgroundSupported() =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    private companion object {
        val READ = HealthPermission.getReadPermission(SleepSessionRecord::class)
        const val BACKGROUND = HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND
    }
}

private fun SleepSessionRecord.toSession() = SleepSession(
    start = startTime,
    end = endTime,
    source = metadata.dataOrigin.packageName,
    title = title,
    notes = notes,
    device = metadata.device?.run { listOfNotNull(manufacturer, model).joinToString(" ") }?.ifBlank { null },
    lastModified = metadata.lastModifiedTime,
    stages = stages.map { SleepStage(kindOf(it.stage), it.startTime, it.endTime) },
)

private fun kindOf(stage: Int): SleepStageKind = when (stage) {
    SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStageKind.LIGHT
    SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStageKind.DEEP
    SleepSessionRecord.STAGE_TYPE_REM -> SleepStageKind.REM
    SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepStageKind.SLEEPING
    SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED -> SleepStageKind.AWAKE
    SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepStageKind.OUT_OF_BED
    else -> SleepStageKind.UNKNOWN
}
