package com.example

import com.lemonappdev.konsist.api.Konsist
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Enforces the architectural and module boundaries of VT-Neo / PKTerm using Konsist AST analysis
 * and Gradle module dependency verification.
 */
class ArchitectureBoundaryTest {

    companion object {
        private fun resolveRepoRoot(): File {
            val cwd = File(System.getProperty("user.dir") ?: ".").canonicalFile
            return if (File(cwd, "settings.gradle.kts").exists()) {
                cwd
            } else {
                cwd.parentFile ?: cwd
            }
        }

        private data class PackageBoundaryRule(
            val sourcePrefix: String,
            val forbiddenPrefixes: List<String>,
            val forbiddenExact: Set<String> = emptySet(),
        )

        private val boundaryRules = listOf(
            PackageBoundaryRule(
                sourcePrefix = "com.example.speech",
                forbiddenPrefixes = listOf(
                    "com.example.ui.",
                    "com.example.data.",
                    "com.example.kitty.",
                    "com.example.theme.",
                    "com.example.core.",
                    "androidx.compose.",
                    "androidx.room.",
                    "com.jcraft.jsch.",
                ),
            ),
            PackageBoundaryRule(
                sourcePrefix = "com.example.kitty",
                forbiddenPrefixes = listOf(
                    "com.example.ui.",
                    "com.example.data.",
                    "androidx.room.",
                    "com.jcraft.jsch.",
                    "androidx.compose.runtime.",
                    "androidx.compose.material3.",
                    "androidx.compose.foundation.",
                ),
            ),
            PackageBoundaryRule(
                sourcePrefix = "com.example.data",
                forbiddenPrefixes = listOf(
                    "com.example.ui.",
                    "androidx.compose.material3.",
                    "androidx.compose.foundation.",
                ),
            ),
            PackageBoundaryRule(
                sourcePrefix = "com.example.ui.components",
                forbiddenPrefixes = listOf(
                    "com.example.data.db.",
                    "androidx.room.",
                    "com.jcraft.jsch.",
                ),
                forbiddenExact = setOf(
                    "com.example.data.ssh.SshService",
                    "com.example.data.ssh.SshClientManager",
                ),
            ),
            PackageBoundaryRule(
                sourcePrefix = "com.example.ui",
                forbiddenPrefixes = listOf("com.jcraft.jsch."),
            ),
        )

        private fun matchesPackage(packageName: String, prefix: String): Boolean =
            packageName == prefix || packageName.startsWith("$prefix.")

        fun findForbiddenImports(packageName: String, imports: List<String>): List<String> {
            val activeRules = boundaryRules.filter { matchesPackage(packageName, it.sourcePrefix) }
            if (activeRules.isEmpty()) return emptyList()
            return imports.filter { imp ->
                activeRules.any { rule ->
                    imp in rule.forbiddenExact || rule.forbiddenPrefixes.any { imp.startsWith(it) }
                }
            }
        }
    }

    private val repoRoot: File = resolveRepoRoot()
    private val appMainScope by lazy {
        Konsist.scopeFromDirectory("app/src/main/java")
    }
    private val speechKitMainScope by lazy {
        Konsist.scopeFromDirectory("lib/speech-kit/src/main/java")
    }

    @Test
    fun `speech-kit module build script and sources do not depend on app or UI frameworks`() {
        val speechBuildFile = File(repoRoot, "lib/speech-kit/build.gradle.kts")
        assertTrue("Expected lib/speech-kit/build.gradle.kts to exist", speechBuildFile.exists())
        val buildContent = speechBuildFile.readText()
        assertFalse(
            ":lib:speech-kit must never depend on :app",
            buildContent.contains("""project(":app")""") || buildContent.contains("""project(':app')""")
        )

        val violations = mutableListOf<String>()
        speechKitMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val bad = findForbiddenImports(pkg, file.imports.map { it.name })
            bad.forEach { imp -> violations.add("${file.name} ($pkg) -> $imp") }
        }
        assertTrue(
            "Forbidden imports in :lib:speech-kit:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `kitty terminal protocol core is isolated from data, UI, Room, and JSch`() {
        val violations = mutableListOf<String>()
        appMainScope.files
            .filter { (it.packagee?.name ?: "").startsWith("com.example.kitty") }
            .forEach { file ->
                val pkg = file.packagee?.name ?: ""
                val bad = findForbiddenImports(pkg, file.imports.map { it.name })
                bad.forEach { imp -> violations.add("${file.name} ($pkg) -> $imp") }
            }
        assertTrue(
            "Forbidden imports in com.example.kitty domain/protocol core:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `data layer never imports presentation UI packages or Compose widgets`() {
        val violations = mutableListOf<String>()
        appMainScope.files
            .filter { (it.packagee?.name ?: "").startsWith("com.example.data") }
            .forEach { file ->
                val pkg = file.packagee?.name ?: ""
                val bad = findForbiddenImports(pkg, file.imports.map { it.name })
                bad.forEach { imp -> violations.add("${file.name} ($pkg) -> $imp") }
            }
        assertTrue(
            "Forbidden presentation imports in com.example.data:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `reusable UI components and screens do not bypass data abstractions`() {
        val violations = mutableListOf<String>()
        appMainScope.files
            .filter { (it.packagee?.name ?: "").startsWith("com.example.ui") }
            .forEach { file ->
                val pkg = file.packagee?.name ?: ""
                val bad = findForbiddenImports(pkg, file.imports.map { it.name })
                bad.forEach { imp -> violations.add("${file.name} ($pkg) -> $imp") }
            }
        assertTrue(
            "Forbidden data/network imports in com.example.ui:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `ViewModels and Repositories do not expose public MutableStateFlow or MutableSharedFlow`() {
        val violations = mutableListOf<String>()
        appMainScope.classes()
            .filter { it.name.endsWith("ViewModel") || it.name.endsWith("Repository") }
            .forEach { cls ->
                cls.properties()
                    .filter { !it.hasPrivateModifier && !it.hasInternalModifier }
                    .forEach { prop ->
                        val typeName = prop.type?.name ?: ""
                        if (typeName.startsWith("MutableStateFlow") || typeName.startsWith("MutableSharedFlow")) {
                            violations.add("${cls.name}.${prop.name}: $typeName must be private")
                        }
                    }
            }
        assertTrue(
            "Public mutable reactive state exposed by ViewModel/Repository:\n${violations.joinToString("\n")}",
            violations.isEmpty()
        )
    }

    @Test
    fun `forbidden dependency edges are deterministically rejected`() {
        assertFalse(
            "Data importing UI must be rejected",
            findForbiddenImports(
                "com.example.data.ssh",
                listOf("com.example.ui.terminal.TerminalScreen")
            ).isEmpty()
        )
        assertFalse(
            "Reusable UI component importing Room DAO must be rejected",
            findForbiddenImports(
                "com.example.ui.components",
                listOf("com.example.data.db.AppDatabase")
            ).isEmpty()
        )
        assertFalse(
            "Kitty protocol core importing data/SSH must be rejected",
            findForbiddenImports(
                "com.example.kitty",
                listOf("com.example.data.ssh.SshService")
            ).isEmpty()
        )
        assertFalse(
            "speech-kit importing Compose or app UI must be rejected",
            findForbiddenImports(
                "com.example.speech",
                listOf("com.example.ui.MainActivity", "androidx.compose.runtime.Composable")
            ).isEmpty()
        )
    }
}
