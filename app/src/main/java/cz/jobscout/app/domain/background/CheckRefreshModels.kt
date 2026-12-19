package cz.jobscout.app.domain.background

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Snapshot of an in-flight refresh across portals and direct company pages.
 */
data class CheckProgress(
    val done: Int,
    val total: Int
) {
    val fraction: Float
        get() = if (total > 0) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Calm, gender-neutral Czech formatting for refresh progress and completion summary.
 */
object CheckProgressFormatter {

    fun formatInProgress(progress: CheckProgress?): String {
        if (progress == null || progress.total <= 0) {
            return "Aktualizuji nabídky…"
        }
        val clampedDone = progress.done.coerceIn(0, progress.total)
        return "Aktualizuji nabídky… $clampedDone z ${progress.total} zdrojů"
    }

    fun formatCompletionSummary(newMatchingCount: Int, pausedPortalCount: Int = 0): String {
        val newPart = when {
            newMatchingCount == 1 -> "1 nová nabídka"
            newMatchingCount in 2..4 -> "$newMatchingCount nové nabídky"
            newMatchingCount >= 5 -> "$newMatchingCount nových nabídek"
            else -> null
        }
        val pausedPart = when {
            pausedPortalCount == 1 -> "1 portál čeká na ověření"
            pausedPortalCount in 2..4 -> "$pausedPortalCount portály čekají na ověření"
            pausedPortalCount >= 5 -> "$pausedPortalCount portálů čeká na ověření"
            else -> null
        }
        return when {
            newPart != null && pausedPart != null -> "Hotovo · $newPart · $pausedPart"
            newPart != null -> "Hotovo · $newPart"
            pausedPart != null -> "Hotovo · $pausedPart"
            else -> "Hotovo · nic nového"
        }
    }
}

/**
 * Resolved schedule state for the next automatic background check.
 */
data class NextCheckSchedule(
    val scheduled: Boolean,
    val nextRunAtMillis: Long?,
    val isWifiOnly: Boolean = false
)

/**
 * Formats the next scheduled background check in natural Czech local time.
 */
object NextCheckFormatter {

    private const val SOON_THRESHOLD_MS = 120_000L
    private const val MILLIS_PER_HOUR = 3_600_000L

    fun resolveNextCheckMillis(
        workManagerNextMillis: Long?,
        lastCheckAtMillis: Long,
        intervalHours: Int,
        nowMillis: Long
    ): Long? {
        if (workManagerNextMillis != null &&
            workManagerNextMillis > nowMillis &&
            workManagerNextMillis < Long.MAX_VALUE
        ) {
            return workManagerNextMillis
        }
        if (lastCheckAtMillis > 0L && intervalHours > 0) {
            val fallback = lastCheckAtMillis + intervalHours.toLong() * MILLIS_PER_HOUR
            if (fallback > nowMillis) {
                return fallback
            }
        }
        return null
    }

    fun format(
        schedule: NextCheckSchedule,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        includeWifiHint: Boolean = false
    ): String {
        if (!schedule.scheduled) {
            return "Automatické kontroly vypnuty"
        }
        val nextMillis = schedule.nextRunAtMillis
            ?: return if (includeWifiHint && schedule.isWifiOnly) {
                "Automatické kontroly zapnuty (Wi-Fi)"
            } else {
                "Automatické kontroly zapnuty"
            }

        val diffMs = nextMillis - nowMillis
        val base = if (diffMs < SOON_THRESHOLD_MS) {
            "Další kontrola za chvíli"
        } else {
            val nowDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
            val nextDt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nextMillis), zoneId)
            val timeStr = "%d:%02d".format(nextDt.hour, nextDt.minute)
            val today = nowDt.toLocalDate()
            val targetDate = nextDt.toLocalDate()
            when {
                targetDate == today -> "Další kontrola v $timeStr"
                targetDate == today.plusDays(1) -> "Další kontrola zítra v $timeStr"
                else -> "Další kontrola ${nextDt.dayOfMonth}. ${nextDt.monthValue}. v $timeStr"
            }
        }

        return if (includeWifiHint && schedule.isWifiOnly) "$base (Wi-Fi)" else base
    }
}
