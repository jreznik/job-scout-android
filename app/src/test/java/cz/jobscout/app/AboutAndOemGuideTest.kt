package cz.jobscout.app

import cz.jobscout.app.data.model.AppSettings
import cz.jobscout.app.domain.background.InitialPermissionsPolicy
import cz.jobscout.app.domain.background.OemVendor
import cz.jobscout.app.ui.screens.AboutDialogConstants
import cz.jobscout.app.ui.screens.StartupAboutPolicy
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
            "Pro Godrun s pomocí Pennywise a Groku vytvořil Rezza.",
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

    @Test
    fun startupAboutPolicyWaitsForLoadedSettingsAndAutoShowsStrictlyOnce() {
        // Before persisted settings have loaded from DB, never auto-show (prevents flash)
        assertFalse(StartupAboutPolicy.shouldAutoShow(loadedSettings = null, alreadyHandledThisSession = false))

        // First launch with persisted hasShownAboutOnFirstLaunch=false -> auto-show once
        val firstLaunch = AppSettings.defaults().copy(hasShownAboutOnFirstLaunch = false)
        assertTrue(StartupAboutPolicy.shouldAutoShow(firstLaunch, alreadyHandledThisSession = false))
        // Once handled in current session (e.g. rotation before DB write completes) -> do not re-trigger
        assertFalse(StartupAboutPolicy.shouldAutoShow(firstLaunch, alreadyHandledThisSession = true))

        // Subsequent launches with persisted hasShownAboutOnFirstLaunch=true -> never auto-show
        val secondLaunch = AppSettings.deserialize(firstLaunch.copy(hasShownAboutOnFirstLaunch = true).serialize())
        assertFalse(StartupAboutPolicy.shouldAutoShow(secondLaunch, alreadyHandledThisSession = false))
    }

    @Test
    fun initialPermissionsFlagPersistsAndPolicyPromptsOnceAfterAbout() {
        val fresh = AppSettings.defaults()
        assertFalse(fresh.hasPromptedInitialPermissions)
        // legacy serialized settings without the key default to false -> existing installs get prompted once
        assertFalse(AppSettings.deserialize("hasShownAboutOnFirstLaunch=true").hasPromptedInitialPermissions)
        assertTrue(AppSettings.deserialize(fresh.copy(hasPromptedInitialPermissions = true).serialize()).hasPromptedInitialPermissions)

        assertFalse(InitialPermissionsPolicy.shouldPrompt(null, aboutDialogShowing = false, alreadyHandledThisSession = false))
        assertFalse(InitialPermissionsPolicy.shouldPrompt(fresh, aboutDialogShowing = true, alreadyHandledThisSession = false))
        assertTrue(InitialPermissionsPolicy.shouldPrompt(fresh, aboutDialogShowing = false, alreadyHandledThisSession = false))
        assertFalse(InitialPermissionsPolicy.shouldPrompt(fresh, aboutDialogShowing = false, alreadyHandledThisSession = true))
        assertFalse(InitialPermissionsPolicy.shouldPrompt(fresh.copy(hasPromptedInitialPermissions = true), false, false))
    }
}
