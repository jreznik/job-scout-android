package cz.jobscout.app.screenshot

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import cz.jobscout.app.JobScoutApp
import cz.jobscout.app.data.db.AppDatabase
import cz.jobscout.app.data.db.JobListingEntity
import cz.jobscout.app.data.db.PortalStateEntity
import cz.jobscout.app.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-420dpi")
class NabidkyScreenshotTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val outDir = File("/workspace/artifacts")
    private var activity: Activity? = null

    private fun job(
        id: String, portal: String, title: String, company: String, location: String,
        salary: String, homeOffice: Boolean, favorite: Boolean = false, note: String = "", ageMs: Long
    ) = JobListingEntity(
        id = id, portalId = portal, title = title, company = company, location = location,
        salaryText = salary, salaryMin = null, salaryMax = null,
        url = "https://example.invalid/" + id, snippet = "", hasHomeOffice = homeOffice,
        matchesFilters = true, filterReasons = "", isFavorite = favorite, userNote = note,
        fetchedAt = System.currentTimeMillis() - ageMs
    )

    private fun settle(n: Int = 8) {
        repeat(n) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.waitForIdle()
            Thread.sleep(120)
        }
    }

    private fun draw(v: View): Bitmap {
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        return b
    }

    private fun save(name: String, dialog: Boolean = false) {
        settle()
        val actView = activity!!.window.decorView
        var bmp = draw(actView)
        if (dialog) {
            val d = ShadowDialog.getLatestDialog()
            val dv = d?.window?.decorView
            if (dv != null && dv.width > 0) {
                val db = draw(dv)
                val c = Canvas(bmp)
                val loc = IntArray(2); dv.getLocationOnScreen(loc)
                val aloc = IntArray(2); actView.getLocationOnScreen(aloc)
                // dim background
                c.drawColor(0x66000000)
                val x = ((bmp.width - db.width) / 2f)
                val y = ((bmp.height - db.height) / 2f)
                println("dialog decor ${dv.width}x${dv.height} loc=${loc[0]},${loc[1]} act=${aloc[0]},${aloc[1]}")
                c.drawBitmap(db, x, y, null)
            } else println("no dialog found for $name")
        }
        val out = File(outDir, name)
        out.outputStream().use { s -> bmp.compress(Bitmap.CompressFormat.PNG, 100, s) }
        println("Saved $name ${bmp.width}x${bmp.height}")
    }

    private fun tab(label: String) {
        composeRule.onNodeWithText(label).performClick()
        settle()
    }

    private fun scrollTo(text: String) {
        composeRule.onAllNodes(hasScrollAction())[0].performScrollToNode(hasText(text, substring = true))
        settle(4)
    }

    @Test
    fun captureAllScreens() {
        val app = ApplicationProvider.getApplicationContext<JobScoutApp>()
        val db = AppDatabase.getInstance(app)
        val h = 3_600_000L
        runBlocking {
            db.jobListingDao().upsertAll(
                listOf(
                    job("j1", "jobs_cz", "Účetní – finanční účtárna", "Alfa Consulting s.r.o.", "Brno", "45 000 – 55 000 Kč", true, favorite = true, note = "Posláno CV v pondělí, čekám na odpověď.", ageMs = 1 * h),
                    job("j2", "prace_cz", "Administrativní pracovnice / asistentka", "Moravská správa majetku a.s.", "Brno-střed", "38 000 Kč", false, ageMs = 2 * h),
                    job("j3", "linkedin", "Office Manager & HR koordinátor/ka", "Bright Technologies", "Brno (hybridní)", "", true, favorite = true, note = "", ageMs = 3 * h),
                    job("j4", "indeed_cz", "Fakturantka, administrativa", "Logistika JMK s.r.o.", "Brno", "35 000 – 42 000 Kč", true, ageMs = 5 * h),
                    job("j5", "jenprace_cz", "Mzdová účetní", "Účetnictví Plus", "Jihomoravský kraj", "40 000 Kč", false, favorite = true, note = "Zavolat ve čtvrtek.", ageMs = 7 * h)
                )
            )
            // Existing user (v0.1 config present) -> migrated to a profile, first-run wizard not shown
            db.settingsDao().put(
                cz.jobscout.app.data.db.SettingsEntity(
                    "filter_config", cz.jobscout.app.data.model.FilterConfig.defaults().serialize()
                )
            )
            db.portalStateDao().insertIfMissing(
                listOf(
                    PortalStateEntity("jobs_cz", true, loggedInHint = true, lastStatusMessage = "OK – načteno 24 nabídek"),
                    PortalStateEntity("prace_cz", true, lastStatusMessage = "Zatím nekontrolováno"),
                    PortalStateEntity("linkedin", true, lastStatusMessage = "Zatím nekontrolováno")
                )
            )
        }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity = it }
            settle(20)
            // First launch shows the setup wizard -> skip it to reach the tabs
            runCatching {
                composeRule.onNodeWithText("Přeskočit").performClick()
                settle(6)
            }.onFailure { println("wizard skip: $it") }
            runCatching {
                composeRule.onNodeWithText("Zavřít").performClick()
                settle(4)
            }
            save("01-nabidky.png")
            File(outDir, "01-nabidky.png").copyTo(File(outDir, "jobscout-screenshot.png"), overwrite = true)

            // Home office filter chip
            runCatching {
                composeRule.onNodeWithText("Jen s Home office").performClick()
                save("02-nabidky-jen-home-office.png")
                composeRule.onNodeWithText("Jen s Home office").performClick()
                settle(3)
            }.onFailure { println("home office chip: $it") }

            // Search
            runCatching {
                composeRule.onNode(hasSetTextAction() and hasText("Hledat pozici, firmu nebo město...")).performTextInput("účetní")
                save("03-nabidky-hledani.png")
                composeRule.onNode(hasSetTextAction()).performTextInput("")
            }.onFailure { println("search: $it") }

            // scrolled list
            runCatching {
                composeRule.onAllNodes(hasScrollAction())[0].performTouchInput { swipeUp() }
                save("04-nabidky-posunuto.png")
            }.onFailure { println("scroll: $it") }

            tab("V procesu")
            save("05-oblibene.png")
            runCatching {
                composeRule.onAllNodes(hasScrollAction())[0].performTouchInput { swipeUp() }
                save("06-oblibene-posunuto.png")
            }.onFailure { println("fav scroll: $it") }

            tab("Zdroje")
            save("07-portaly.png")
            runCatching {
                scrollTo("Další připravené portály")
                save("08-portaly-volitelne.png")
                composeRule.onAllNodes(hasScrollAction())[0].performTouchInput { swipeUp() }
                save("09-portaly-konec.png")
            }.onFailure { println("portal scroll: $it") }

            tab("Nastavení")
            save("10-nastaveni-filtry.png")
            val stops = listOf(
                "Bez nutnosti řidičského průkazu" to "11-nastaveni-filtry-2.png",
                "Obor: administrativa / finance" to "12-nastaveni-filtry-3.png",
                "Obnovit výchozí filtry" to "13-nastaveni-klicova-slova.png",
                "Režim notifikací" to "14-nastaveni-notifikace.png",
                "Jak často kontrolovat portály" to "15-nastaveni-frekvence-wifi.png",
                "Zapnout lokální web na Wi-Fi" to "16-nastaveni-wifi-sdileni.png",
                "Povolit výjimku baterie" to "17-nastaveni-baterie.png"
            )
            for ((t, f) in stops) {
                runCatching { scrollTo(t); save(f) }.onFailure { println("settings $t: $it") }
            }
            runCatching {
                scrollTo("Obnovit výchozí filtry")
                composeRule.onNodeWithText("Obnovit výchozí filtry").performClick()
                save("18-dialog-obnovit-vychozi-filtry.png", dialog = true)
            }.onFailure { println("dialog: $it") }
        }
    }
}
