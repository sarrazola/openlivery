package com.example.inbox.storage

import com.example.inbox.api.ApiClient
import com.example.inbox.api.ConversationDetail
import java.io.File

/**
 * The threads opened most recently, kept on disk so they open at once and
 * still read without a connection.
 *
 * Bounded on purpose: a fixed number of threads, each cut to its latest
 * messages, text only (attachments stay in their own cache and download when
 * tapped). The least recently opened thread goes first when the limit is
 * reached. Sign-out and a rejected session remove the directory.
 */
object ThreadCache {
    const val THREAD_LIMIT = 30
    const val MESSAGE_LIMIT = 60
    /** How many of the newest open conversations the inbox fetches ahead. */
    const val PREFETCH_LIMIT = 10

    private const val EXTENSION = ".json"
    private const val STALE_PARTIAL_MS = 60_000L

    /** Nothing is kept until this is set. */
    @Volatile var directory: File? = null
    /** The `updatedAt` of every cached thread, so the inbox can tell which ones moved. */
    private val stamps = HashMap<String, String>()
    private var stampsLoaded = false
    private val lock = Any()

    private fun file(id: String): File? {
        val name = id.filter { it.isLetterOrDigit() || it == '-' }
        if (name.isEmpty()) return null
        return directory?.let { File(it, name + EXTENSION) }
    }

    private fun read(file: File): ConversationDetail? {
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        val detail = runCatching { ApiClient.json.decodeFromString(ConversationDetail.serializer(), text) }.getOrNull()
        // Damaged, or written by a build that kept it differently: of no use to this one.
        if (detail == null) file.delete()
        return detail
    }

    fun load(id: String): ConversationDetail? {
        val target = file(id) ?: return null
        val detail = read(target)?.takeIf { it.id == id } ?: return null
        // Opening a thread makes it the most recent one.
        target.setLastModified(System.currentTimeMillis())
        return detail
    }

    fun updatedAt(id: String): String? = synchronized(lock) {
        if (!stampsLoaded) {
            stampsLoaded = true
            for (file in files()) read(file)?.let { stamps[it.id] = it.updatedAt }
        }
        stamps[id]
    }

    fun save(detail: ConversationDetail) {
        val target = file(detail.id) ?: return
        val trimmed = detail.copy(messages = detail.messages.takeLast(MESSAGE_LIMIT))
        val written = runCatching { DeviceCache.replace(target, ApiClient.json.encodeToString(ConversationDetail.serializer(), trimmed)) }
        if (written.isFailure) return
        synchronized(lock) { stamps[detail.id] = detail.updatedAt }
        prune()
    }

    /** A deleted conversation leaves the phone as well. */
    fun remove(ids: List<String>) {
        for (id in ids) file(id)?.delete()
        synchronized(lock) { for (id in ids) stamps.remove(id) }
    }

    fun clear() {
        directory?.deleteRecursively()
        synchronized(lock) { stamps.clear(); stampsLoaded = true }
    }

    private fun files(): List<File> = directory?.listFiles { file -> file.name.endsWith(EXTENSION) }?.toList() ?: emptyList()

    private fun prune() {
        // A write the app died in the middle of left its unfinished copy behind.
        val limit = System.currentTimeMillis() - STALE_PARTIAL_MS
        directory?.listFiles { file -> file.name.endsWith(DeviceCache.PARTIAL) && file.lastModified() < limit }?.forEach { it.delete() }
        val kept = files()
        if (kept.size <= THREAD_LIMIT) return
        for (file in kept.sortedByDescending { it.lastModified() }.drop(THREAD_LIMIT)) {
            file.delete()
            synchronized(lock) { stamps.remove(file.name.removeSuffix(EXTENSION)) }
        }
    }
}
