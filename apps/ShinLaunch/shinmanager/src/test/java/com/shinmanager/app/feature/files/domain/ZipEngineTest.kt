package com.shinmanager.app.feature.files.domain

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ZipEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun zipOf(vararg entries: Pair<String, String?>): File {
        val file = tmp.newFile("t${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(file)).use { z ->
            for ((name, content) in entries) {
                z.putNextEntry(ZipEntry(name))
                if (content != null) z.write(content.toByteArray())
                z.closeEntry()
            }
        }
        return file
    }

    private fun emptyDest(): File = tmp.newFolder()

    @Test
    fun rejectsInvalidZipLimits() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ZipLimits(maxEntries = 0)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ZipLimits(maxTotalBytes = -1)
        }
    }

    @Test
    fun extractsFilesAndFolders() {
        val zip = zipOf("a.txt" to "satu", "sub/" to null, "sub/b.txt" to "dua")
        val dest = emptyDest()

        val report = ZipEngine.extract(zip, dest)

        assertNull(report.aborted)
        assertEquals(2, report.files)
        assertEquals(1, report.folders)
        assertEquals(7L, report.bytes)
        assertEquals("satu", File(dest, "a.txt").readText())
        assertEquals("dua", File(dest, "sub/b.txt").readText())
        assertTrue(report.issues.isEmpty())
    }

    @Test
    fun pathTraversalEntriesAreRejectedAndNothingEscapes() {
        val parent = tmp.newFolder()
        val dest = File(parent, "out").also { it.mkdir() }
        val zip = zipOf(
            "../evil.txt" to "x",
            "/abs.txt" to "x",
            "..\\win-evil.txt" to "x",
            "C:\\drive.txt" to "x",
            "sub/../../evil2.txt" to "x",
            "ok/a.txt" to "aman",
        )

        val report = ZipEngine.extract(zip, dest)

        assertEquals(5, report.issues.count { it.problem == ArchiveProblem.UNSAFE_PATH })
        assertEquals(1, report.files)
        assertEquals("aman", File(dest, "ok/a.txt").readText())
        assertFalse(File(parent, "evil.txt").exists())
        assertFalse(File(parent, "evil2.txt").exists())
        assertEquals(listOf("out"), parent.list()!!.toList())
        assertEquals(listOf("ok"), dest.list()!!.toList())
    }

    @Test
    fun nonEmptyDestinationIsRefusedAndLeftUntouched() {
        val dest = emptyDest()
        File(dest, "ada.txt").writeText("jangan disentuh")

        val report = ZipEngine.extract(zipOf("a.txt" to "x"), dest)

        assertEquals(ArchiveProblem.DESTINATION_NOT_EMPTY, report.aborted)
        assertEquals("jangan disentuh", File(dest, "ada.txt").readText())
    }

    @Test
    fun tooManyEntriesAbortsAndCleansUp() {
        val dest = emptyDest()
        val zip = zipOf("1" to "a", "2" to "b", "3" to "c")

        val report = ZipEngine.extract(zip, dest, ZipLimits(maxEntries = 2))

        assertEquals(ArchiveProblem.TOO_MANY_ENTRIES, report.aborted)
        assertEquals(0, dest.list()!!.size)
    }

    @Test
    fun oversizedArchiveIsRejectedBeforeWriting() {
        val dest = emptyDest()
        val zip = zipOf("besar.bin" to "0".repeat(100_000))

        val report = ZipEngine.extract(zip, dest, ZipLimits(maxTotalBytes = 1_000))

        assertEquals(ArchiveProblem.TOO_LARGE, report.aborted)
        assertEquals(0, dest.list()!!.size)
    }

    @Test
    fun cancellationAbortsAndCleansUp() {
        val dest = emptyDest()

        val report = ZipEngine.extract(zipOf("a.txt" to "x"), dest) { false }

        assertEquals(ArchiveProblem.CANCELLED, report.aborted)
        assertEquals(0, dest.list()!!.size)
    }

    @Test
    fun corruptFileIsReportedNotThrown() {
        val bad = tmp.newFile("rusak.zip").also { it.writeText("ini bukan zip") }

        assertEquals(ZipListing.Failed(ArchiveProblem.CORRUPT), ZipEngine.list(bad))
        assertEquals(ArchiveProblem.CORRUPT, ZipEngine.extract(bad, emptyDest()).aborted)
    }

    @Test
    fun listReturnsEntries() {
        val listing = ZipEngine.list(zipOf("a.txt" to "abc", "d/" to null)) as ZipListing.Ok
        assertEquals(listOf("a.txt", "d/"), listing.entries.map { it.name })
        assertEquals(listOf(false, true), listing.entries.map { it.isDirectory })
        assertEquals(3L, listing.entries[0].size)
    }

    @Test
    fun createThenExtractRoundTrip() {
        val src = tmp.newFolder()
        File(src, "a.txt").writeText("satu")
        val folder = File(src, "proyek").also { it.mkdir() }
        File(folder, "b.txt").writeText("dua")
        File(folder, "kosong").mkdir()
        val out = File(tmp.newFolder(), "hasil.zip")

        val created = ZipEngine.create(listOf(File(src, "a.txt"), folder), out)

        assertNull(created.aborted)
        assertEquals(2, created.files)
        assertEquals(2, created.folders)
        assertTrue(out.exists())
        assertEquals(emptyList<String>(), out.parentFile!!.list()!!.filter { it.endsWith(".shinpart") })

        val dest = emptyDest()
        val extracted = ZipEngine.extract(out, dest)
        assertNull(extracted.aborted)
        assertEquals("satu", File(dest, "a.txt").readText())
        assertEquals("dua", File(dest, "proyek/b.txt").readText())
        assertTrue(File(dest, "proyek/kosong").isDirectory)
    }

    @Test
    fun createRefusesExistingOutputAndCleansUpOnCancel() {
        val src = tmp.newFolder()
        val f = File(src, "a.txt").also { it.writeText("x") }
        val existing = tmp.newFile("sudah.zip")
        assertEquals(ArchiveProblem.DESTINATION_NOT_EMPTY, ZipEngine.create(listOf(f), existing).aborted)

        val out = File(tmp.newFolder(), "batal.zip")
        val report = ZipEngine.create(listOf(f), out) { false }
        assertEquals(ArchiveProblem.CANCELLED, report.aborted)
        assertFalse(out.exists())
        assertEquals(0, out.parentFile!!.list()!!.size)
    }

    @Test
    fun extractDoesNotOverwriteAnExistingPredictableTemporaryFile() {
        val dest = emptyDest()
        val reserved = File(dest, ".a.txt.shinpart").also { it.writeText("jangan ditimpa") }

        val report = ZipEngine.extract(zipOf("a.txt" to "hasil"), dest)

        // Ekstraksi hanya ke folder kosong, jadi file yang sudah ada tidak pernah tersentuh.
        assertEquals(ArchiveProblem.DESTINATION_NOT_EMPTY, report.aborted)
        assertFalse(File(dest, "a.txt").exists())
        assertEquals("jangan ditimpa", reserved.readText())
    }

    @Test
    fun createDoesNotOverwriteAnExistingPredictableTemporaryFile() {
        val source = tmp.newFile("sumber.txt").also { it.writeText("isi") }
        val parent = tmp.newFolder()
        val reserved = File(parent, ".hasil.zip.shinpart").also { it.writeText("jangan ditimpa") }
        val output = File(parent, "hasil.zip")

        val report = ZipEngine.create(listOf(source), output)

        assertNull(report.aborted)
        assertTrue(output.isFile)
        assertEquals("jangan ditimpa", reserved.readText())
    }

    @Test
    fun createDoesNotIncludeItselfWhenOutputIsInsideSource() {
        val src = tmp.newFolder()
        File(src, "a.txt").writeText("x")
        val out = File(src, "arsip.zip")

        val report = ZipEngine.create(listOf(src), out)

        assertNull(report.aborted)
        val names = (ZipEngine.list(out) as ZipListing.Ok).entries.map { it.name }
        assertTrue(names.none { it.endsWith("arsip.zip") || it.endsWith(".shinpart") })
        assertTrue(names.any { it.endsWith("a.txt") })
    }
}
