package com.example

import com.example.stamp.StampLogoStorage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SecuritySafeguardsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `stamp logo confinement blocks parent traversal and sibling prefix bypasses`() {
        val filesDir = tempFolder.newFolder("app_files")
        val logoDir = File(filesDir, "stamp_logos").apply { mkdirs() }
        val siblingDir = File(filesDir, "stamp_logos_evil").apply { mkdirs() }

        val validLogo = File(logoDir, "custom_logo_1700000000.png")
        val parentTraversal = File(logoDir, "../../etc/passwd")
        val siblingBypass = File(siblingDir, "custom_logo_evil.png")
        val exactDir = File(filesDir, "stamp_logos")

        assertTrue(StampLogoStorage.isPathInsideDirectory(logoDir, validLogo))
        assertFalse(StampLogoStorage.isPathInsideDirectory(logoDir, parentTraversal))
        assertFalse(StampLogoStorage.isPathInsideDirectory(logoDir, siblingBypass))
        assertFalse(StampLogoStorage.isPathInsideDirectory(logoDir, exactDir))
    }
}
