package ru.ardcode.boostytv.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CompileProfileTest {
    @get:Rule val folder = TemporaryFolder()

    private fun apk(vararg names: String) = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            names.forEach { zip.putNextEntry(ZipEntry(it)); zip.write(it.toByteArray()) }
        }
    }

    @Test fun `the newest format that the system knows is taken`() {
        val apk = apk("classes.dex", "assets/compile/api31.dm", "assets/compile/api28.dm")
        fun chosen(sdk: Int) = compileProfile(apk, sdk)?.decodeToString()
        assertNull(chosen(27))
        assertEquals("assets/compile/api28.dm", chosen(30))
        assertEquals("assets/compile/api31.dm", chosen(31))
        assertEquals("assets/compile/api31.dm", chosen(36))
    }

    @Test fun `an apk without profiles or a broken file is installed as before`() {
        assertNull(compileProfile(apk("classes.dex"), 34))
        assertNull(compileProfile(folder.newFile().apply { writeText("not a zip") }, 34))
    }
}
