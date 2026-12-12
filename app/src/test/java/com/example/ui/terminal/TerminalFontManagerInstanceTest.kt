package com.example.ui.terminal

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Regression: font state is instance-owned, not process-global (#52). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalFontManagerInstanceTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(TerminalFontManager.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun `config changes on one instance do not leak into another`() {
        val a = TerminalFontManager()
        val b = TerminalFontManager()
        a.updateConfig(context, fontSizeSp = 20f)
        assertEquals(20f, a.getActiveConfig(context).fontSizeSp, 0.01f)
        assertEquals(TerminalTypographyConfig().fontSizeSp, b.configFlow.value.fontSizeSp, 0.01f)
    }

    @Test
    fun `new instance reloads persisted config via init`() {
        TerminalFontManager().updateConfig(context, fontSizeSp = 18f)
        val fresh = TerminalFontManager()
        fresh.init(context)
        assertEquals(18f, fresh.configFlow.value.fontSizeSp, 0.01f)
    }
}
