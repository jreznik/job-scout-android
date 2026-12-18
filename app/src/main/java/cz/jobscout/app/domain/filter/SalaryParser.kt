package cz.jobscout.app.domain.filter

data class ParsedSalary(
    val minCzk: Int,
    val maxCzk: Int
)

data class NormalizedSalary(
    val minMonthlyCzk: Int,
    val maxMonthlyCzk: Int,
    val estimatedFromPeriod: String? = null
)

object SalaryParser {
    private const val HOURS_PER_MONTH = 160
    private const val DAYS_PER_MONTH = 20

    private val HOURLY_OR_DAILY_REGEX = Regex(
        """(?i)(kč\s*/\s*(hod|h|den|md)|czk\s*/\s*(h|hour|day|md)|za\s+hodin|hodinov)""",
        RegexOption.IGNORE_CASE
    )

    private val HOURLY_RANGE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{2,4})\s*(?:[-–—]|až)\s*(\d{2,4})\s*(?:kč|czk)\s*(?:/\s*(?:hod\.?|h)|za\s+hodin\w*)"""
    )

    private val HOURLY_SINGLE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{2,4})\s*(?:kč|czk)\s*(?:/\s*(?:hod\.?|h)|za\s+hodin\w*)"""
    )

    private val DAILY_RANGE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{1,2}[\s.\u00A0]?\d{3})\s*(?:[-–—]|až)\s*(\d{1,2}[\s.\u00A0]?\d{3})\s*(?:kč|czk)\s*/\s*(?:md|den|day)"""
    )

    private val DAILY_SINGLE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{1,2}[\s.\u00A0]?\d{3})\s*(?:kč|czk)\s*/\s*(?:md|den|day)"""
    )

    private val THOUSANDS_RANGE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{2,3})\s*(?:k|tis\.?|tisíc)?\s*(?:[-–—]|až)\s*(\d{2,3})\s*(k|tis\.?|tisíc)\b"""
    )

    private val THOUSANDS_SINGLE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+)?(\d{2,3})\s*(k|tis\.?|tisíc)\b(?:\s*(?:kč|czk))?"""
    )

    private val FULL_RANGE_REGEX = Regex(
        """(?i)(\d{2,3}[\s.\u00A0]?\d{3})\s*(?:[-–—]|až)\s*(\d{2,3}[\s.\u00A0]?\d{3})\s*(?:kč|czk)"""
    )

    private val FULL_SINGLE_REGEX = Regex(
        """(?i)(?:od\s+|až\s+|do\s+|mzda\s*:?\s*)?(\d{2,3}[\s.\u00A0]?\d{3})\s*(?:kč|czk)"""
    )

    /**
     * Parses explicit monthly CZK salary ranges/values (returns null for hourly/MD-only rates
     * so monthly minimum-salary filters stay accurate).
     */
    fun parse(text: String): ParsedSalary? {
        if (text.isBlank()) return null
        val normalized = text.replace('\u00A0', ' ')

        FULL_RANGE_REGEX.find(normalized)?.let { m ->
            val a = cleanInt(m.groupValues[1])
            val b = cleanInt(m.groupValues[2])
            if (a in 15_000..400_000 && b in 15_000..400_000) {
                return ParsedSalary(minOf(a, b), maxOf(a, b))
            }
        }

        THOUSANDS_RANGE_REGEX.find(normalized)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()?.times(1000)
            val b = m.groupValues[2].toIntOrNull()?.times(1000)
            if (a != null && b != null && a in 15_000..400_000 && b in 15_000..400_000) {
                return ParsedSalary(minOf(a, b), maxOf(a, b))
            }
        }

        FULL_SINGLE_REGEX.find(normalized)?.let { m ->
            val a = cleanInt(m.groupValues[1])
            if (a in 15_000..400_000) {
                return ParsedSalary(a, a)
            }
        }

        THOUSANDS_SINGLE_REGEX.find(normalized)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()?.times(1000)
            if (a != null && a in 15_000..400_000) {
                return ParsedSalary(a, a)
            }
        }

        if (HOURLY_OR_DAILY_REGEX.containsMatchIn(normalized)) {
            return null
        }

        return null
    }

    /**
     * Parses monthly salaries directly and normalizes hourly (×160 h) and daily/MD (×20 dnů)
     * Czech rates into comparable monthly CZK figures for sorting and detail display.
     */
    fun parseNormalizedMonthly(text: String): NormalizedSalary? {
        parse(text)?.let {
            return NormalizedSalary(it.minCzk, it.maxCzk, null)
        }
        if (text.isBlank()) return null
        val normalized = text.replace('\u00A0', ' ')

        HOURLY_RANGE_REGEX.find(normalized)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            val b = m.groupValues[2].toIntOrNull()
            if (a != null && b != null && a in 100..5_000 && b in 100..5_000) {
                val lo = minOf(a, b) * HOURS_PER_MONTH
                val hi = maxOf(a, b) * HOURS_PER_MONTH
                return NormalizedSalary(lo, hi, "přepočet z hod.")
            }
        }

        HOURLY_SINGLE_REGEX.find(normalized)?.let { m ->
            val a = m.groupValues[1].toIntOrNull()
            if (a != null && a in 100..5_000) {
                val mVal = a * HOURS_PER_MONTH
                return NormalizedSalary(mVal, mVal, "přepočet z hod.")
            }
        }

        DAILY_RANGE_REGEX.find(normalized)?.let { m ->
            val a = cleanInt(m.groupValues[1])
            val b = cleanInt(m.groupValues[2])
            if (a in 1_000..30_000 && b in 1_000..30_000) {
                val lo = minOf(a, b) * DAYS_PER_MONTH
                val hi = maxOf(a, b) * DAYS_PER_MONTH
                return NormalizedSalary(lo, hi, "přepočet z MD")
            }
        }

        DAILY_SINGLE_REGEX.find(normalized)?.let { m ->
            val a = cleanInt(m.groupValues[1])
            if (a in 1_000..30_000) {
                val mVal = a * DAYS_PER_MONTH
                return NormalizedSalary(mVal, mVal, "přepočet z MD")
            }
        }

        return null
    }

    fun sortableMonthlyValue(salaryMin: Int?, salaryMax: Int?, salaryText: String): Int {
        val direct = salaryMax ?: salaryMin
        if (direct != null && direct > 0) return direct
        return parseNormalizedMonthly(salaryText)?.maxMonthlyCzk ?: -1
    }

    fun formatDisplay(salaryMin: Int?, salaryMax: Int?, rawText: String): String {
        val trimmed = rawText.trim()
        if (salaryMin != null && salaryMax != null && salaryMin > 0) {
            return if (salaryMin == salaryMax) {
                formatCzk(salaryMin) + " Kč / měs."
            } else {
                formatCzk(salaryMin) + " – " + formatCzk(salaryMax) + " Kč / měs."
            }
        }
        val norm = parseNormalizedMonthly(trimmed)
        if (norm != null) {
            val base = if (norm.minMonthlyCzk == norm.maxMonthlyCzk) {
                formatCzk(norm.minMonthlyCzk) + " Kč / měs."
            } else {
                formatCzk(norm.minMonthlyCzk) + " – " + formatCzk(norm.maxMonthlyCzk) + " Kč / měs."
            }
            return if (norm.estimatedFromPeriod != null && trimmed.isNotBlank()) {
                "$trimmed (~$base)"
            } else {
                base
            }
        }
        return trimmed
    }

    fun formatCzk(amount: Int): String {
        val digits = amount.toString()
        val sb = StringBuilder()
        for (i in digits.indices) {
            val rem = digits.length - i
            if (i > 0 && rem % 3 == 0) sb.append('\u00A0')
            sb.append(digits[i])
        }
        return sb.toString()
    }

    private fun cleanInt(raw: String): Int =
        raw.replace(Regex("""[\s.\u00A0]"""), "").toIntOrNull() ?: 0
}
