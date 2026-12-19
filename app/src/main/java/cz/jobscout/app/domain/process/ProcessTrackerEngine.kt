package cz.jobscout.app.domain.process

import cz.jobscout.app.data.db.InterviewRoundEntity
import cz.jobscout.app.data.db.JobApplicationEntity
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.model.InterviewFormat
import cz.jobscout.app.data.model.ProcessFilter
import cz.jobscout.app.data.model.ProcessSortOption
import cz.jobscout.app.data.model.ProcessStage
import cz.jobscout.app.domain.filter.JobSearchSynonyms
import cz.jobscout.app.domain.filter.SalaryParser
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ProcessItem(
    val job: JobListingEntity,
    val application: JobApplicationEntity,
    val rounds: List<InterviewRoundEntity> = emptyList()
) {
    val stage: ProcessStage
        get() = ProcessStage.fromId(application.stage)

    val sortedRounds: List<InterviewRoundEntity>
        get() = rounds.sortedWith(compareBy<InterviewRoundEntity> { it.roundNumber }.thenBy { it.id })

    val nextUpcomingRound: InterviewRoundEntity?
        get() = sortedRounds
            .filter { !it.completed && it.scheduledAtEpochMs != null }
            .minByOrNull { it.scheduledAtEpochMs!! }

    val stageDisplayLabelCz: String
        get() {
            if (stage == ProcessStage.INTERVIEW && rounds.isNotEmpty()) {
                val activeRound = sortedRounds.firstOrNull { !it.completed } ?: sortedRounds.last()
                return "${activeRound.roundNumber}. kolo pohovoru"
            }
            return stage.labelCz
        }
}

data class CelebrationMessage(
    val titleCz: String,
    val bodyCz: String
)

/**
 * Pure domain logic for the "V procesu" workflow: filtering, counts, sorting,
 * stage transitions, subtle Czech motivational copy, and safe un-heart guards.
 */
object ProcessTrackerEngine {

    fun isCelebratoryStage(stage: ProcessStage): Boolean = stage.isCelebratory

    fun matchesFilter(item: ProcessItem, filter: ProcessFilter): Boolean = when (filter) {
        ProcessFilter.ACTIVE -> !item.stage.isClosed
        ProcessFilter.INTERESTED -> item.stage == ProcessStage.INTERESTED
        ProcessFilter.CV_SENT -> item.stage == ProcessStage.CV_SENT
        ProcessFilter.INTERVIEW -> item.stage == ProcessStage.INTERVIEW
        ProcessFilter.OFFER -> item.stage == ProcessStage.OFFER
        ProcessFilter.SUCCESS -> item.stage.isCelebratory
        ProcessFilter.CLOSED -> item.stage.isClosed
    }

    fun matchesSearch(item: ProcessItem, rawQuery: String): Boolean {
        val normQuery = JobSearchSynonyms.normalize(rawQuery)
        if (normQuery.isEmpty()) return true
        val tokens = normQuery.split(' ').filter { it.isNotEmpty() }
        val haystack = JobSearchSynonyms.normalize(
            listOf(
                item.job.title,
                item.job.company,
                item.job.location,
                item.application.contactName,
                item.application.contactEmail,
                item.application.contactPhone,
                item.application.notes,
                item.application.expectedSalary,
                item.stage.labelCz
            ).joinToString(" ")
        )
        return tokens.all { haystack.contains(it) }
    }

    fun filterItems(
        items: List<ProcessItem>,
        filter: ProcessFilter,
        query: String = ""
    ): List<ProcessItem> = items.filter { matchesFilter(it, filter) && matchesSearch(it, query) }

    fun countByFilter(items: List<ProcessItem>): Map<ProcessFilter, Int> =
        ProcessFilter.entries.associateWith { filter -> items.count { matchesFilter(it, filter) } }

    fun sortItems(
        items: List<ProcessItem>,
        sort: ProcessSortOption,
        nowMs: Long = System.currentTimeMillis()
    ): List<ProcessItem> = when (sort) {
        ProcessSortOption.NEXT_EVENT -> items.sortedWith(
            compareBy<ProcessItem>(
                // 0 = upcoming scheduled interview (not yet passed by > 2h) or upcoming start date
                // 1 = uncompleted round without exact time
                // 2 = everything else
                { eventBucket(it, nowMs) },
                { nextEventTimestamp(it, nowMs) ?: Long.MAX_VALUE }
            ).thenByDescending { it.application.updatedAtEpochMs }
        )

        ProcessSortOption.UPDATED_DESC -> items.sortedByDescending { it.application.updatedAtEpochMs }

        ProcessSortOption.CV_SENT_DESC -> items.sortedWith(
            compareBy<ProcessItem> { it.application.cvSentAtEpochMs == null }
                .thenByDescending { it.application.cvSentAtEpochMs ?: 0L }
                .thenByDescending { it.application.updatedAtEpochMs }
        )

        ProcessSortOption.SALARY_DESC -> items.sortedWith(
            compareByDescending<ProcessItem> { effectiveMonthlySalary(it) }
                .thenByDescending { it.application.updatedAtEpochMs }
        )
    }

    private fun nextEventTimestamp(item: ProcessItem, nowMs: Long): Long? {
        val roundTs = item.nextUpcomingRound?.scheduledAtEpochMs
        if (roundTs != null && roundTs >= nowMs - 2L * 3_600_000L) return roundTs
        val startTs = item.application.startDateEpochMs
        if (item.stage.isCelebratory && startTs != null && startTs >= nowMs - 86_400_000L) return startTs
        return roundTs
    }

    private fun eventBucket(item: ProcessItem, nowMs: Long): Int {
        if (item.stage.isClosed) return 3
        val ts = nextEventTimestamp(item, nowMs)
        if (ts != null) return 0
        if (item.rounds.any { !it.completed }) return 1
        return 2
    }

    fun effectiveMonthlySalary(item: ProcessItem): Int {
        if (item.application.expectedSalary.isNotBlank()) {
            val parsed = SalaryParser.parseNormalizedMonthly(item.application.expectedSalary)
            if (parsed != null) return parsed.maxMonthlyCzk
        }
        val fromJob = SalaryParser.parseNormalizedMonthly(item.job.salaryText)
        if (fromJob != null) return fromJob.maxMonthlyCzk
        return item.job.salaryMax ?: item.job.salaryMin ?: 0
    }

    /**
     * Pure transition function: auto-fills [JobApplicationEntity.cvSentAtEpochMs] on the first
     * move to [ProcessStage.CV_SENT] and updates [JobApplicationEntity.updatedAtEpochMs].
     */
    fun transitionStage(
        current: JobApplicationEntity,
        newStage: ProcessStage,
        nowMs: Long = System.currentTimeMillis()
    ): JobApplicationEntity {
        val cvSentAt = if (newStage == ProcessStage.CV_SENT && current.cvSentAtEpochMs == null) {
            nowMs
        } else {
            current.cvSentAtEpochMs
        }
        return current.copy(
            stage = newStage.id,
            cvSentAtEpochMs = cvSentAt,
            updatedAtEpochMs = nowMs
        )
    }

    /**
     * Returns true only when removing the job from *Nabídky* via the heart icon will NOT wipe
     * meaningful progress (stage beyond INTERESTED, interview rounds, contact info, or notes).
     */
    fun canUnheartSilently(
        application: JobApplicationEntity?,
        rounds: List<InterviewRoundEntity>
    ): Boolean {
        if (application == null) return true
        if (ProcessStage.fromId(application.stage) != ProcessStage.INTERESTED) return false
        if (rounds.isNotEmpty()) return false
        if (application.notes.isNotBlank()) return false
        if (application.contactName.isNotBlank()) return false
        if (application.contactEmail.isNotBlank()) return false
        if (application.contactPhone.isNotBlank()) return false
        if (application.expectedSalary.isNotBlank()) return false
        return true
    }

    /** Subtle, lightly encouraging celebratory copy for Přijetí, Smlouva podepsána, and Nástup. */
    fun celebrationMessageFor(
        stage: ProcessStage,
        jobTitle: String,
        company: String
    ): CelebrationMessage? {
        val safeCompany = company.ifBlank { "této firmě" }
        val safeTitle = jobTitle.ifBlank { "vybraná pozice" }
        return when (stage) {
            ProcessStage.ACCEPTED -> CelebrationMessage(
                titleCz = "Gratuluju! 🎉",
                bodyCz = "Pozice $safeTitle u $safeCompany vyšla. Krásný výsledek — teď už jen doladit detaily a smlouvu."
            )
            ProcessStage.CONTRACT_SIGNED -> CelebrationMessage(
                titleCz = "Smlouva je podepsaná — gratuluju! 🎉",
                bodyCz = "Máš to v kapse. Ať se ti ve firmě $safeCompany dobře začne."
            )
            ProcessStage.STARTED -> CelebrationMessage(
                titleCz = "Ať se ti v nové práci daří! 🎉",
                bodyCz = "Všechno dobré na startu na pozici $safeTitle ve firmě $safeCompany."
            )
            else -> null
        }
    }

    /** Calm, subtle one-line Czech feedback when moving between non-celebratory stages. */
    fun stageTransitionHintCz(stage: ProcessStage): String? = when (stage) {
        ProcessStage.CV_SENT -> "CV poznačeno jako odeslané — držíme palce."
        ProcessStage.INTERVIEW -> "Domluvený pohovor — níže si můžeš zapsat termín a přidat ho do kalendáře."
        ProcessStage.OFFER -> "Dorazila nabídka — v klidu si porovnej podmínky."
        ProcessStage.CLOSED_REJECTED -> "Označeno jako Nevyšlo. Jedeme dál."
        ProcessStage.CLOSED_WITHDRAWN -> "Označeno jako Staženo."
        else -> null
    }

    /** Formats the single actionable subtitle line shown on a V procesu list card. */
    fun formatCardSubtitleCz(
        item: ProcessItem,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val upcoming = item.nextUpcomingRound
        if (upcoming != null && upcoming.scheduledAtEpochMs != null && !item.stage.isClosed) {
            val whenText = formatRelativeDateTimeCz(upcoming.scheduledAtEpochMs, nowMs)
            val contactPart = item.application.contactName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
            val labelPrefix = upcoming.label.ifBlank { "Pohovor" }
            return "$labelPrefix $whenText$contactPart"
        }

        if (item.stage.isCelebratory && item.application.startDateEpochMs != null) {
            return "Nástup " + formatDateCz(item.application.startDateEpochMs)
        }

        if (item.stage == ProcessStage.CV_SENT && item.application.cvSentAtEpochMs != null) {
            return formatCvSentAgeCz(item.application.cvSentAtEpochMs, nowMs)
        }

        if (item.application.contactName.isNotBlank()) {
            return "Kontakt: " + item.application.contactName
        }

        if (item.application.expectedSalary.isNotBlank()) {
            return "Mzda: " + item.application.expectedSalary
        }

        val formattedSalary = SalaryParser.formatDisplay(item.job.salaryMin, item.job.salaryMax, item.job.salaryText)
        val parts = listOfNotNull(
            item.job.location.takeIf { it.isNotBlank() },
            formattedSalary.takeIf { it.isNotBlank() }
        )
        return parts.joinToString(" · ").ifBlank { "Připraveno k dalšímu kroku" }
    }

    fun formatCvSentAgeCz(cvSentAtEpochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffDays = ((nowMs - cvSentAtEpochMs).coerceAtLeast(0L) / 86_400_000L).toInt()
        return when (diffDays) {
            0 -> "CV posláno dnes"
            1 -> "CV posláno včera"
            in 2..4 -> "CV posláno před $diffDays dny"
            else -> "CV posláno před $diffDays dny"
        }
    }

    fun formatDateCz(epochMs: Long): String =
        SimpleDateFormat("d. M. yyyy", Locale("cs", "CZ")).format(Date(epochMs))

    fun formatTimeCz(epochMs: Long): String =
        SimpleDateFormat("HH:mm", Locale("cs", "CZ")).format(Date(epochMs))

    fun formatRelativeDateTimeCz(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
        val sameYear = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR)
        val dayDiff = if (sameYear) {
            targetCal.get(Calendar.DAY_OF_YEAR) - nowCal.get(Calendar.DAY_OF_YEAR)
        } else {
            ((epochMs - nowMs) / 86_400_000L).toInt()
        }
        val time = formatTimeCz(epochMs)
        return when (dayDiff) {
            0 -> "dnes v $time"
            1 -> "zítra v $time"
            -1 -> "včera v $time"
            else -> {
                val pattern = if (sameYear) "d. M." else "d. M. yyyy"
                val datePart = SimpleDateFormat(pattern, Locale("cs", "CZ")).format(Date(epochMs))
                "$datePart v $time"
            }
        }
    }

    fun formatInterviewRoundSummaryCz(round: InterviewRoundEntity): String {
        val formatLabel = InterviewFormat.fromId(round.format).labelCz
        val datePart = round.scheduledAtEpochMs?.let {
            formatDateCz(it) + " · " + formatTimeCz(it)
        } ?: "Termín zatím neurčen"
        return "$datePart · $formatLabel"
    }
}
