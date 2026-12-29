package com.shinmanager.app.feature.files.domain

import java.security.MessageDigest

// ============================================================ riwayat aktivitas

enum class ActivityType {
    COPY,
    MOVE,
    TRASH,
    RESTORE,
    DELETE,
    RENAME,
    CREATE_FOLDER,
    ZIP_CREATE,
    ZIP_EXTRACT,
    ARCHIVE_CREATE,
    ARCHIVE_EXTRACT,
    FILE_BACKUP,
    APK_EXPORT,
    APK_CLONE,
    APK_SIGN,
    TEXT_SAVE,
    HEX_EDIT,
}

/**
 * Satu baris riwayat. [detail] hanya berisi nama (folder tujuan, paket, dst.) bila pengguna mengaktifkan
 * "sertakan nama file"; bawaannya kosong, jadi riwayat hanya memuat jenis aksi, jumlah, dan waktu.
 */
data class ActivityEntry(
    val time: Long,
    val type: ActivityType,
    val ok: Boolean,
    val count: Int,
    val detail: String,
)

/** Format teks satu baris per entri (tab sebagai pemisah, karakter khusus di-escape). Baris rusak diabaikan. */
object ActivityLogCodec {
    const val MAX_ENTRIES = 500

    fun encodeLine(e: ActivityEntry): String =
        listOf(e.time.toString(), e.type.name, if (e.ok) "1" else "0", e.count.toString(), escape(e.detail))
            .joinToString("\t")

    fun decodeLine(line: String): ActivityEntry? {
        val parts = line.split('\t', limit = 5)
        if (parts.size != 5) return null
        val time = parts[0].toLongOrNull() ?: return null
        val type = ActivityType.entries.firstOrNull { it.name == parts[1] } ?: return null
        val ok = when (parts[2]) {
            "1" -> true
            "0" -> false
            else -> return null
        }
        val count = parts[3].toIntOrNull() ?: return null
        return ActivityEntry(time, type, ok, count, unescape(parts[4]))
    }

    fun encode(entries: List<ActivityEntry>): String =
        if (entries.isEmpty()) "" else entries.joinToString("\n", postfix = "\n") { encodeLine(it) }

    fun decode(text: String): List<ActivityEntry> = text.lineSequence().mapNotNull { decodeLine(it) }.toList()

    fun append(existing: List<ActivityEntry>, entry: ActivityEntry, max: Int = MAX_ENTRIES): List<ActivityEntry> =
        (existing + entry).takeLast(max)

    private fun escape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
    }

    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    't' -> append('\t')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> append(c).append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}

// ============================================================ cadangan pengaturan

data class SettingsSnapshot(
    val theme: String,
    val offlineMode: Boolean,
    val historyNames: Boolean,
    val bookmarks: List<String>,
)

enum class BackupProblem { NOT_A_BACKUP, UNSUPPORTED_VERSION, CORRUPT, TOO_LARGE }

sealed interface BackupDecode {
    data class Ok(val snapshot: SettingsSnapshot) : BackupDecode
    data class Invalid(val problem: BackupProblem) : BackupDecode
}

/**
 * Cadangan pengaturan berupa teks dengan checksum SHA-256 untuk mendeteksi file rusak atau diubah.
 * Isi: tema, Mode Offline, preferensi riwayat, dan bookmark. Tidak memuat isi file, riwayat, maupun kunci apa pun.
 * Catatan: checksum mendeteksi kerusakan, bukan pemalsuan oleh orang yang sengaja menghitung ulangnya.
 */
object SettingsBackupCodec {
    const val VERSION = 1
    const val MAX_CHARS = 1_000_000
    private const val HEADER = "ShinManagerBackup="
    private const val CHECKSUM_MARKER = "\nchecksum="

    fun encode(s: SettingsSnapshot): String {
        val lines = mutableListOf(
            "$HEADER$VERSION",
            "theme=${escape(s.theme)}",
            "offline=${s.offlineMode}",
            "historyNames=${s.historyNames}",
        )
        s.bookmarks.filter(BookmarkCodec::isValid).distinct().forEach { lines += "bookmark=${escape(it)}" }
        val body = lines.joinToString("\n") + "\n"
        return body + "checksum=" + sha256(body) + "\n"
    }

    fun decode(text: String): BackupDecode {
        if (text.length > MAX_CHARS) return BackupDecode.Invalid(BackupProblem.TOO_LARGE)
        if (!text.startsWith(HEADER)) return BackupDecode.Invalid(BackupProblem.NOT_A_BACKUP)
        val version = text.lineSequence().first().removePrefix(HEADER).trim().toIntOrNull()
        if (version != VERSION) return BackupDecode.Invalid(BackupProblem.UNSUPPORTED_VERSION)

        val at = text.lastIndexOf(CHECKSUM_MARKER)
        if (at < 0) return BackupDecode.Invalid(BackupProblem.CORRUPT)
        val body = text.substring(0, at + 1)
        val expected = text.substring(at + CHECKSUM_MARKER.length).trim()
        if (sha256(body) != expected) return BackupDecode.Invalid(BackupProblem.CORRUPT)

        var theme = "FUTURISTIC_DARK"
        var offline = false
        var historyNames = false
        val bookmarks = mutableListOf<String>()
        for (line in body.lineSequence()) {
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val value = unescape(line.substring(eq + 1))
            when (line.substring(0, eq)) {
                "theme" -> theme = value
                "offline" -> offline = value.toBooleanStrictOrNull() ?: false
                "historyNames" -> historyNames = value.toBooleanStrictOrNull() ?: false
                "bookmark" -> if (BookmarkCodec.isValid(value)) bookmarks += value
            }
        }
        return BackupDecode.Ok(SettingsSnapshot(theme, offline, historyNames, bookmarks.distinct()))
    }

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> append('\\')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> append(c).append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }
}
