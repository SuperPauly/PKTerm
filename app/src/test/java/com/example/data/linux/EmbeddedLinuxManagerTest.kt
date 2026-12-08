package com.example.data.linux

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmbeddedLinuxManagerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun manager(script: String): EmbeddedLinuxManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.applicationInfo.nativeLibraryDir = temporaryFolder.newFolder().absolutePath
        return EmbeddedLinuxManager(context).apply {
            rootfsDir.resolve("bin").mkdirs()
            rootfsDir.resolve("bin/sh").writeText("existing shell")
            rootfsDir.resolve("root").mkdirs()
            rootfsDir.resolve("root/sentinel").writeText("keep me")
            prootBin.writeText("#!/bin/sh\n$script\n")
            check(prootBin.setExecutable(true))
        }
    }

    @Test
    fun `apk failure preserves rootfs and reports exit and output`() = runBlocking {
        val manager = manager("echo distinctive-apk-error >&2; exit 255")
        val result = manager.ensureSshAndBashInstalled()
        assertTrue(result.isFailure)
        val error = result.exceptionOrNull()!!.message.orEmpty()
        assertTrue(error, error.contains("apk install"))
        assertTrue(error, error.contains("255"))
        assertTrue(error, error.contains("distinctive-apk-error"))
        assertEquals("keep me", manager.rootfsDir.resolve("root/sentinel").readText())
        assertEquals("existing shell", manager.rootfsDir.resolve("bin/sh").readText())
        assertEquals(EmbeddedLinuxState.ERROR, manager.status.value.state)
    }

    @Test
    fun `successful apk exit still requires working bash`() = runBlocking {
        val manager = manager("case \"$*\" in *--noprofile*) echo broken-loader; exit 127;; esac\nexit 0")
        val result = manager.ensureSshAndBashInstalled()
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message.orEmpty().contains("bash probe"))
    }

    @Test
    fun `dropbear probe failure is not reported as ready`() = runBlocking {
        val manager = manager("case \"$*\" in *'/usr/sbin/dropbear -V'*) echo broken-dropbear >&2; exit 126;; esac\nexit 0")
        val progress = mutableListOf<String>()
        val result = manager.ensureSshAndBashInstalled { progress += it }
        val error = result.exceptionOrNull()!!.message.orEmpty()
        assertTrue(error, error.contains("dropbear probe exited 126"))
        assertTrue(error, error.contains("broken-dropbear"))
        assertFalse(progress.any { it.startsWith("Verified") })
    }

    @Test
    fun `existing binaries are probed without reinstalling`() = runBlocking {
        val commands = temporaryFolder.newFile()
        val manager = manager("echo \"$*\" >> '${commands.absolutePath}'\nexit 0")
        manager.rootfsDir.resolve("bin/bash").writeText("bash")
        manager.rootfsDir.resolve("usr/sbin").mkdirs()
        manager.rootfsDir.resolve("usr/sbin/dropbear").writeText("dropbear")
        assertTrue(manager.ensureSshAndBashInstalled().isSuccess)
        val recorded = commands.readText()
        assertTrue(recorded, recorded.contains("/bin/bash --noprofile --norc -c exit 0"))
        assertTrue(recorded, recorded.contains("/usr/sbin/dropbear -V"))
        assertFalse(recorded, recorded.contains("apk add"))
        assertEquals("keep me", manager.rootfsDir.resolve("root/sentinel").readText())
    }

    @Test
    fun `hung probe times out with diagnostics`() = runBlocking {
        val manager = manager("case \"$*\" in *--noprofile*) echo stalled-loader >&2; exec /bin/sleep 60;; esac\nexit 0")
        val result = manager.ensureSshAndBashInstalled()
        val error = result.exceptionOrNull()!!.message.orEmpty()
        assertTrue(error, error.contains("bash probe timed out"))
        assertTrue(error, error.contains("stalled-loader"))
    }

    @Test
    fun `cancellation terminates the subprocess and preserves rootfs`() = runBlocking {
        val pidFile = temporaryFolder.newFile()
        val manager = manager("echo $$ > '${pidFile.absolutePath}'; exec /bin/sleep 60")
        var returned = false
        val job = launch {
            manager.ensureSshAndBashInstalled()
            returned = true
        }
        try {
            val process = withTimeout(5_000) {
                while (pidFile.readText().trim().isEmpty()) delay(10)
                ProcessHandle.of(pidFile.readText().trim().toLong()).orElseThrow()
            }
            withTimeout(2_000) {
                job.cancelAndJoin()
                while (process.isAlive) delay(10)
            }
            assertFalse(returned)
            assertEquals("keep me", manager.rootfsDir.resolve("root/sentinel").readText())
            assertEquals("existing shell", manager.rootfsDir.resolve("bin/sh").readText())
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun `missing proot cannot launch fallback shell`() = runBlocking {
        val manager = manager("exit 0")
        check(manager.prootBin.delete())
        manager.busyboxBin.writeText("#!/bin/sh\nexit 0\n#" + " ".repeat(1024))
        check(manager.busyboxBin.setExecutable(true))
        val result = runCatching { manager.startDirectLocalShellProcess() }
        result.getOrNull()?.destroyForcibly()
        assertTrue(result.isFailure)
        assertFalse(manager.rootfsDir.resolve("bin/bash").exists())
    }

    @Test
    fun `broken installed Bash is repaired before startup`() = runBlocking {
        val repaired = temporaryFolder.newFolder().resolve("repaired")
        val manager = manager(
            """
            case "${'$'}*" in
                *'apk fix'*) touch '${repaired.absolutePath}' ;;
                *--noprofile*) test -f '${repaired.absolutePath}' || exit 127 ;;
            esac
            """.trimIndent()
        )
        manager.rootfsDir.resolve("bin/bash").writeText("bash")
        manager.rootfsDir.resolve("usr/sbin").mkdirs()
        manager.rootfsDir.resolve("usr/sbin/dropbear").writeText("dropbear")

        assertTrue(manager.ensureSshAndBashInstalled().isSuccess)
        assertTrue(repaired.exists())
    }

    @Test
    fun `direct shell reports denied ptrace before connecting`() = runBlocking {
        val manager = manager("echo 'ptrace(TRACEME): Operation not permitted' >&2; exit 1")
        val result = runCatching { manager.startDirectLocalShellProcess() }
        result.getOrNull()?.destroyForcibly()
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Allow native debugging"))
    }
}
