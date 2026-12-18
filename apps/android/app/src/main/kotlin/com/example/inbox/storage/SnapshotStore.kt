package com.example.inbox.storage

import com.example.inbox.api.ApiClient
import com.example.inbox.api.Conversation
import com.example.inbox.api.InboxSummary
import com.example.inbox.api.Session
import java.io.File
import kotlinx.serialization.Serializable

/**
 * What the last signed-in launch saw: the session's identity and the first
 * page of the open inbox, so the next launch draws them at once and refreshes
 * behind them instead of showing a spinner until the network answers.
 *
 * The file never carries the credential; that stays in the encrypted store and
 * is joined back in when the snapshot is read. It is removed on sign-out or
 * when the server no longer accepts the session.
 */
@Serializable
data class Snapshot(
    val server: String,
    val session: Session,
    val conversations: List<Conversation> = emptyList(),
    val summary: InboxSummary? = null,
    val savedAt: Long = 0,
)

object SnapshotStore {
    /** Enough rows to fill a screen a few times over; paging refills the rest. */
    const val ROW_LIMIT = 40

    /** Nothing is kept until this is set. */
    @Volatile var directory: File? = null

    private val file: File? get() = directory?.let { File(it, "snapshot.v1.json") }

    fun load(server: String, token: String): Snapshot? {
        val target = file ?: return null
        if (token.isEmpty()) return null
        val text = runCatching { target.readText() }.getOrNull() ?: return null
        val snapshot = runCatching { ApiClient.json.decodeFromString(Snapshot.serializer(), text) }.getOrNull()
        if (snapshot == null) {
            // Damaged, or written by a build that kept it differently: of no use to this one.
            target.delete()
            return null
        }
        if (snapshot.server != server) return null
        return snapshot.copy(session = snapshot.session.copy(token = token))
    }

    fun save(server: String, session: Session, conversations: List<Conversation>, summary: InboxSummary?) {
        val target = file ?: return
        val snapshot = Snapshot(server, session.copy(token = ""), conversations.take(ROW_LIMIT), summary, System.currentTimeMillis())
        // A launch without the snapshot is the state before this file existed.
        runCatching { DeviceCache.replace(target, ApiClient.json.encodeToString(Snapshot.serializer(), snapshot)) }
    }

    fun clear() {
        file?.delete()
    }
}
