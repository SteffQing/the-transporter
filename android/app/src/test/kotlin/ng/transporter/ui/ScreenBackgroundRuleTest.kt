package ng.transporter.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guard for the screen-background rule (android/CLAUDE.md, DESIGN_CORE.md):
 *
 * Every screen paints its own opaque, full-screen background. The NavHost
 * push/pop transitions overlap the outgoing and incoming screens (the outgoing
 * one only drifts 30% and dims to 0.96), so a transparent screen root lets the
 * previous screen show through and the two screens clash — Splash -> Intro and
 * Skip -> Create account did exactly that.
 *
 * `ScreenColumn` paints `TColor.background` for you; a screen with a custom
 * root must call `.background(TColor.…)` on a `fillMaxSize()` container.
 */
class ScreenBackgroundRuleTest {
    @Test
    fun every_screen_file_paints_an_opaque_root_background() {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null && !File(dir, "src/main/kotlin/ng/transporter").isDirectory) {
            dir = dir.parentFile
        }
        val appDir = requireNotNull(dir) {
            "Could not find src/main/kotlin/ng/transporter from ${System.getProperty("user.dir")}"
        }

        val root = File(appDir, "src/main/kotlin/ng/transporter")
        val screens = root.walkTopDown().filter { it.isFile && it.name.endsWith("Screen.kt") }.toList()
        assertTrue("No *Screen.kt files found under $root", screens.isNotEmpty())

        val opaqueRoot = Regex("""fillMaxSize\(\)\s*\.background\(TColor\.""")
        val offenders = screens.filter { file ->
            val src = file.readText()
            !src.contains("ScreenColumn") && !src.contains("RoadScreen(") && !opaqueRoot.containsMatchIn(src) &&
                !Regex("""ModalBottomSheet\s*\([\s\S]*?containerColor\s*=\s*TColor\.""").containsMatchIn(src)
        }.map { it.name }

        assertTrue(
            "Screens must use ScreenColumn or fillMaxSize().background(TColor.…) on their root: $offenders",
            offenders.isEmpty(),
        )
    }
}
