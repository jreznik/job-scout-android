package cz.jobscout.app

import cz.jobscout.app.domain.filter.SalaryParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SalaryParserTest {
    @Test
    fun parsesStandardCzechSalary() {
        val res = SalaryParser.parse("45 000 Kč")
        assertNotNull(res)
        assertEquals(45_000, res!!.minCzk)
        assertEquals(45_000, res.maxCzk)
    }

    @Test
    fun parsesDotSeparatedRange() {
        val res = SalaryParser.parse("45.000 - 55.000 Kč / měsíc")
        assertNotNull(res)
        assertEquals(45_000, res!!.minCzk)
        assertEquals(55_000, res.maxCzk)
    }

    @Test
    fun parsesThousandsRange() {
        val res = SalaryParser.parse("45–55 tis. Kč")
        assertNotNull(res)
        assertEquals(45_000, res!!.minCzk)
        assertEquals(55_000, res.maxCzk)
    }

    @Test
    fun parsesShortKFormat() {
        val res = SalaryParser.parse("Mzda od 50k Kč")
        assertNotNull(res)
        assertEquals(50_000, res!!.minCzk)
    }

    @Test
    fun ignoresHourlyRateOnly() {
        assertNull(SalaryParser.parse("220 Kč/hod"))
    }

    @Test
    fun returnsNullWhenUnstated() {
        assertNull(SalaryParser.parse("Mzda dle zkušeností"))
    }
}
