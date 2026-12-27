// SPDX-License-Identifier: GPL-3.0-or-later
package local.carnet.android

import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import local.escale.theme.EscaleTheme
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

/**
 * The main screens with a small demo vault, drawn on the JVM in light and dark and with Escale's
 * square and round corners. `gradle :app:recordRoborazziDebug` redraws src/test/screenshots.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
class ScreensTest(private val dark: Boolean, private val corner: Int) {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val name = (if (dark) "dark" else "light") + "_r$corner"

    @Before
    fun setUp() {
        if (dark) RuntimeEnvironment.setQualifiers("+night")
        SampleTheme.use(context, corner)
        Hub.init(context)
        Hub.openVault(demoVault())
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (Hub.texts.isNotEmpty()) return@repeat
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun demoVault(): File {
        val root = Files.createTempDirectory("vault").toFile().resolve("Notes").apply { mkdirs() }
        fun note(path: String, text: String) = root.resolve(path).apply { parentFile!!.mkdirs(); writeText(text) }
        note("Welcome.md", "# Welcome\n\nThis vault holds [[Garden]] plans and [[Reading]] notes. #start")
        note("Garden/Garden.md", "# Garden\n\nTomatoes go in after the last frost.\n\n- [ ] Order seeds\n- [x] Fix the fence")
        note("Garden/Compost.md", "Turn the pile every two weeks. #garden")
        note("Garden/Ferns.md", "---\nplace: fern bed\n---\n# Ferns\n\nThe [[Compost]] goes under the **ferns** in spring, and ferns like shade.\n\n- [ ] Buy a fern\n- [x] Trim old ferns\n\n> Ferns are older than flowers.\n\n| Kind | Place |\n| --- | --- |\n| Lady fern | Shade |\n| Rose | Sun |")
        note("Reading/Reading.md", "# Reading\n\nBooks for the winter, with short notes.")
        note("Reading/Dune.md", "A desert planet and its spice. Long, slow and good.")
        note("Recipes/Bread.md", "500 g flour, 350 g water, 10 g salt, a little yeast.")
        note("Recipes/Soup.md", "Onions, carrots and lentils, an hour on low heat.")
        return root
    }

    private fun shoot(file: String, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureRoboImage("src/test/screenshots/${file}_$name.png") { EscaleTheme(content) }

    /** Compose's own test runner opens a plain ComponentActivity, which the app does not declare. */
    private fun useTestActivity() = shadowOf(context.packageManager).addOrUpdateActivity(ActivityInfo().apply {
        this.name = ComponentActivity::class.java.name
        packageName = context.packageName
    })

    @Test
    fun start() {
        Hub.tab?.let { while (it.place != null && it.canBack) Hub.back() }
        shoot("start") { App() }
    }

    @Test
    fun cards() {
        Hub.openView(Place.Cards)
        shoot("cards") { App() }
    }

    /** The graph asks for frames without end, so its clock is moved by hand: waiting for idle would hang. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun graph() {
        useTestActivity()
        Hub.openView(Place.Graph)
        runComposeUiTest {
            mainClock.autoAdvance = false
            setContent { EscaleTheme { App() } }
            mainClock.advanceTimeBy(3_000)
            onRoot().captureRoboImage("src/test/screenshots/graph_$name.png")
        }
    }

    /** Find in the reading view: every match marked, the current one more strongly. */
    @Test
    fun find() = finding("find", reading = true)

    @Test
    fun findEditing() = finding("find_edit", reading = false)

    /** Find in a table: it goes from row to row, here to the last one, which starts off the screen. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun findTable() {
        useTestActivity()
        val plants = List(60) { if (it == 1 || it == 57) "Lady fern $it,Shade" else "Rose $it,Sun" }
        Hub.vault!!.root.resolve("Garden/plants.csv").writeText("Kind,Place\n" + plants.joinToString("\n"))
        Hub.vault!!.scan()
        Hub.openNote("Garden/plants.csv")
        Hub.reading = true
        Finder.open("Garden/plants.csv")
        runComposeUiTest {
            setContent { EscaleTheme { App() } }
            onNode(hasSetTextAction() and isFocused()).performTextInput("fern")
            onNodeWithText("1/2").assertExists()
            onNodeWithText("Lady fern 57").assertDoesNotExist()
            onNodeWithContentDescription("Next match").performClick()
            onNodeWithText("Lady fern 57").assertIsDisplayed()
            onRoot().captureRoboImage("src/test/screenshots/find_table_$name.png")
        }
        Finder.close()
    }

    /** A match that appears while typing in the note is counted, and never selected: the next letter would replace it. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun typingAMatchKeepsTheCursor() {
        useTestActivity()
        Hub.openNote("Garden/Compost.md")
        Hub.reading = false
        Finder.open("Garden/Compost.md")
        runComposeUiTest {
            setContent { EscaleTheme { App() } }
            onNode(hasSetTextAction() and isFocused()).performTextInput("moss")
            waitForIdle()
            assertEquals(0, Finder.count)
            val doc = Hub.doc("Garden/Compost.md")!!
            val text = doc.value.text + " moss"
            runOnIdle { doc.value = TextFieldValue(text, TextRange(text.length)) }
            onNodeWithText("1/1").assertExists()
            assertEquals(TextRange(text.length), doc.value.selection)
        }
        Finder.close()
    }

    /** Drives the bar in a live screen, so the count and the current match have settled in the picture. */
    @OptIn(ExperimentalTestApi::class)
    private fun finding(file: String, reading: Boolean) {
        useTestActivity()
        Hub.openNote("Garden/Ferns.md")
        Hub.reading = reading
        Finder.open("Garden/Ferns.md")
        runComposeUiTest {
            setContent { EscaleTheme { App() } }
            onNodeWithText("Find in note").assertExists()
            onNode(hasSetTextAction() and isFocused()).performTextInput("fern")
            onNodeWithText("1/8").assertExists()
            onNodeWithContentDescription("Previous match").performClick()
            onNodeWithText("8/8").assertExists()
            repeat(3) { onNodeWithContentDescription("Next match").performClick() }
            onNodeWithText("3/8").assertExists()
            onRoot().captureRoboImage("src/test/screenshots/${file}_$name.png")
            onNodeWithContentDescription("Close").performClick()
            onNodeWithText("3/8").assertDoesNotExist()
        }
    }

    @Test
    fun files() {
        Side.tab = SideTab.Files
        Side.setExpanded(setOf("Garden"))
        shoot("files") { ModalDrawerSheet(Modifier.fillMaxSize()) { Sidebar({}, {}, { _, _ -> }) } }
    }

    @Test
    fun search() {
        Side.search("the")
        shoot("search") { ModalDrawerSheet(Modifier.fillMaxSize()) { Sidebar({}, {}, { _, _ -> }) } }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "dark={0} corner={1}")
        fun cases() = listOf(arrayOf<Any>(false, 0), arrayOf<Any>(false, 24), arrayOf<Any>(true, 0), arrayOf<Any>(true, 24))
    }
}
