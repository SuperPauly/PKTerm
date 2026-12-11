package com.example

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.declaration.KoObjectDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration
import com.lemonappdev.konsist.api.provider.KoNameProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Enforces the architectural, vertical-slice, and module boundaries of VT-Neo / PKTerm using
 * Konsist AST analysis and Gradle module dependency verification.
 */
class ArchitectureBoundaryTest {

    companion object {
        private const val FEATURE_PACKAGE_PREFIX = "com.example.feature."
        private const val CORE_CONTRACTS_PREFIX = "com.example.core.contracts"
        private const val CORE_DOMAIN_PREFIX = "com.example.core."
        private const val SLICE_LOC_CAP = 450

        /**
         * Explicit shrinking allowlist for pre-existing mutable singleton state (`object` /
         * `companion object` holding `var`, `MutableStateFlow`, `MutableSharedFlow`,
         * `ConcurrentHashMap`, mutable collections, atomics, etc.).
         * Remove each entry as its phase migrates state into scoped containers/runtime (P1–P4).
         */
        internal val LEGACY_MUTABLE_SINGLETON_ALLOWLIST: Set<String> = setOf(
            "com.example.data.linux.EmbeddedLinuxManager.Companion",
            "com.example.data.security.BiometricKeyGate",
            "com.example.data.shortcuts.ShortcutsYamlManager",
            "com.example.data.ssh.SshKeepAliveService.Companion",
            "com.example.ui.terminal.OscNotificationMonitorService.Companion",
            "com.example.ui.terminal.TerminalFontManager",
            "com.example.ui.terminal.TerminalNotificationManager",
        )

        /**
         * Explicit shrinking allowlist for pre-existing `*Screen`, `*Sheet`, and `*Dialog(s)` UI
         * files that still import infrastructure directly (Room, Keystore, JSch, SSH/SFTP/file I/O).
         * Emptied as screens migrate onto feature shells/contracts in P2–P4 (#22).
         */
        internal val LEGACY_UI_INFRA_ALLOWLIST: Set<String> = setOf(
            "com.example.ui.connections.HostListScreen.kt",
            "com.example.ui.editor.FedCodeEditorScreen.kt",
            "com.example.ui.keys.EncryptedKeystoreVaultDialog.kt",
            "com.example.ui.keys.KeyExportImportDialogs.kt",
            "com.example.ui.keys.KeyManagementScreen.kt",
            "com.example.ui.macros.MacroManagerScreen.kt",
            "com.example.ui.sessions.EditSessionDialog.kt",
            "com.example.ui.sessions.SavedSessionsScreen.kt",
            "com.example.ui.sftp.SftpExplorerScreen.kt",
        )

        /**
         * Explicit shrinking allowlist for pre-existing Android-coupled bootstrap files living in
         * `com.example.core` prior to the `core/contracts` and `core/runtime` split.
         */
        internal val LEGACY_CORE_ANDROID_ALLOWLIST: Set<String> = emptySet()

        private val pureCoreForbiddenPrefixes = listOf(
            "android.",
            "androidx.activity.",
            "androidx.compose.",
            "androidx.core.",
            "androidx.datastore.",
            "androidx.lifecycle.",
            "androidx.room.",
            "com.example.data.db.",
            "com.example.data.security.",
            "com.example.data.ssh.",
            "com.example.feature.",
            "com.example.ui.",
            "com.google.firebase.",
            "com.jcraft.jsch.",
            "java.io.",
            "java.net.",
            "java.nio.channels.",
            "java.nio.file.",
            "okhttp3.",
            "retrofit2.",
        )

        private val pureReducerForbiddenPrefixes = listOf(
            "android.",
            "androidx.activity.",
            "androidx.compose.",
            "androidx.core.",
            "androidx.datastore.",
            "androidx.lifecycle.",
            "androidx.room.",
            "com.example.data.db.",
            "com.example.data.security.",
            "com.example.data.ssh.",
            "com.example.ui.",
            "com.google.firebase.",
            "com.jcraft.jsch.",
            "java.io.",
            "java.net.",
            "java.nio.channels.",
            "java.nio.file.",
            "okhttp3.",
            "retrofit2.",
        )

        private val uiInfraForbiddenPrefixes = listOf(
            "android.security.keystore.",
            "androidx.room.",
            "com.example.data.db.",
            "com.jcraft.jsch.",
            "java.io.",
            "java.net.",
            "java.nio.channels.",
            "java.nio.file.",
            "okhttp3.",
            "retrofit2.",
        )

        private val uiInfraForbiddenExact = setOf(
            "com.example.data.security.KeystoreManager",
            "com.example.data.ssh.LocalFileManager",
            "com.example.data.ssh.SftpClientManager",
            "com.example.data.ssh.SshClientManager",
            "com.example.data.ssh.SshService",
            "java.security.KeyStore",
        )

        private val mutableStateTokens = listOf(
            "MutableStateFlow",
            "MutableSharedFlow",
            "MutableState",
            "Channel",
            "ConcurrentHashMap",
            "ConcurrentLinkedQueue",
            "ConcurrentLinkedDeque",
            "ConcurrentSkipListMap",
            "ConcurrentSkipListSet",
            "CopyOnWriteArrayList",
            "CopyOnWriteArraySet",
            "ArrayDeque",
            "HashMap",
            "LinkedHashMap",
            "HashSet",
            "LinkedHashSet",
            "ArrayList",
            "MutableMap",
            "MutableList",
            "MutableSet",
            "mutableMapOf",
            "mutableListOf",
            "mutableSetOf",
            "mutableStateOf",
            "mutableIntStateOf",
            "mutableLongStateOf",
            "mutableFloatStateOf",
            "mutableDoubleStateOf",
            "mutableStateListOf",
            "mutableStateMapOf",
            "AtomicBoolean",
            "AtomicInteger",
            "AtomicLong",
            "AtomicReference",
            "LruCache",
            "StringBuilder",
            "StringBuffer",
        )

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

        fun extractFeatureSliceName(packageOrImport: String): String? {
            if (!packageOrImport.startsWith(FEATURE_PACKAGE_PREFIX)) return null
            val remainder = packageOrImport.removePrefix(FEATURE_PACKAGE_PREFIX)
            val slice = remainder.substringBefore('.')
            return slice.takeIf { it.isNotEmpty() && it.first().isLowerCase() }
        }

        fun findCrossSliceImports(packageName: String, imports: List<String>): List<String> {
            val ownSlice = extractFeatureSliceName(packageName) ?: return emptyList()
            return imports.filter { imp ->
                val targetSlice = extractFeatureSliceName(imp)
                targetSlice != null && targetSlice != ownSlice
            }
        }

        fun findPureBoundaryViolations(
            packageName: String,
            fileName: String,
            imports: List<String>,
        ): List<String> {
            val isReducerFile = fileName.endsWith("Reducer.kt")
            val isCoreContracts = matchesPackage(packageName, CORE_CONTRACTS_PREFIX)
            val isCoreDomain = packageName == "com.example.core" || packageName.startsWith(CORE_DOMAIN_PREFIX)
            val fileKey = "$packageName.$fileName"
            val isPureTarget = isReducerFile || isCoreContracts || isCoreDomain
            val isLegacyAllowlisted = !isReducerFile && !isCoreContracts && fileKey in LEGACY_CORE_ANDROID_ALLOWLIST
            val forbidden = if (isReducerFile) pureReducerForbiddenPrefixes else pureCoreForbiddenPrefixes
            return if (!isPureTarget || isLegacyAllowlisted) {
                emptyList()
            } else {
                imports.filter { imp -> forbidden.any { imp.startsWith(it) } }
            }
        }

        fun isUiSurfaceFileName(fileName: String): Boolean {
            if (!fileName.endsWith(".kt")) return false
            val stem = fileName.removeSuffix(".kt")
            return stem.endsWith("Screen") ||
                stem.endsWith("Sheet") ||
                stem.endsWith("Dialog") ||
                stem.endsWith("Dialogs")
        }

        fun rawUiInfrastructureImports(fileName: String, imports: List<String>): List<String> =
            if (!isUiSurfaceFileName(fileName)) {
                emptyList()
            } else {
                imports.filter { imp ->
                    imp in uiInfraForbiddenExact || uiInfraForbiddenPrefixes.any { imp.startsWith(it) }
                }
            }

        fun findUiInfrastructureViolations(
            packageName: String,
            fileName: String,
            imports: List<String>,
        ): List<String> =
            if ("$packageName.$fileName" in LEGACY_UI_INFRA_ALLOWLIST) {
                emptyList()
            } else {
                rawUiInfrastructureImports(fileName, imports)
            }

        fun isMutablePropertySnippet(isVar: Boolean, typeName: String?, propertyText: String): Boolean {
            val normalizedType = typeName.orEmpty()
            val hasMutableType = mutableStateTokens.any { token ->
                normalizedType == token || normalizedType.startsWith("$token<") || normalizedType.contains(".$token")
            }
            val initializer = propertyText.substringAfter('=', missingDelimiterValue = "")
            val hasMutableInitializer = mutableStateTokens.any { token ->
                Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(initializer)
            }
            return isVar || hasMutableType || hasMutableInitializer
        }

        fun isSliceLocTarget(packageName: String): Boolean =
            packageName == "com.example.feature" ||
                packageName.startsWith(FEATURE_PACKAGE_PREFIX) ||
                matchesPackage(packageName, CORE_CONTRACTS_PREFIX)

        fun countLines(text: String): Int =
            if (text.isEmpty()) 0 else text.lineSequence().count()

        fun expectedReducerTestRelativePath(packageName: String, reducerName: String): String {
            val pkgPath = packageName.replace('.', '/')
            return if (pkgPath.isEmpty()) "${reducerName}Test.kt" else "$pkgPath/${reducerName}Test.kt"
        }

        private fun formatObjectKey(obj: KoObjectDeclaration): String {
            val pkg = obj.packagee?.name.orEmpty()
            val fq = obj.fullyQualifiedName
            if (!fq.isNullOrBlank()) return fq
            val parent = (obj.containingDeclaration as? KoNameProvider)?.name
            val localName = if (obj.hasCompanionModifier) {
                listOfNotNull(parent, obj.name.ifBlank { "Companion" }).joinToString(".")
            } else {
                obj.name
            }
            return listOf(pkg, localName).filter { it.isNotBlank() }.joinToString(".")
        }

        private fun isMutableSingletonProperty(prop: KoPropertyDeclaration): Boolean =
            isMutablePropertySnippet(
                isVar = prop.isVar,
                typeName = prop.type?.name,
                propertyText = prop.text,
            )
    }

    private val repoRoot: File = resolveRepoRoot()
    private val appMainScope by lazy {
        Konsist.scopeFromDirectory("app/src/main/java")
    }
    private val speechKitMainScope by lazy {
        Konsist.scopeFromDirectory("lib/speech-kit/src/main/java")
    }

    @Test
    fun `terminal destination delegates Room access to app wiring`() {
        val source = File(repoRoot, "app/src/main/java/com/example/ui/terminal/TerminalContent.kt").readText()
        assertFalse("Terminal UI must not take AppDatabase", source.contains("AppDatabase"))
        assertFalse("Terminal UI must not query the macro DAO", source.contains("macroDao()"))
        assertFalse(
            "Legacy TerminalScreen entry point must be retired",
            File(repoRoot, "app/src/main/java/com/example/ui/terminal/TerminalScreen.kt").exists(),
        )
    }

    @Test
    fun `palette overlay belongs to the feature and does not own shortcut storage`() {
        val source = File(repoRoot, "app/src/main/java/com/example")
        val overlay = File(source, "feature/palette/GlobalCommandPaletteOverlay.kt")
        assertTrue("Palette overlay must live in its feature slice", overlay.isFile)
        assertFalse("Palette UI must not own shortcut storage", overlay.readText().contains("ShortcutsYamlManager"))
    }

    @Test
    fun `speech-kit module build script and sources do not depend on app or UI frameworks`() {
        val speechBuildFile = File(repoRoot, "lib/speech-kit/build.gradle.kts")
        assertTrue("Expected lib/speech-kit/build.gradle.kts to exist", speechBuildFile.exists())
        val buildContent = speechBuildFile.readText()
        assertFalse(
            ":lib:speech-kit must never depend on :app. Repair: remove the project(\":app\") dependency from lib/speech-kit/build.gradle.kts.",
            buildContent.contains("""project(":app")""") || buildContent.contains("""project(':app')"""),
        )

        val violations = mutableListOf<String>()
        speechKitMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val bad = findForbiddenImports(pkg, file.imports.map { it.name })
            bad.forEach { imp -> violations.add("${file.name} ($pkg) -> $imp") }
        }
        assertTrue(
            "Forbidden imports in :lib:speech-kit:\n${violations.joinToString("\n")}\n" +
                "Repair: keep :lib:speech-kit pure speech infrastructure; pass callbacks or shared contracts from :app.",
            violations.isEmpty(),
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
            "Forbidden imports in com.example.kitty domain/protocol core:\n${violations.joinToString("\n")}\n" +
                "Repair: inject data/UI collaborators via interfaces or callbacks instead of importing them in com.example.kitty.",
            violations.isEmpty(),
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
            "Forbidden presentation imports in com.example.data:\n${violations.joinToString("\n")}\n" +
                "Repair: emit domain events or StateFlow models from com.example.data and render them in UI/feature slices.",
            violations.isEmpty(),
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
            "Forbidden data/network imports in com.example.ui:\n${violations.joinToString("\n")}\n" +
                "Repair: route network/DB access through feature shells, ports, or repositories instead of importing JSch/Room directly.",
            violations.isEmpty(),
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
            "Public mutable reactive state exposed by ViewModel/Repository:\n${violations.joinToString("\n")}\n" +
                "Repair: keep MutableStateFlow/MutableSharedFlow private and expose read-only StateFlow/SharedFlow via asStateFlow()/asSharedFlow().",
            violations.isEmpty(),
        )
    }

    // --- Six Vertical-Slice Architecture Boundaries (Issue #10) ---

    @Test
    fun `rule 1 - feature slices never import other feature slices directly`() {
        val violations = mutableListOf<String>()
        appMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val bad = findCrossSliceImports(pkg, file.imports.map { it.name })
            bad.forEach { imp ->
                violations.add("${file.nameWithExtension} ($pkg) -> $imp")
            }
        }
        assertTrue(
            "Rule 1 violation: cross-slice imports between com.example.feature.<slice> packages are forbidden:\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: move shared ADTs, IDs, events, or ports into com.example.core.contracts and register cross-slice contributions via FeatureContribution / AppRegistry.",
            violations.isEmpty(),
        )
    }

    @Test
    fun `rule 2 - pure reducers and core contracts or domain files forbid Android, Compose, Room, JSch, and blocking IO`() {
        val violations = mutableListOf<String>()
        val seenAllowlistedCoreFiles = mutableSetOf<String>()

        appMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val fileKey = "$pkg.${file.nameWithExtension}"
            if (fileKey in LEGACY_CORE_ANDROID_ALLOWLIST) {
                seenAllowlistedCoreFiles.add(fileKey)
            }
            val bad = findPureBoundaryViolations(pkg, file.nameWithExtension, file.imports.map { it.name })
            bad.forEach { imp ->
                violations.add("${file.nameWithExtension} ($pkg) -> $imp")
            }
        }

        val staleAllowlist = LEGACY_CORE_ANDROID_ALLOWLIST - seenAllowlistedCoreFiles
        assertTrue(
            "Rule 2 violation: pure *Reducer, com.example.core.contracts, or core domain files imported forbidden platform/IO dependencies:\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: keep reducers and core contracts pure Kotlin (stdlib + coroutines only); move Android/Room/JSch/IO side effects into a *Shell or data adapter.",
            violations.isEmpty(),
        )
        assertTrue(
            "Stale entries in LEGACY_CORE_ANDROID_ALLOWLIST: $staleAllowlist\n" +
                "Repair: remove migrated entries from LEGACY_CORE_ANDROID_ALLOWLIST so the allowlist stays tight.",
            staleAllowlist.isEmpty(),
        )
    }

    @Test
    fun `rule 3 - no new mutable singleton state in object or companion object declarations`() {
        val violations = mutableListOf<String>()
        val objectsWithMutableState = mutableSetOf<String>()

        appMainScope.objects().forEach { obj ->
            val mutableProps = obj.properties(includeNested = false).filter { isMutableSingletonProperty(it) }
            if (mutableProps.isEmpty()) return@forEach

            val objKey = formatObjectKey(obj)
            objectsWithMutableState.add(objKey)
            if (objKey in LEGACY_MUTABLE_SINGLETON_ALLOWLIST) return@forEach

            mutableProps.forEach { prop ->
                val kind = prop.type?.name ?: if (prop.isVar) "var" else "mutable initializer"
                violations.add("$objKey.${prop.name} ($kind)")
            }
        }

        val staleAllowlist = LEGACY_MUTABLE_SINGLETON_ALLOWLIST - objectsWithMutableState
        assertTrue(
            "Rule 3 violation: new mutable singleton state detected in `object` / `companion object`:\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: move mutable state into an instance class owned by AppContainer or FeatureRuntime instead of a global singleton.",
            violations.isEmpty(),
        )
        assertTrue(
            "Stale entries in LEGACY_MUTABLE_SINGLETON_ALLOWLIST (no longer hold mutable state): $staleAllowlist\n" +
                "Repair: remove cleaned-up singletons from LEGACY_MUTABLE_SINGLETON_ALLOWLIST to shrink the baseline.",
            staleAllowlist.isEmpty(),
        )
    }

    @Test
    fun `rule 4 - Screen, Sheet, and Dialog UI files forbid infrastructure imports`() {
        val violations = mutableListOf<String>()
        val allowlistStillViolating = mutableSetOf<String>()

        appMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val fileName = file.nameWithExtension
            val rawBad = rawUiInfrastructureImports(fileName, file.imports.map { it.name })
            if (rawBad.isEmpty()) return@forEach

            val fileKey = "$pkg.$fileName"
            if (fileKey in LEGACY_UI_INFRA_ALLOWLIST) {
                allowlistStillViolating.add(fileKey)
            } else {
                rawBad.forEach { imp -> violations.add("$fileKey -> $imp") }
            }
        }

        val staleAllowlist = LEGACY_UI_INFRA_ALLOWLIST - allowlistStillViolating
        assertTrue(
            "Rule 4 violation: UI *Screen/*Sheet/*Dialog files imported infrastructure directly (Room, JSch, Keystore, file/network IO):\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: pass state snapshots and event callbacks into Composables; execute DB/SSH/Keystore/IO effects inside a feature *Shell or repository.",
            violations.isEmpty(),
        )
        assertTrue(
            "Stale entries in LEGACY_UI_INFRA_ALLOWLIST (already clean): $staleAllowlist\n" +
                "Repair: remove migrated UI files from LEGACY_UI_INFRA_ALLOWLIST to shrink the baseline.",
            staleAllowlist.isEmpty(),
        )
    }

    @Test
    fun `rule 5 - feature and core contracts files stay within 450 LOC cap`() {
        val violations = mutableListOf<String>()
        appMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            if (!isSliceLocTarget(pkg)) return@forEach
            val lineCount = countLines(file.text)
            if (lineCount > SLICE_LOC_CAP) {
                violations.add("$pkg.${file.nameWithExtension}: $lineCount LOC (max $SLICE_LOC_CAP)")
            }
        }
        assertTrue(
            "Rule 5 violation: files in com.example.feature.* or com.example.core.contracts.* exceed $SLICE_LOC_CAP LOC:\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: split into single-responsibility slice files (*Contract.kt, *Reducer.kt, *Shell.kt, *Screen.kt, *Plugin.kt) or cohesive helpers.",
            violations.isEmpty(),
        )
    }

    @Test
    fun `rule 6 - every Reducer has a colocated ReducerTest in app src test`() {
        val testRoots = listOf(
            File(repoRoot, "app/src/test/java"),
            File(repoRoot, "app/src/test/kotlin"),
        )
        val violations = mutableListOf<String>()

        appMainScope.files.forEach { file ->
            val pkg = file.packagee?.name ?: ""
            val reducerDeclarations = (
                file.classes(includeNested = false).map { it.name } +
                    file.objects(includeNested = false).map { it.name }
                ).filter { it.endsWith("Reducer") }

            val expectedNames = if (reducerDeclarations.isNotEmpty()) {
                reducerDeclarations
            } else if (file.nameWithExtension.endsWith("Reducer.kt")) {
                listOf(file.nameWithExtension.removeSuffix(".kt"))
            } else {
                emptyList()
            }

            expectedNames.distinct().forEach { reducerName ->
                val expectedRelPath = expectedReducerTestRelativePath(pkg, reducerName)
                val exists = testRoots.any { root -> File(root, expectedRelPath).exists() }
                if (!exists) {
                    violations.add("$pkg.$reducerName -> missing app/src/test/java/$expectedRelPath")
                }
            }
        }

        assertTrue(
            "Rule 6 violation: every *Reducer requires a colocated *ReducerTest in app/src/test/java:\n" +
                "${violations.joinToString("\n")}\n" +
                "Repair: add pure JVM unit tests in app/src/test/java/<same-package>/<Name>ReducerTest.kt covering state transitions and emitted effects.",
            violations.isEmpty(),
        )
    }

    @Test
    fun `forbidden dependency edges are deterministically rejected`() {
        assertFalse(
            "Data importing UI must be rejected",
            findForbiddenImports(
                "com.example.data.ssh",
                listOf("com.example.ui.terminal.TerminalScreen"),
            ).isEmpty(),
        )
        assertFalse(
            "Reusable UI component importing Room DAO must be rejected",
            findForbiddenImports(
                "com.example.ui.components",
                listOf("com.example.data.db.AppDatabase"),
            ).isEmpty(),
        )
        assertFalse(
            "Kitty protocol core importing data/SSH must be rejected",
            findForbiddenImports(
                "com.example.kitty",
                listOf("com.example.data.ssh.SshService"),
            ).isEmpty(),
        )
        assertFalse(
            "speech-kit importing Compose or app UI must be rejected",
            findForbiddenImports(
                "com.example.speech",
                listOf("com.example.ui.MainActivity", "androidx.compose.runtime.Composable"),
            ).isEmpty(),
        )
    }

    @Test
    fun `rules 1 and 2 detectors reject cross-slice and impure reducer or contract imports`() {
        assertEquals(
            listOf("com.example.feature.voice.VoiceState"),
            findCrossSliceImports(
                "com.example.feature.terminal",
                listOf(
                    "com.example.feature.terminal.TerminalState",
                    "com.example.core.contracts.Outcome",
                    "com.example.feature.voice.VoiceState",
                ),
            ),
        )
        assertTrue(
            "Same-slice and core.contracts imports must be allowed",
            findCrossSliceImports(
                "com.example.feature.terminal.ui",
                listOf(
                    "com.example.feature.terminal.TerminalReducer",
                    "com.example.core.contracts.FeatureContribution",
                ),
            ).isEmpty(),
        )
        assertEquals(
            listOf(
                "android.content.Context",
                "androidx.compose.runtime.Composable",
                "androidx.room.Dao",
                "com.jcraft.jsch.Session",
                "java.io.File",
            ),
            findPureBoundaryViolations(
                "com.example.feature.terminal",
                "TerminalReducer.kt",
                listOf(
                    "kotlinx.coroutines.flow.Flow",
                    "android.content.Context",
                    "androidx.compose.runtime.Composable",
                    "androidx.room.Dao",
                    "com.jcraft.jsch.Session",
                    "java.io.File",
                ),
            ),
        )
        assertEquals(
            listOf("android.net.Uri", "com.example.feature.terminal.TerminalState"),
            findPureBoundaryViolations(
                "com.example.core.contracts",
                "Ids.kt",
                listOf("kotlin.jvm.JvmInline", "android.net.Uri", "com.example.feature.terminal.TerminalState"),
            ),
        )
    }

    @Test
    fun `rules 3 through 6 detectors reject mutable singletons, UI infra imports, LOC overflow, and missing reducer tests`() {
        assertTrue(isMutablePropertySnippet(isVar = true, typeName = "Int", propertyText = "private var count = 0"))
        assertTrue(
            isMutablePropertySnippet(
                isVar = false,
                typeName = "MutableStateFlow<Int>",
                propertyText = "private val state = MutableStateFlow(0)",
            ),
        )
        assertTrue(
            isMutablePropertySnippet(
                isVar = false,
                typeName = null,
                propertyText = "private val cache = ConcurrentHashMap<String, String>()",
            ),
        )
        assertFalse(
            isMutablePropertySnippet(
                isVar = false,
                typeName = "List<String>",
                propertyText = "val defaults: List<String> = listOf(\"a\", \"b\")",
            ),
        )
        assertEquals(
            listOf("androidx.room.Room", "com.jcraft.jsch.JSch", "java.io.File"),
            findUiInfrastructureViolations(
                "com.example.feature.vault",
                "VaultScreen.kt",
                listOf(
                    "androidx.compose.material3.Text",
                    "androidx.room.Room",
                    "com.jcraft.jsch.JSch",
                    "java.io.File",
                ),
            ),
        )
        assertTrue(
            "Non-UI Shell files are allowed to wire infrastructure",
            findUiInfrastructureViolations(
                "com.example.feature.vault",
                "VaultShell.kt",
                listOf("androidx.room.Room", "java.io.File"),
            ).isEmpty(),
        )
        assertTrue(isSliceLocTarget("com.example.feature.terminal"))
        assertTrue(isSliceLocTarget("com.example.core.contracts"))
        assertFalse(isSliceLocTarget("com.example.ui.terminal"))
        assertEquals(451, countLines((1..451).joinToString("\n") { "val line$it = $it" }))
        assertEquals(
            "com/example/feature/terminal/TerminalReducerTest.kt",
            expectedReducerTestRelativePath("com.example.feature.terminal", "TerminalReducer"),
        )
    }
}
