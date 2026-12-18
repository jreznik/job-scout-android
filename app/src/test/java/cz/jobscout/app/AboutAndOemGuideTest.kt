package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.background.OemVendor
import cz.jobscout.app.ui.screens.AboutDialogConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutAndOemGuideTest {

    @Test
    fun aboutDialogFirstLaunchFlagPersistsAndTextMatchesSpec() {
        val fresh = AppSettings.defaults()
        assertFalse(fresh.hasShownAboutOnFirstLaunch)

        val afterFirstLaunch = fresh.copy(hasShownAboutOnFirstLaunch = true)
        val restored = AppSettings.deserialize(afterFirstLaunch.serialize())
        assertTrue(restored.hasShownAboutOnFirstLaunch)

        assertEquals(
            "Pro Godrun s pomocí Pennywise a Groku vytvořil Reza Pomazl.",
            AboutDialogConstants.DEDICATION_TEXT
        )
    }

    @Test
    fun detectsSamsungXiaomiMotorolaAndGenericVendors() {
        assertEquals(OemVendor.SAMSUNG, OemVendor.detect("samsung"))
        assertEquals(OemVendor.XIAOMI, OemVendor.detect("Xiaomi"))
        assertEquals(OemVendor.XIAOMI, OemVendor.detect("Redmi"))
        assertEquals(OemVendor.XIAOMI, OemVendor.detect("POCO"))
        assertEquals(OemVendor.MOTOROLA, OemVendor.detect("motorola"))
        assertEquals(OemVendor.GENERIC, OemVendor.detect("Google"))

        OemVendor.entries.forEach { vendor ->
            assertTrue("Vendor " + vendor.name + " must have Czech steps", vendor.stepsCz.isNotEmpty())
        }
    }
}
