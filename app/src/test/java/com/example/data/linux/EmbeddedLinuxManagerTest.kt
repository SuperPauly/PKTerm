package com.example.data.linux

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbeddedLinuxManagerTest {
    private lateinit var manager: EmbeddedLinuxManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val nativeDir = File(context.cacheDir, "test-native").apply { mkdirs() }
        context.applicationInfo.nativeLibraryDir = nativeDir.absolutePath
        manager = EmbeddedLinuxManager(context)
        manager.rootfsDir.deleteRecursively()
        manager.rootfsDir.mkdirs()
        listOf("bin/bash", "usr/sbin/dropbear", "root/keep.txt").forEach { path ->
            File(manager.rootfsDir, path).apply {
                parentFile?.mkdirs()
                writeText("existing")
            }.let {}
        }
    }

    private fun prootScript(body: String) {
        manager.prootBin.writeText("#!/bin/sh\n$body\n#" + " padding".repeat(200) + "\n")
        check(manager.prootBin.setExecutable(true))
    }

    @Test
    fun `denied ptrace fails without claiming installed`() = runBlocking {
        prootScript("echo 'proot error: ptrace(TRACEME): Operation not permitted'; exit 1")
        val progress = mutableListOf<String>()
        val result = manager.ensureSshAndBashInstalled { progress.add(it) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("ptrace(TRACEME)"))
        assertFalse(progress.any { it.startsWith("Verified") })
        assertTrue(File(manager.rootfsDir, "root/keep.txt").readText() == "existing")
    }

    @Test
    fun `existing broken bash is repaired and checked again`() = runBlocking {
        prootScript(
            """
            case "${'$'}*" in
              *"apk add"*) touch repaired; exit 0 ;;
              *"/bin/bash"*)
                if [ ! -f repaired ]; then
                  echo 'Error relocating /bin/bash: rl_point: symbol not found'
                  exit 1
                fi ;;
            esac
            exit 0
            """.trimIndent()
        )
        val result = manager.ensureSshAndBashInstalled()
        assertTrue(result.toString(), result.isSuccess)
        assertTrue(File(manager.rootfsDir, "repaired").exists())
        assertTrue(File(manager.rootfsDir, "root/keep.txt").readText() == "existing")
    }

    @Test
    fun `existing broken dropbear triggers repair`() = runBlocking {
        prootScript(
            """
            case "${'$'}*" in
              *"apk add"*) touch repaired; exit 0 ;;
              *"/usr/sbin/dropbear"*)
                if [ ! -f repaired ]; then
                  echo 'Error loading shared library for dropbear'
                  exit 1
                fi ;;
            esac
            exit 0
            """.trimIndent()
        )
        val result = manager.ensureSshAndBashInstalled()
        assertTrue(result.toString(), result.isSuccess)
        assertTrue(File(manager.rootfsDir, "repaired").exists())
    }

    @Test
    fun `failed package repair preserves diagnostics and fails startup`() = runBlocking {
        prootScript(
            """
            case "${'$'}*" in
              *"apk add"*) echo 'ERROR: package download failed'; exit 2 ;;
              *"/bin/bash"*) echo 'Error relocating /bin/bash: rl_point: symbol not found'; exit 1 ;;
            esac
            exit 0
            """.trimIndent()
        )
        val result = manager.ensureSshAndBashInstalled()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("package download failed"))
    }

    @Test(timeout = 20_000L)
    fun `hung startup times out and preserves output`() {
        prootScript("echo 'startup stalled'; while :; do :; done")
        val result = runCatching { manager.startDirectLocalShellProcess() }
        result.getOrNull()?.destroy()
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("timed out"))
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("startup stalled"))
    }

    @Test
    fun `direct shell does not fall back when proot fails`() {
        prootScript("echo 'proot error: ptrace(TRACEME): Operation not permitted'; exit 1")
        val result = runCatching { manager.startDirectLocalShellProcess() }
        result.getOrNull()?.destroy()
        assertTrue(result.isFailure)
    }
}
