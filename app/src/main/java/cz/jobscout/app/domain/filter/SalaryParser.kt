package cz.jobscout.app.domain.filter

data class ParsedSalary(
    val minCzk: Int,
    val maxCzk: Int
)

object SalaryParser {
    private val HOURLY_OR_DAILY_REGEX = Regex(
        """(?i)(kč\s*/\s*(hod|h|den|md)|czk\s*/\s*(h|hour|day|md)|za\s+hodin|hodinov)""",
        RegexOption.IGNORE_CASE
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

    private fun cleanInt(raw: String): Int =
        raw.replace(Regex("""[\s.\u00A0]"""), "").toIntOrNull() ?: 0
}
