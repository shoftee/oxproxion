package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceFilesTest {

    @Test
    fun `plain and nested paths are safe`() {
        for (path in listOf("notes.txt", "a/b/c.md", "/leading/slash", "trailing/", "", "a.b.c")) {
            assertFalse("expected '$path' to be accepted", isUnsafeWorkspacePath(path))
        }
    }

    @Test
    fun `backslashes and parent directories are unsafe`() {
        for (path in listOf("..", "../x", "a/../b", "a\\b", "x..y", "a/..")) {
            assertTrue("expected '$path' to be rejected", isUnsafeWorkspacePath(path))
        }
    }

    @Test
    fun `timestamp goes before the extension`() {
        assertEquals(
            "notes_20231027_143000.txt",
            timestampedFilename("notes.txt", "20231027_143000") { false }
        )
        assertEquals(
            "archive.tar_20231027_143000.gz",
            timestampedFilename("archive.tar.gz", "20231027_143000") { false }
        )
    }

    @Test
    fun `name without extension gets the timestamp appended`() {
        assertEquals("README_20231027_143000", timestampedFilename("README", "20231027_143000") { false })
        assertEquals("README_20231027_143000", timestampedFilename("README.", "20231027_143000") { false })
    }

    @Test
    fun `collisions add a counter until a name is free`() {
        val taken = setOf("notes_T.txt", "notes_T_1.txt", "notes_T_2.txt")
        assertEquals("notes_T_3.txt", timestampedFilename("notes.txt", "T") { it in taken })

        val takenPlain = setOf("notes_T")
        assertEquals("notes_T_1", timestampedFilename("notes", "T") { it in takenPlain })
    }
}
