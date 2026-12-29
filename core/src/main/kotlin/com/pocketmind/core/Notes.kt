package com.pocketmind.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

@Serializable
data class Note(val id: Int, val text: String, val createdAt: Long)

@Serializable
private data class NotesFile(val nextId: Int = 1, val notes: List<Note> = emptyList())

/** Writes a file in one step, so a crash halfway never leaves a broken file. */
fun File.writeSafely(text: String) {
    parentFile?.mkdirs()
    val temp = File(parentFile, "$name.tmp")
    temp.writeText(text)
    Files.move(temp.toPath(), toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** The user's notes, kept in one private file on the phone. */
class NoteStore(private val file: File, private val now: () -> Long = System::currentTimeMillis) {
    private val json = Json { ignoreUnknownKeys = true }
    private var data = load()

    /** Called after every change. */
    var onChange: () -> Unit = {}

    private fun load(): NotesFile {
        if (!file.exists()) return NotesFile()
        return try {
            json.decodeFromString<NotesFile>(file.readText())
        } catch (e: Exception) {
            // Keep the unreadable file instead of writing over it.
            file.copyTo(File(file.path + ".damaged"), overwrite = true)
            NotesFile()
        }
    }

    private fun save(updated: NotesFile) {
        file.writeSafely(json.encodeToString(NotesFile.serializer(), updated))
        data = updated
        onChange()
    }

    @Synchronized fun all(): List<Note> = data.notes.sortedByDescending { it.id }

    @Synchronized fun add(text: String): Note {
        val note = Note(data.nextId, text.trim(), now())
        save(NotesFile(data.nextId + 1, data.notes + note))
        return note
    }

    @Synchronized fun get(id: Int): Note? = data.notes.find { it.id == id }

    @Synchronized fun delete(id: Int): Note? {
        val note = get(id) ?: return null
        save(data.copy(notes = data.notes - note))
        return note
    }

    /** Ranks notes by how many of the words they contain. An empty query lists every note. */
    @Synchronized fun search(query: String): List<Note> {
        val words = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 && it !in STOP_WORDS }
        if (words.isEmpty()) return all()
        return all().map { n -> n to words.count { n.text.lowercase().contains(it) } }
            .filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }

    private companion object {
        val STOP_WORDS = setOf("the", "my", "me", "a", "an", "of", "to", "in", "on", "for", "is", "about", "note", "notes", "all")
    }
}
