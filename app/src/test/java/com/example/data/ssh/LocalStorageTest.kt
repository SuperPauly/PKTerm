package com.example.data.ssh

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalStorageTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun rootPath_isAbsolutePathOfRoot() {
        val root = tmp.newFolder("local_storage")
        assertEquals(root.absolutePath, LocalStorage(root).rootPath)
    }

    @Test
    fun createListDelete_roundTrip() {
        val root = tmp.newFolder("root")
        val storage = LocalStorage(root)

        storage.createDirectory(storage.rootPath, "docs")
        storage.createFile(storage.rootPath, "b.txt", "hello")
        storage.createFile(storage.rootPath, "a.txt")

        val names = storage.list(storage.rootPath).map { it.name }
        assertEquals(listOf("docs", "a.txt", "b.txt"), names)
        assertEquals("hello", File(root, "b.txt").readText())

        assertTrue(storage.delete(File(root, "docs").absolutePath))
        assertTrue(storage.delete(File(root, "b.txt").absolutePath))
        assertEquals(listOf("a.txt"), storage.list(storage.rootPath).map { it.name })
    }

    @Test
    fun list_missingDirectory_isEmpty() {
        val storage = LocalStorage(tmp.newFolder("root"))
        assertTrue(storage.list(File(tmp.root, "nope").absolutePath).isEmpty())
        assertFalse(storage.delete(File(tmp.root, "nope").absolutePath))
    }

    @Test
    fun createFile_doesNotOverwriteExisting() {
        val root = tmp.newFolder("root")
        val storage = LocalStorage(root)
        storage.createFile(storage.rootPath, "x.txt", "one")
        storage.createFile(storage.rootPath, "x.txt", "two")
        assertEquals("one", File(root, "x.txt").readText())
    }

    @Test
    fun sftpFiles_withoutSession_failsListingAndKeepsLocalFileUntouched() {
        val files = SftpFiles { null }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { files.listDirectory("/root") }
        }
        val src = tmp.newFile("up.txt").apply { writeText("data") }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { files.uploadLocal(src.absolutePath, "/root", "up.txt") { } }
        }
        assertEquals("data", src.readText())
    }
}
