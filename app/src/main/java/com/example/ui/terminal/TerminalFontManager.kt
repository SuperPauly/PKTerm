package com.example.ui.terminal

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.kitty.CursorStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class FontSourceType {
    SYSTEM,
    RESOURCE,
    LOCAL_FILE
}

data class TerminalFont(
    val id: String,
    val name: String,
    val description: String,
    val sourceType: FontSourceType,
    val resourceId: Int? = null,
    val filePath: String? = null,
    val isDeletable: Boolean = false
)

enum class UiScalePreset(
    val id: String,
    val label: String,
    val shortBadge: String,
    val densityScale: Float,
    val fontScale: Float,
    val description: String
) {
    XSMALL(
        id = "xsmall",
        label = "XSmall",
        shortBadge = "XS",
        densityScale = 0.74f,
        fontScale = 0.80f,
        description = "Ultra-dense high-resolution UI (~40% more content on screen)"
    ),
    SMALL(
        id = "small",
        label = "Small",
        shortBadge = "S",
        densityScale = 0.85f,
        fontScale = 0.88f,
        description = "Compact high-resolution UI (~25% more content on screen)"
    ),
    MEDIUM(
        id = "medium",
        label = "Medium",
        shortBadge = "M",
        densityScale = 1.00f,
        fontScale = 1.00f,
        description = "Standard balanced UI resolution"
    ),
    LARGE(
        id = "large",
        label = "Large",
        shortBadge = "L",
        densityScale = 1.12f,
        fontScale = 1.10f,
        description = "Larger UI controls & typography"
    ),
    XLARGE(
        id = "xlarge",
        label = "XLarge",
        shortBadge = "XL",
        densityScale = 1.24f,
        fontScale = 1.20f,
        description = "Maximum size UI controls pushed closer together"
    );

    companion object {
        fun fromId(id: String?): UiScalePreset = entries.find { it.id.equals(id, ignoreCase = true) } ?: XSMALL
    }
}

data class TerminalTypographyConfig(
    val fontId: String = TerminalFontManager.FONT_JETBRAINS_NERD,
    val fontSizeSp: Float = 11.5f,
    val lineSpacingMultiplier: Float = 1.12f,
    val invertScrollDirection: Boolean = false,
    val uiScalePreset: UiScalePreset = UiScalePreset.XSMALL,
    val cursorStyle: CursorStyle = CursorStyle.BLOCK
)

class TerminalFontManager {
    companion object {
        const val PREFS_NAME = "terminal_font_preferences"
        private const val KEY_SELECTED_FONT_ID = "selected_font_id"
        private const val KEY_FONT_SIZE_SP = "font_size_sp"
        private const val KEY_LINE_SPACING = "line_spacing_multiplier"
        private const val KEY_INVERT_SCROLL = "invert_scroll_direction"
        private const val KEY_UI_SCALE_PRESET = "ui_scale_preset"
        private const val KEY_CURSOR_STYLE = "cursor_style"
        private const val KEY_CUSTOM_FONTS = "custom_fonts_json"

        const val FONT_SYSTEM = "system_mono"
        const val FONT_JETBRAINS_NERD = "jetbrains_mono_nerd"
        const val FONT_JETBRAINS_MONO = "jetbrains_mono"
        const val FONT_FIRA_CODE = "fira_code"
        const val FONT_ROBOTO_MONO = "roboto_mono"
    }

    private val builtInFonts = listOf(
        TerminalFont(
            id = FONT_JETBRAINS_NERD,
            name = "JetBrains Mono Nerd Font",
            description = "Nerd Font v3 compatible monospace with Powerline, Devicons, Seti-UI & FontAwesome glyphs",
            sourceType = FontSourceType.RESOURCE,
            resourceId = R.font.jetbrains_mono,
            isDeletable = false
        ),
        TerminalFont(
            id = FONT_JETBRAINS_MONO,
            name = "JetBrains Mono",
            description = "High-readability monospaced typeface tailored for developers (+ Nerd Font PUA fallback)",
            sourceType = FontSourceType.RESOURCE,
            resourceId = R.font.jetbrains_mono,
            isDeletable = false
        ),
        TerminalFont(
            id = FONT_FIRA_CODE,
            name = "Fira Code Nerd",
            description = "Monospaced font with programming ligatures & Nerd Font PUA glyphs",
            sourceType = FontSourceType.RESOURCE,
            resourceId = R.font.fira_code,
            isDeletable = false
        ),
        TerminalFont(
            id = FONT_ROBOTO_MONO,
            name = "Roboto Mono",
            description = "Google Material design monospaced geometric font (+ Nerd Font PUA fallback)",
            sourceType = FontSourceType.RESOURCE,
            resourceId = R.font.roboto_mono,
            isDeletable = false
        ),
        TerminalFont(
            id = FONT_SYSTEM,
            name = "System Monospace",
            description = "Default Android platform monospaced typeface (+ Nerd Font PUA fallback)",
            sourceType = FontSourceType.SYSTEM,
            isDeletable = false
        )
    )

    private val _configFlow = MutableStateFlow(TerminalTypographyConfig())
    val configFlow: StateFlow<TerminalTypographyConfig> = _configFlow.asStateFlow()

    private val _availableFontsFlow = MutableStateFlow<List<TerminalFont>>(builtInFonts)
    val availableFontsFlow: StateFlow<List<TerminalFont>> = _availableFontsFlow.asStateFlow()

    private val typefaceCache = mutableMapOf<String, Typeface>()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selectedId = prefs.getString(KEY_SELECTED_FONT_ID, FONT_JETBRAINS_NERD) ?: FONT_JETBRAINS_NERD
        val fontSize = prefs.getFloat(KEY_FONT_SIZE_SP, 11.5f).coerceIn(8.5f, 26f)
        val lineSpacing = prefs.getFloat(KEY_LINE_SPACING, 1.12f).coerceIn(0.9f, 1.8f)
        val invertScroll = prefs.getBoolean(KEY_INVERT_SCROLL, false)
        val uiScalePreset = UiScalePreset.fromId(prefs.getString(KEY_UI_SCALE_PRESET, UiScalePreset.XSMALL.id))
        val cursorStyleStr = prefs.getString(KEY_CURSOR_STYLE, CursorStyle.BLOCK.name) ?: CursorStyle.BLOCK.name
        val cursorStyle = runCatching { CursorStyle.valueOf(cursorStyleStr) }.getOrDefault(CursorStyle.BLOCK)

        val customFonts = loadCustomFonts(context)
        val allFonts = builtInFonts + customFonts
        _availableFontsFlow.value = allFonts

        val validFontId = if (allFonts.any { it.id == selectedId }) selectedId else FONT_JETBRAINS_NERD
        _configFlow.value = TerminalTypographyConfig(
            fontId = validFontId,
            fontSizeSp = fontSize,
            lineSpacingMultiplier = lineSpacing,
            invertScrollDirection = invertScroll,
            uiScalePreset = uiScalePreset,
            cursorStyle = cursorStyle
        )
    }

    fun getAllFonts(context: Context): List<TerminalFont> {
        val custom = loadCustomFonts(context)
        val all = builtInFonts + custom
        _availableFontsFlow.value = all
        return all
    }

    fun getActiveConfig(context: Context): TerminalTypographyConfig {
        if (_availableFontsFlow.value.isEmpty()) {
            init(context)
        }
        return _configFlow.value
    }

    fun updateConfig(
        context: Context,
        fontId: String? = null,
        fontSizeSp: Float? = null,
        lineSpacingMultiplier: Float? = null,
        invertScrollDirection: Boolean? = null,
        uiScalePreset: UiScalePreset? = null,
        cursorStyle: CursorStyle? = null
    ) {
        val current = _configFlow.value
        val newFontId = (fontId ?: current.fontId)
        val newSize = (fontSizeSp ?: current.fontSizeSp).coerceIn(8.5f, 26f)
        val newLineSpacing = (lineSpacingMultiplier ?: current.lineSpacingMultiplier).coerceIn(0.9f, 1.8f)
        val newInvertScroll = invertScrollDirection ?: current.invertScrollDirection
        val newScalePreset = uiScalePreset ?: current.uiScalePreset
        val newCursorStyle = cursorStyle ?: current.cursorStyle

        val updated = TerminalTypographyConfig(
            fontId = newFontId,
            fontSizeSp = newSize,
            lineSpacingMultiplier = newLineSpacing,
            invertScrollDirection = newInvertScroll,
            uiScalePreset = newScalePreset,
            cursorStyle = newCursorStyle
        )

        _configFlow.value = updated

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_SELECTED_FONT_ID, newFontId)
            .putFloat(KEY_FONT_SIZE_SP, newSize)
            .putFloat(KEY_LINE_SPACING, newLineSpacing)
            .putBoolean(KEY_INVERT_SCROLL, newInvertScroll)
            .putString(KEY_UI_SCALE_PRESET, newScalePreset.id)
            .putString(KEY_CURSOR_STYLE, newCursorStyle.name)
            .apply()
    }

    fun getTypeface(context: Context, fontId: String): Typeface {
        typefaceCache[fontId]?.let { return it }

        val font = _availableFontsFlow.value.find { it.id == fontId }
            ?: builtInFonts.find { it.id == fontId }
            ?: builtInFonts.first()

        val tf = try {
            when (font.sourceType) {
                FontSourceType.SYSTEM -> Typeface.MONOSPACE
                FontSourceType.RESOURCE -> {
                    font.resourceId?.let { resId ->
                        ResourcesCompat.getFont(context, resId)
                    } ?: Typeface.MONOSPACE
                }
                FontSourceType.LOCAL_FILE -> {
                    if (font.filePath != null && File(font.filePath).exists()) {
                        Typeface.createFromFile(File(font.filePath))
                    } else {
                        Typeface.MONOSPACE
                    }
                }
            }
        } catch (_: Exception) {
            Typeface.MONOSPACE
        }

        typefaceCache[fontId] = tf
        return tf
    }

    fun importFontFromUri(context: Context, uri: Uri): Result<TerminalFont> {
        return try {
            val contentResolver = context.contentResolver

            // Determine filename
            var fileName: String? = null
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        fileName = cursor.getString(nameIndex)
                    }
                }
            }
            if (fileName.isNullOrBlank()) {
                fileName = uri.lastPathSegment?.substringAfterLast('/') ?: "imported_font.ttf"
            }

            val lowerName = fileName!!.lowercase()
            if (!lowerName.endsWith(".ttf") && !lowerName.endsWith(".otf")) {
                return Result.failure(
                    IllegalArgumentException("Selected file must be a TrueType (.ttf) or OpenType (.otf) font")
                )
            }

            val fontsDir = File(context.filesDir, "terminal_fonts")
            if (!fontsDir.exists()) {
                fontsDir.mkdirs()
            }

            // Copy to temp file to validate
            val tempFile = File.createTempFile("font_check_", ".ttf", context.cacheDir)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return Result.failure(IllegalStateException("Could not read font file stream"))

            // Validate that Android can parse this typeface
            val testTypeface = try {
                Typeface.createFromFile(tempFile)
            } catch (e: Exception) {
                tempFile.delete()
                return Result.failure(IllegalArgumentException("Invalid or unsupported font file format: ${e.message}"))
            }

            if (testTypeface == null) {
                tempFile.delete()
                return Result.failure(IllegalArgumentException("Failed to parse font file"))
            }

            // Derive clean font name
            val cleanDisplayName = fileName!!
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { it.replaceFirstChar { char -> char.uppercase() } }

            val safeId = "custom_" + System.currentTimeMillis() + "_" + fileName!!.filter { it.isLetterOrDigit() }.take(16)
            val destinationFile = File(fontsDir, "$safeId.ttf")
            tempFile.copyTo(destinationFile, overwrite = true)
            tempFile.delete()

            val newFont = TerminalFont(
                id = safeId,
                name = cleanDisplayName,
                description = "Locally imported font: $fileName",
                sourceType = FontSourceType.LOCAL_FILE,
                filePath = destinationFile.absolutePath,
                isDeletable = true
            )

            // Persist to custom fonts registry
            val currentCustom = loadCustomFonts(context).toMutableList()
            currentCustom.add(newFont)
            saveCustomFonts(context, currentCustom)

            // Update state
            val allFonts = builtInFonts + currentCustom
            _availableFontsFlow.value = allFonts

            // Pre-cache typeface
            typefaceCache[safeId] = testTypeface

            // Auto-select the newly imported font
            updateConfig(context, fontId = safeId)

            Result.success(newFont)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun deleteCustomFont(context: Context, fontId: String): Boolean {
        val currentCustom = loadCustomFonts(context).toMutableList()
        val fontToDelete = currentCustom.find { it.id == fontId } ?: return false

        // Remove file
        fontToDelete.filePath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                file.delete()
            }
        }

        currentCustom.removeAll { it.id == fontId }
        saveCustomFonts(context, currentCustom)
        typefaceCache.remove(fontId)

        val allFonts = builtInFonts + currentCustom
        _availableFontsFlow.value = allFonts

        // If the deleted font was selected, revert to JetBrains Mono
        if (_configFlow.value.fontId == fontId) {
            updateConfig(context, fontId = FONT_JETBRAINS_MONO)
        }

        return true
    }

    private fun loadCustomFonts(context: Context): List<TerminalFont> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_CUSTOM_FONTS, null) ?: return emptyList()
        val list = mutableListOf<TerminalFont>()
        try {
            val array = JSONArray(jsonStr)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.getString("id")
                val name = obj.getString("name")
                val desc = obj.optString("description", "Imported custom font")
                val path = obj.getString("filePath")
                if (File(path).exists()) {
                    list.add(
                        TerminalFont(
                            id = id,
                            name = name,
                            description = desc,
                            sourceType = FontSourceType.LOCAL_FILE,
                            filePath = path,
                            isDeletable = true
                        )
                    )
                }
            }
        } catch (_: Exception) {
            // Ignore corrupted preferences
        }
        return list
    }

    private fun saveCustomFonts(context: Context, fonts: List<TerminalFont>) {
        val array = JSONArray()
        for (f in fonts) {
            val obj = JSONObject().apply {
                put("id", f.id)
                put("name", f.name)
                put("description", f.description)
                put("filePath", f.filePath)
            }
            array.put(obj)
        }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_CUSTOM_FONTS, array.toString()).apply()
    }
}
