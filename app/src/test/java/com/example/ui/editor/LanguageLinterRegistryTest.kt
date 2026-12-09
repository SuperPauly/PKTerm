package com.example.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageLinterRegistryTest {
    @Test
    fun `registry routes every supported extension to diagnostics`() {
        val samples = mapOf(
            "yaml" to ("key:value" to "Missing space after colon"),
            "json" to ("not json" to "must begin with"),
            "toml" to ("= value" to "Missing key"),
            "js" to ("(" to "Unclosed bracket"),
            "ts" to ("interface User" to "Interface declaration missing"),
            "html" to ("</missing>" to "Stray closing tag"),
            "css" to ("a { color: red" to "Unclosed ruleset brace"),
            "py" to ("if ready" to "Missing colon"),
            "go" to ("func main() {}" to "File is missing")
        )

        samples.forEach { (extension, sample) ->
            val diagnostics = LanguageLinterRegistry.lint(sample.first, "sample.$extension")
            assertTrue("$extension should report its sample", diagnostics.any { it.message.contains(sample.second) })
        }
    }

    @Test
    fun `registry accepts compound extensions and paths`() {
        assertTrue(LanguageLinterRegistry.lint("(", "/tmp/app.mjs").isNotEmpty())
        assertTrue(LanguageLinterRegistry.lint("(", "app.cjs").isNotEmpty())
        assertTrue(LanguageLinterRegistry.lint("(", "app.tsx").isNotEmpty())
        assertTrue(LanguageLinterRegistry.lint("</missing>", "index.htm").isNotEmpty())
        assertTrue(LanguageLinterRegistry.lint("a { color: red", "style.scss").isNotEmpty())
    }

    @Test
    fun `registry ignores unknown extensions`() {
        assertEquals(emptyList<LintProblem>(), LanguageLinterRegistry.lint("content", "sample.unknown"))
        assertEquals(emptyList<LintProblem>(), LanguageLinterRegistry.lint("content", "README"))
    }
}
