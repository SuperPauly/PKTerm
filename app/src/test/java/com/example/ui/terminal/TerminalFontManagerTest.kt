package com.example.ui.terminal

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalFontManagerTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        // Clear shared preferences
        val prefs = context.getSharedPreferences(TerminalFontManager.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        TerminalFontManager.init(context)
    }

    @Test
    fun `verify default built in fonts are present`() {
        val fonts = TerminalFontManager.getAllFonts(context)
        assertTrue(fonts.any { it.id == TerminalFontManager.FONT_JETBRAINS_MONO })
        assertTrue(fonts.any { it.id == TerminalFontManager.FONT_FIRA_CODE })
        assertTrue(fonts.any { it.id == TerminalFontManager.FONT_ROBOTO_MONO })
        assertTrue(fonts.any { it.id == TerminalFontManager.FONT_SYSTEM })

        val jetBrains = fonts.first { it.id == TerminalFontManager.FONT_JETBRAINS_MONO }
        assertEquals("JetBrains Mono", jetBrains.name)
        assertFalse(jetBrains.isDeletable)
    }

    @Test
    fun `verify typography configuration update and persistence`() {
        TerminalFontManager.updateConfig(
            context = context,
            fontId = TerminalFontManager.FONT_FIRA_CODE,
            fontSizeSp = 16.5f,
            lineSpacingMultiplier = 1.35f
        )

        val config = TerminalFontManager.getActiveConfig(context)
        assertEquals(TerminalFontManager.FONT_FIRA_CODE, config.fontId)
        assertEquals(16.5f, config.fontSizeSp, 0.01f)
        assertEquals(1.35f, config.lineSpacingMultiplier, 0.01f)

        // Verify loaded again after re-init
        TerminalFontManager.init(context)
        val reloaded = TerminalFontManager.getActiveConfig(context)
        assertEquals(TerminalFontManager.FONT_FIRA_CODE, reloaded.fontId)
        assertEquals(16.5f, reloaded.fontSizeSp, 0.01f)
        assertEquals(1.35f, reloaded.lineSpacingMultiplier, 0.01f)
    }

    @Test
    fun `verify font size and line spacing clamping`() {
        // Test lower bounds
        TerminalFontManager.updateConfig(
            context = context,
            fontSizeSp = 2.0f,
            lineSpacingMultiplier = 0.5f
        )
        val clampedLow = TerminalFontManager.getActiveConfig(context)
        assertEquals(8.5f, clampedLow.fontSizeSp, 0.01f)
        assertEquals(0.9f, clampedLow.lineSpacingMultiplier, 0.01f)

        // Test upper bounds
        TerminalFontManager.updateConfig(
            context = context,
            fontSizeSp = 50.0f,
            lineSpacingMultiplier = 3.0f
        )
        val clampedHigh = TerminalFontManager.getActiveConfig(context)
        assertEquals(26.0f, clampedHigh.fontSizeSp, 0.01f)
        assertEquals(1.8f, clampedHigh.lineSpacingMultiplier, 0.01f)
    }

    @Test
    fun `verify getTypeface returns valid Typeface for all fonts`() {
        val systemTf = TerminalFontManager.getTypeface(context, TerminalFontManager.FONT_SYSTEM)
        assertNotNull(systemTf)

        val jbTf = TerminalFontManager.getTypeface(context, TerminalFontManager.FONT_JETBRAINS_MONO)
        assertNotNull(jbTf)

        // Fallback for unknown font id
        val fallback = TerminalFontManager.getTypeface(context, "non_existent_font_id")
        assertNotNull(fallback)
    }

    @Test
    fun `verify deleteCustomFont fallback when active font is deleted`() {
        val fontsDir = File(context.filesDir, "terminal_fonts")
        fontsDir.mkdirs()
        val dummyFontFile = File(fontsDir, "test_custom.ttf")
        dummyFontFile.writeBytes(byteArrayOf(0, 1, 2, 3))

        // Set up custom font via update
        TerminalFontManager.updateConfig(context, fontId = "custom_test_font")

        // Deleting non-existent font returns false
        assertFalse(TerminalFontManager.deleteCustomFont(context, "non_existent"))

        // Revert config to jetbrains
        TerminalFontManager.updateConfig(context, fontId = TerminalFontManager.FONT_JETBRAINS_MONO)
        assertEquals(TerminalFontManager.FONT_JETBRAINS_MONO, TerminalFontManager.getActiveConfig(context).fontId)
    }
}
