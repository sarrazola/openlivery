package com.example.inbox.storage

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where the launch snapshot, the cached threads and the drafts live, and the
 * one lane their writes go through.
 *
 * Everything sits under the app's no-backup directory: private to the app and
 * left out of cloud backup and of a transfer to another phone. None of these
 * files carries the credential or the bytes of an attachment.
 */
object DeviceCache {
    private const val DRAFTS_DELAY_MS = 400L

    // One lane, so writes land in the order they were asked for and a removal waits for the ones before it.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val lane = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + lane)
    /** False from the moment an account signs out until the next one signs in. */
    @Volatile private var accepting = true
    private val draftsScheduled = AtomicBoolean(false)

    fun install(context: Context) {
        val root = File(context.noBackupFilesDir, "inbox")
        SnapshotStore.directory = root
        ThreadCache.directory = File(root, "threads")
        ComposerDrafts.directory = root
        ComposerDrafts.onChange = { saveDraftsSoon() }
    }

    /** Runs a write off the calling thread, unless the account it was for has signed out since. */
    fun write(block: () -> Unit) {
        scope.launch { if (accepting) runCatching(block) }
    }

    /** Typing changes a draft many times a second; the file follows a moment later, once. */
    private fun saveDraftsSoon() {
        if (!draftsScheduled.compareAndSet(false, true)) return
        scope.launch {
            delay(DRAFTS_DELAY_MS)
            draftsScheduled.set(false)
            runCatching { ComposerDrafts.persist() }
        }
    }

    /** Leaving the app may be the last thing it does, so the drafts do not wait for their delay. */
    fun flushDrafts() {
        scope.launch { runCatching { ComposerDrafts.persist() } }
    }

    /** Nothing more is kept for this account, and what was goes once the writes already under way are done. */
    suspend fun close() {
        accepting = false
        withContext(lane) { remove() }
    }

    /** A sign-in starts from nothing, whatever an earlier account left on this phone. */
    fun open() {
        remove()
        accepting = true
    }

    private fun remove() {
        SnapshotStore.clear()
        ThreadCache.clear()
        ComposerDrafts.clear()
    }

    /** Replaces a file in one step, so a reader never finds half of it. */
    fun replace(file: File, text: String) {
        val parent = file.parentFile ?: throw IllegalStateException("no directory for ${file.name}")
        parent.mkdirs()
        val temporary = File.createTempFile(file.name, PARTIAL, parent)
        try {
            temporary.writeText(text)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    /** What a write leaves behind when the app dies in the middle of it. */
    const val PARTIAL = ".part"
}
