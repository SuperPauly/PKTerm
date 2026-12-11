package com.example.data.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SftpPathsTest {
    @Test
    fun joinRemotePath_addsSingleSeparator() {
        assertEquals("/root/a.txt", joinRemotePath("/root", "a.txt"))
        assertEquals("/root/a.txt", joinRemotePath("/root/", "a.txt"))
        assertEquals("/a.txt", joinRemotePath("/", "a.txt"))
    }

    @Test
    fun localPathName_returnsLastSegment() {
        assertEquals("local_storage", localPathName("/data/files/local_storage"))
        assertEquals("local_storage", localPathName("/data/files/local_storage/"))
        assertEquals("", localPathName("/"))
    }

    @Test
    fun localParentPath_matchesFileParentSemantics() {
        assertEquals("/data/files", localParentPath("/data/files/local_storage"))
        assertEquals("/data", localParentPath("/data/files/"))
        assertEquals("/", localParentPath("/data"))
        assertNull(localParentPath("/"))
        assertNull(localParentPath("name"))
    }
}
