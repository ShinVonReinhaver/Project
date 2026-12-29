package com.shinmanager.app.feature.files

import android.graphics.Bitmap
import com.shinmanager.app.feature.files.domain.DatabaseTablePreview
import com.shinmanager.app.feature.files.domain.DexMetadata
import com.shinmanager.app.feature.files.domain.SaveProblem
import com.shinmanager.app.feature.files.domain.TextDocument
import com.shinmanager.app.feature.files.domain.TextProblem
import java.io.File

enum class ViewerKind { TEXT, HEX, IMAGE, PDF, AUDIO, VIDEO, DATABASE, DEX }

/** Status penampil yang sedang terbuka. Disimpan di ViewModel agar selamat dari rotasi layar. */
sealed interface ViewerState {
    val file: File

    data class Text(
        override val file: File,
        val loading: Boolean = true,
        val doc: TextDocument? = null,
        val text: String = "",
        val problem: TextProblem? = null,
        val problemSize: Long = 0,
        val saving: Boolean = false,
        val saved: Boolean = false,
        val saveProblem: SaveProblem? = null,
        val confirmDiscard: Boolean = false,
    ) : ViewerState {
        val dirty: Boolean get() = doc != null && text != doc.text
    }

    data class Hex(
        override val file: File,
        val offset: Long = 0,
        val size: Long = 0,
        val lines: List<String> = emptyList(),
        val loading: Boolean = true,
        val failed: Boolean = false,
    ) : ViewerState

    data class Image(
        override val file: File,
        val bitmap: Bitmap? = null,
        val meta: ImageMeta? = null,
        val loading: Boolean = true,
        val failed: Boolean = false,
    ) : ViewerState

    data class Media(
        override val file: File,
        val isVideo: Boolean,
    ) : ViewerState

    data class Database(
        override val file: File,
        val tables: List<String> = emptyList(),
        val selectedTable: String? = null,
        val preview: DatabaseTablePreview? = null,
        val queryText: String = "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name",
        val loading: Boolean = true,
        val failed: Boolean = false,
    ) : ViewerState

    data class Dex(
        override val file: File,
        val metadata: DexMetadata? = null,
        val search: String = "",
        val loading: Boolean = true,
        val failed: Boolean = false,
    ) : ViewerState
}

/** Satu halaman PDF dirender per waktu agar memori tetap kecil. */
data class PdfViewer(
    override val file: File,
    val page: Int = 0,
    val pageCount: Int = 0,
    val bitmap: Bitmap? = null,
    val loading: Boolean = true,
    val failed: Boolean = false,
) : ViewerState
