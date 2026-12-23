// SPDX-License-Identifier: GPL-3.0-or-later
package local.carnet.android

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.ui.Modifier
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import local.escale.theme.EscaleTheme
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
        note("Reading/Reading.md", "# Reading\n\nBooks for the winter, with short notes.")
        note("Reading/Dune.md", "A desert planet and its spice. Long, slow and good.")
        note("Recipes/Bread.md", "500 g flour, 350 g water, 10 g salt, a little yeast.")
        note("Recipes/Soup.md", "Onions, carrots and lentils, an hour on low heat.")
        return root
    }

    private fun shoot(file: String, content: @androidx.compose.runtime.Composable () -> Unit) =
        captureRoboImage("src/test/screenshots/${file}_$name.png") { EscaleTheme(content) }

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
