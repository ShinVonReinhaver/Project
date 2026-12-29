package com.shinmanager.app.feature.files.domain

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import com.github.junrar.Archive
import com.github.junrar.ArchiveOptions
import com.github.junrar.rarfile.rar5.Rar5RedirType

enum class AdvancedArchiveFormat { TAR, TAR_GZ, SEVEN_ZIP }

data class AdvancedArchiveLimits(
    val maxEntries: Int = 50_000,
    val maxTotalBytes: Long = 16L * 1024 * 1024 * 1024,
    val maxDepth: Int = 128,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxTotalBytes >= 0L) { "maxTotalBytes must not be negative" }
        require(maxDepth >= 0) { "maxDepth must not be negative" }
    }
}

private class ArchiveLimitException(val problem: ArchiveProblem) : IOException()

/**
 * Offline TAR, TAR.GZ and 7z support. Extraction rejects traversal, absolute paths, duplicate
 * entries and links; writes each file through a temporary file and removes partial output on abort.
 */
object AdvancedArchiveEngine {
    private const val BUFFER_SIZE = 64 * 1024

    fun create(
        sources: List<File>,
        out: File,
        format: AdvancedArchiveFormat,
        limits: AdvancedArchiveLimits = AdvancedArchiveLimits(),
        shouldContinue: () -> Boolean = { true },
    ): ArchiveReport {
        if (sources.isEmpty() || out.exists()) {
            return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.DESTINATION_NOT_EMPTY)
        }
        val parent = out.parentFile ?: return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.IO_ERROR)
        if (!parent.isDirectory) return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.IO_ERROR)
        val temporary = try {
            Files.createTempFile(parent.toPath(), ".${out.name.take(32)}.", ".shinpart").toFile()
        } catch (_: IOException) {
            return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.IO_ERROR)
        }
        val state = CreateState(limits, shouldContinue)
        val skip = runCatching { setOf(temporary.canonicalPath, out.canonicalPath) }.getOrNull()
            ?: run {
                temporary.delete()
                return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.IO_ERROR)
            }

        val failure = try {
            when (format) {
                AdvancedArchiveFormat.SEVEN_ZIP -> createSevenZip(sources, temporary, state, skip)
                AdvancedArchiveFormat.TAR -> createTar(sources, temporary, state, skip, gzip = false)
                AdvancedArchiveFormat.TAR_GZ -> createTar(sources, temporary, state, skip, gzip = true)
            }
        } catch (error: ArchiveLimitException) {
            error.problem
        } catch (_: IOException) {
            ArchiveProblem.IO_ERROR
        } catch (_: RuntimeException) {
            ArchiveProblem.CORRUPT
        } catch (_: Exception) {
            ArchiveProblem.CORRUPT
        }

        if (failure != null) {
            temporary.delete()
            return ArchiveReport(0, 0, 0, state.issues, failure)
        }
        return try {
            Files.move(temporary.toPath(), out.toPath())
            ArchiveReport(state.files, state.folders, state.bytes, state.issues)
        } catch (_: IOException) {
            temporary.delete()
            ArchiveReport(0, 0, 0, state.issues, ArchiveProblem.IO_ERROR)
        }
    }

    fun extract(
        archive: File,
        destination: File,
        limits: AdvancedArchiveLimits = AdvancedArchiveLimits(),
        shouldContinue: () -> Boolean = { true },
        password: CharArray? = null,
    ): ArchiveReport {
        if (!destination.isDirectory || !destination.list().isNullOrEmpty()) {
            return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.DESTINATION_NOT_EMPTY)
        }
        val root = try {
            destination.canonicalFile
        } catch (_: IOException) {
            return ArchiveReport(0, 0, 0, emptyList(), ArchiveProblem.IO_ERROR)
        }
        val state = ExtractState(root, limits, shouldContinue)
        val failure = try {
            when {
                archive.name.endsWith(".7z", ignoreCase = true) -> extractSevenZip(archive, state, password)
                archive.name.endsWith(".tar.gz", ignoreCase = true) ||
                    archive.name.endsWith(".tgz", ignoreCase = true) -> extractTar(archive, state, gzip = true)
                archive.name.endsWith(".tar", ignoreCase = true) -> extractTar(archive, state, gzip = false)
                archive.name.endsWith(".rar", ignoreCase = true) -> extractRar(archive, state, password)
                else -> ArchiveProblem.CORRUPT
            }
        } catch (error: ArchiveLimitException) {
            error.problem
        } catch (_: IOException) {
            ArchiveProblem.CORRUPT
        } catch (_: RuntimeException) {
            ArchiveProblem.CORRUPT
        }

        if (failure != null) {
            root.listFiles()?.forEach { it.deleteRecursively() }
            return ArchiveReport(0, 0, 0, state.issues, failure)
        }
        return ArchiveReport(state.files, state.folders, state.bytes, state.issues)
    }

    private class CreateState(
        val limits: AdvancedArchiveLimits,
        val shouldContinue: () -> Boolean,
    ) {
        val issues = mutableListOf<ArchiveIssue>()
        var entries = 0
        var files = 0
        var folders = 0
        var bytes = 0L

        fun enter(depth: Int) {
            if (!shouldContinue()) throw ArchiveLimitException(ArchiveProblem.CANCELLED)
            if (depth > limits.maxDepth || entries >= limits.maxEntries) {
                throw ArchiveLimitException(ArchiveProblem.TOO_MANY_ENTRIES)
            }
            entries++
        }

        fun addBytes(count: Long) {
            if (count < 0 || count > limits.maxTotalBytes - bytes) {
                throw ArchiveLimitException(ArchiveProblem.TOO_LARGE)
            }
            bytes += count
        }
    }

    private class ExtractState(
        val root: File,
        val limits: AdvancedArchiveLimits,
        val shouldContinue: () -> Boolean,
    ) {
        val issues = mutableListOf<ArchiveIssue>()
        val seen = HashSet<String>()
        var entries = 0
        var files = 0
        var folders = 0
        var bytes = 0L
    }

    private fun createSevenZip(
        sources: List<File>,
        output: File,
        state: CreateState,
        skip: Set<String>,
    ): ArchiveProblem? {
        SevenZOutputFile(output).use { seven ->
            fun add(file: File, name: String, depth: Int) {
                state.enter(depth)
                if (Files.isSymbolicLink(file.toPath())) {
                    state.issues += ArchiveIssue(name, ArchiveProblem.SYMLINK_SKIPPED)
                    return
                }
                if (file.canonicalPath in skip) return
                val entry = seven.createArchiveEntry(file, name)
                seven.putArchiveEntry(entry)
                if (file.isFile) {
                    file.inputStream().use { input ->
                        copyToArchive(input, state) { buffer, count -> seven.write(buffer, 0, count) }
                    }
                    state.files++
                    seven.closeArchiveEntry()
                } else if (file.isDirectory) {
                    seven.closeArchiveEntry()
                    state.folders++
                    val children = file.listFiles() ?: throw IOException("Cannot list ${file.path}")
                    children.sortedBy { it.name }.forEach { child -> add(child, "$name/${child.name}", depth + 1) }
                } else {
                    seven.closeArchiveEntry()
                }
            }
            sources.forEach { source -> add(source, source.name, 1) }
        }
        return null
    }

    private fun createTar(
        sources: List<File>,
        output: File,
        state: CreateState,
        skip: Set<String>,
        gzip: Boolean,
    ): ArchiveProblem? {
        val raw = BufferedOutputStream(FileOutputStream(output))
        val compressed: OutputStream = if (gzip) GZIPOutputStream(raw) else raw
        TarArchiveOutputStream(compressed).use { tar ->
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
            fun add(file: File, name: String, depth: Int) {
                state.enter(depth)
                if (Files.isSymbolicLink(file.toPath())) {
                    state.issues += ArchiveIssue(name, ArchiveProblem.SYMLINK_SKIPPED)
                    return
                }
                if (file.canonicalPath in skip) return
                val entryName = if (file.isDirectory) "$name/" else name
                tar.putArchiveEntry(TarArchiveEntry(file, entryName))
                if (file.isFile) {
                    file.inputStream().use { input ->
                        copyToArchive(input, state) { buffer, count -> tar.write(buffer, 0, count) }
                    }
                    state.files++
                    tar.closeArchiveEntry()
                } else if (file.isDirectory) {
                    tar.closeArchiveEntry()
                    state.folders++
                    val children = file.listFiles() ?: throw IOException("Cannot list ${file.path}")
                    children.sortedBy { it.name }.forEach { child -> add(child, "$name/${child.name}", depth + 1) }
                } else {
                    tar.closeArchiveEntry()
                }
            }
            sources.forEach { source -> add(source, source.name, 1) }
            tar.finish()
        }
        return null
    }

    private inline fun copyToArchive(
        input: InputStream,
        state: CreateState,
        write: (ByteArray, Int) -> Unit,
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (!state.shouldContinue()) throw ArchiveLimitException(ArchiveProblem.CANCELLED)
            state.addBytes(count.toLong())
            write(buffer, count)
        }
    }

    private fun extractSevenZip(archive: File, state: ExtractState, password: CharArray?): ArchiveProblem? {
        val builder = SevenZFile.builder().setFile(archive).setMaxMemoryLimitKb(256 * 1024)
        if (password != null) builder.setPassword(password)
        builder.get().use { seven ->
            while (true) {
                val entry = seven.nextEntry ?: break
                val problem = extractEntry(entry.name, entry.isDirectory, false, state) { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    var written = 0L
                    while (true) {
                        val count = seven.read(buffer)
                        if (count < 0) break
                        state.addBytes(count.toLong())
                        output.write(buffer, 0, count)
                        written += count
                    }
                    written
                }
                if (problem != null) return problem
            }
        }
        return null
    }


    /** RAR is extraction-only: Junrar's license does not permit implementing a RAR-compatible archiver. */
    private fun extractRar(archive: File, state: ExtractState, password: CharArray?): ArchiveProblem? {
        val rar = if (password == null) {
            Archive(archive)
        } else {
            Archive(archive, ArchiveOptions.builder().password(password).build())
        }
        try {
            while (true) {
                val entry = rar.nextFileHeader() ?: break
                // RAR5 redirections include symlinks, junctions and hardlinks; never materialize them.
                val redirection = entry.redirection
                val isLink = redirection?.type != null && redirection.type != Rar5RedirType.NONE
                val problem = extractEntry(entry.fileName, entry.isDirectory, isLink, state) { output ->
                    rar.getInputStream(entry).use { input -> copyToFile(input, output, state) }
                }
                if (problem != null) return problem
            }
        } finally {
            rar.close()
        }
        return null
    }

    private fun extractTar(archive: File, state: ExtractState, gzip: Boolean): ArchiveProblem? {
        val raw = BufferedInputStream(FileInputStream(archive))
        val input = if (gzip) GZIPInputStream(raw) else raw
        TarArchiveInputStream(input).use { tar ->
            while (true) {
                val entry = tar.nextTarEntry ?: break
                val problem = extractEntry(
                    entry.name,
                    entry.isDirectory,
                    entry.isSymbolicLink || entry.isLink,
                    state,
                ) { output -> copyToFile(tar, output, state) }
                if (problem != null) return problem
            }
        }
        return null
    }

    private fun extractEntry(
        rawName: String,
        directory: Boolean,
        isLink: Boolean,
        state: ExtractState,
        write: (OutputStream) -> Long,
    ): ArchiveProblem? {
        if (!state.shouldContinue()) return ArchiveProblem.CANCELLED
        if (state.entries >= state.limits.maxEntries) return ArchiveProblem.TOO_MANY_ENTRIES
        state.entries++
        if (isLink) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.SYMLINK_SKIPPED)
            return null
        }
        val name = normalize(rawName)
        if (name == null) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.UNSAFE_PATH)
            return null
        }
        if (name.isEmpty()) return null
        if (name.count { it == '/' } + 1 > state.limits.maxDepth) {
            return ArchiveProblem.TOO_MANY_ENTRIES
        }
        if (!state.seen.add(name)) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.UNSAFE_PATH)
            return null
        }
        val target = File(state.root, name)
        val canonical = try {
            target.canonicalFile
        } catch (_: IOException) {
            null
        }
        if (canonical == null || !canonical.toPath().startsWith(state.root.toPath())) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.UNSAFE_PATH)
            return null
        }
        if (directory) {
            if (target.exists() || !target.mkdirs()) {
                state.issues += ArchiveIssue(rawName, ArchiveProblem.IO_ERROR)
            } else {
                state.folders++
            }
            return null
        }
        val parent = target.parentFile ?: return ArchiveProblem.UNSAFE_PATH
        if (!parent.isDirectory && !parent.mkdirs()) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.IO_ERROR)
            return null
        }
        if (target.exists()) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.UNSAFE_PATH)
            return null
        }
        val temporary = try {
            Files.createTempFile(parent.toPath(), ".${target.name.take(32)}.", ".shinpart").toFile()
        } catch (_: IOException) {
            return ArchiveProblem.IO_ERROR
        }
        try {
            temporary.outputStream().buffered().use(write)
            Files.move(temporary.toPath(), target.toPath())
            state.files++
            return null
        } catch (error: ArchiveLimitException) {
            throw error
        } catch (_: IOException) {
            state.issues += ArchiveIssue(rawName, ArchiveProblem.IO_ERROR)
            return null
        } finally {
            temporary.delete()
        }
    }

    private fun copyToFile(input: InputStream, output: OutputStream, state: ExtractState): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (!state.shouldContinue()) throw ArchiveLimitException(ArchiveProblem.CANCELLED)
            state.addBytes(count.toLong())
            output.write(buffer, 0, count)
            total += count
        }
        return total
    }

    private fun ExtractState.addBytes(count: Long) {
        if (count < 0 || count > limits.maxTotalBytes - bytes) {
            throw ArchiveLimitException(ArchiveProblem.TOO_LARGE)
        }
        // Check before writing each chunk so a nearly-full volume aborts atomically,
        // instead of discovering the shortage only after a temporary file is complete.
        if (count > root.usableSpace) {
            throw ArchiveLimitException(ArchiveProblem.NO_SPACE)
        }
        bytes += count
    }

    private fun normalize(raw: String): String? {
        val name = raw.replace('\\', '/')
        if (name.isEmpty() || name.startsWith("/") || name.contains('\u0000')) return null
        if (name.length >= 2 && name[1] == ':' && name[0].isLetter()) return null
        val parts = name.split('/')
        if (parts.any { it == ".." }) return null
        return parts.filter { it.isNotEmpty() && it != "." }.joinToString("/")
    }
}
