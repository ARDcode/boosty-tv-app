package ru.ardcode.boostytv.core.auth.pairing

import org.junit.Assert.assertArrayEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * The Apple TV app serves copies of these pairing files. Xcode's synchronized
 * folders cannot reference files outside the tvOS project, so they are copies
 * rather than links -- and a copy that drifts would make Apple TV hand out a
 * different page or bookmark than Android TV. This fails the moment they differ.
 */
class TvOsPairingAssetsTest {

    @Test
    fun `apple tv serves the same pairing page and bookmark as android tv`() {
        // Gradle runs unit tests from the module directory (core/auth).
        val tvos = File("../../tvOS/BoostyTV/Pairing")
        assumeTrue("No tvOS project on this branch", tvos.isDirectory)

        for (name in listOf("page.html", "pairing-page.js", "browser-handoff.js")) {
            val android = checkNotNull(javaClass.getResourceAsStream("/pairing/$name")) {
                "Missing Android pairing resource $name"
            }.use { it.readBytes() }
            assertArrayEquals(
                "tvOS/BoostyTV/Pairing/$name differs from core/auth/src/main/resources/pairing/$name. " +
                    "Copy the Android file over the tvOS one.",
                android,
                File(tvos, name).readBytes(),
            )
        }
    }
}
