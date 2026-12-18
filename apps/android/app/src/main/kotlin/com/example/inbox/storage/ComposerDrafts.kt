package com.example.inbox.storage

import com.example.inbox.api.ApiClient
import com.example.inbox.api.OutgoingFile
import com.example.inbox.api.Session
import java.io.File
import kotlinx.serialization.Serializable

/**
 * Unsent text and files, kept per conversation.
 *
 * The text is written to disk, so it is still there after the app restarts;
 * a staged file is only remembered while the app runs. A draft goes when it
 * is sent, when its conversation is resolved or deleted, and when the account
 * signs out, so one written under an account is never shown to the next.
 */
object ComposerDrafts {
    const val LIMIT = 50

    class Draft(val text: String, val file: OutgoingFile? = null)

    @Serializable
    private data class Saved(val key: String, val text: String)

    @Serializable
    private data class Document(val drafts: List<Saved> = emptyList())

    /** Nothing is kept on disk until this is set; pointing it elsewhere starts from what that directory holds. */
    @Volatile var directory: File? = null
        @Synchronized set(value) {
            field = value
            drafts.clear()
            restored = false
        }
    /** Called after every change, so whoever owns the disk can write the file off the calling thread. */
    @Volatile var onChange: (() -> Unit)? = null

    // Oldest first, which is the order they leave in once there are too many.
    private val drafts = LinkedHashMap<String, Draft>()
    private var restored = false

    private val file: File? get() = directory?.let { File(it, "drafts.v1.json") }

    /** A draft belongs to one person in one workspace on one server. */
    fun key(server: String, session: Session, conversationId: String): String =
        "$server:${session.clientId}:${session.userId ?: "legacy"}:$conversationId"

    @Synchronized
    fun get(key: String): Draft? {
        restore()
        return drafts[key]
    }

    fun set(key: String, text: String, file: OutgoingFile? = null) {
        synchronized(this) {
            restore()
            val held = drafts[key]
            if ((held?.text ?: "") == text && held?.file == file) return
            if (text.isEmpty() && file == null) {
                drafts.remove(key)
            } else {
                drafts[key] = Draft(text, file)
                while (drafts.size > LIMIT) drafts.remove(drafts.keys.first())
            }
        }
        onChange?.invoke()
    }

    fun remove(key: String) = set(key, "")

    /** A conversation that was deleted takes what was typed for it along, whoever typed it. */
    fun removeConversations(ids: List<String>) {
        synchronized(this) {
            restore()
            drafts.keys.filter { key -> ids.any { key.endsWith(":$it") } }.forEach { drafts.remove(it) }
        }
        onChange?.invoke()
    }

    @Synchronized
    fun clear() {
        drafts.values.forEach { it.file?.file?.delete() }
        drafts.clear()
        restored = true
        file?.delete()
    }

    /** Writes what is held now; only the text, never a staged file. */
    fun persist() {
        val target = file ?: return
        val saved = synchronized(this) {
            // What is on disk has not been read yet, so there is nothing newer to replace it with.
            if (!restored) return
            drafts.filter { it.value.text.isNotEmpty() }.map { Saved(it.key, it.value.text) }
        }
        runCatching {
            if (saved.isEmpty()) target.delete()
            else DeviceCache.replace(target, ApiClient.json.encodeToString(Document.serializer(), Document(saved)))
        }
    }

    private fun restore() {
        if (restored) return
        val target = file ?: return
        restored = true
        val text = runCatching { target.readText() }.getOrNull() ?: return
        val document = runCatching { ApiClient.json.decodeFromString(Document.serializer(), text) }.getOrNull()
        if (document == null) {
            // Damaged, or written by a build that kept it differently: of no use to this one.
            target.delete()
            return
        }
        for (saved in document.drafts.takeLast(LIMIT)) if (saved.text.isNotEmpty()) drafts[saved.key] = Draft(saved.text)
    }
}
