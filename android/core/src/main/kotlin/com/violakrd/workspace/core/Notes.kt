package com.violakrd.workspace.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.MultipartBody
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class Note(
    val id: String,
    @EncodeDefault val title: String = "",
    @EncodeDefault val body: String = "",
    @EncodeDefault val updatedAt: String = "",
    /** A drawing over the page, as a `data:image/png` address. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sketch: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val attachments: List<NoteFile>? = null,
) {
    val files: List<NoteFile> get() = attachments.orEmpty()
    val moment: Instant? get() = runCatching { Instant.parse(updatedAt) }.getOrNull() ?: parseWorkspaceTime(updatedAt)
    val hasContent: Boolean get() = title.isNotBlank() || !sketch.isNullOrEmpty() || files.isNotEmpty() || !NoteBody.parse(body).isEmpty

    /** The words alone. Kept, because the search asks every note again with each letter. */
    val plain: String by lazy { NoteBody.parse(body).plain }

    public fun fits(search: String): Boolean = search.isBlank() || "$title $plain".contains(search.trim(), ignoreCase = true)

    /** What stands in the way of saving. The server takes all notes or none. */
    val problem: String?
        get() = when {
            title.length > 500 -> "The title can have 500 letters."
            body.length > 100_000 -> "This note is too long. Move a part of it into a new one."
            (sketch?.length ?: 0) > 1_500_000 -> "The drawing is too large."
            files.size > 50 -> "A note can have 50 files."
            else -> null
        }

    public companion object {
        public const val MOST: Int = 1000
        public fun new(now: Instant = Instant.now()): Note = Note(UUID.randomUUID().toString(), updatedAt = "${now.truncatedTo(ChronoUnit.MILLIS)}")
    }
}

@Serializable
public data class NoteFile(val id: String, val name: String = "") {
    val isPicture: Boolean get() = Regex("(?i).*\\.(png|jpe?g|gif|webp|avif|heic)").matches(name)
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
/** An empty list is sent too: it is how the last note is deleted. */
public data class Notes(@EncodeDefault val notes: List<Note> = emptyList()) {
    /** Newest first, under the website's three titles. */
    public fun groups(search: String, now: Instant, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, List<Note>>> {
        val today = LocalDate.ofInstant(now, zone)
        return notes.filter { it.fits(search) }.sortedByDescending { it.moment ?: Instant.EPOCH }.groupBy { note ->
            val moment = note.moment ?: Instant.EPOCH
            when {
                LocalDate.ofInstant(moment, zone) == today -> "Today"
                moment > now.minus(7, ChronoUnit.DAYS) -> "Previous 7 days"
                else -> "Earlier"
            }
        }.toList()
    }

    /**
     * Puts one changed note into the list that the server has now. [base] is the note as it was when the change began.
     * When somebody changed the same note in the meantime, on the website or another phone, both stay.
     */
    public fun with(mine: Note, base: Note?): Merged {
        val theirs = notes.firstOrNull { it.id == mine.id }
        if (theirs == null) return if (mine.hasContent) Merged(Notes(listOf(mine) + notes), mine) else Merged(this, null)
        val isSame = theirs == mine || theirs.copy(updatedAt = mine.updatedAt) == mine
        if (base == null || isSame || theirs.copy(updatedAt = "") == base.copy(updatedAt = "")) {
            return if (mine.hasContent) Merged(Notes(notes.map { if (it.id == mine.id) mine else it }), mine) else Merged(Notes(notes - theirs), null)
        }
        val second = mine.copy(id = UUID.randomUUID().toString(), title = (mine.title.ifBlank { "Note" } + " (2)").take(500))
        return Merged(Notes(listOf(second) + notes), second, isCopy = true)
    }

    public data class Merged(val notes: Notes, val mine: Note?, val isCopy: Boolean = false)
}

public fun WorkspaceHttp.noteFile(file: NoteFile): HttpUrl = address("workspace/note-attachments/${file.id}")

internal fun noteForm(file: Upload): MultipartBody = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", file.name, file.body()).build()
