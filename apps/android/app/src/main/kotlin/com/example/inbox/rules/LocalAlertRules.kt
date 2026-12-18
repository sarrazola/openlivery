package com.example.inbox.rules

import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus

/**
 * Which conversations of a fresh page of the open inbox now need a person: a
 * new customer message in a human-handled case, or a case just assigned to
 * this person. Only changes count, so the first page seen rings for nothing.
 */
class LocalAlertRules {
    private data class Seen(val lastInboundAt: String, val assigneeId: String?)

    /** What the last poll looked like, so only changes make noise. */
    private val seen = HashMap<String, Seen>()
    private var primed = false

    /** Forget what was seen: a new session starts from its own first poll. */
    fun reset() {
        seen.clear()
        primed = false
    }

    /** Compare a fresh page of open conversations with the last one. */
    fun observe(rows: List<Conversation>, userId: String?, openConversationId: String?): List<Conversation> {
        val next = HashMap<String, Seen>()
        val alerts = ArrayList<Conversation>()
        for (row in rows) {
            if (row.status != ConversationStatus.OPEN) continue
            val current = Seen(row.lastInboundAt ?: "", row.assigneeId)
            next[row.id] = current
            if (!primed || row.mode != ConversationMode.HUMAN || row.id == openConversationId) continue
            val previous = seen[row.id]
            val newMessage = row.unreadCount > 0 && (previous == null || previous.lastInboundAt != current.lastInboundAt)
            val assignedToMe = userId != null && row.assigneeId == userId && previous?.assigneeId != row.assigneeId
            if (newMessage || assignedToMe) alerts.add(row)
        }
        // Rows that left the page keep their entry, so a case that scrolls
        // out and back in does not ring again for the same message.
        seen.putAll(next)
        primed = true
        return alerts
    }
}
