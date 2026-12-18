package com.example.inbox.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/// What the portal API returns. Keys arrive in snake_case and the shared Json
/// maps them to these camelCase names, so nothing here spells a wire key.

@Serializable
data class Branding(
    val agencyName: String = "",
    val clientName: String = "",
    val portalTitle: String = "",
    val brandColor: String = "",
    val agencyLogoUrl: String? = null,
    val clientLogoUrl: String? = null,
)

/** How the server expects to be able to notify this app; `enabled = false` means initialise nothing. */
@Serializable
data class PushConfig(val enabled: Boolean = false, val provider: String = "none")

@Serializable
data class PrivacyDestination(val kind: String, val name: String = "", val host: String = "", val capabilities: List<String> = emptyList())

@Serializable
data class PrivacyDisclosure(val version: String = "", val destinations: List<PrivacyDestination> = emptyList())

@Serializable
data class Session(
    val token: String,
    val portalSlug: String,
    val clientId: String,
    val userId: String? = null,
    val userName: String = "",
    val role: String? = null,
    val permissions: List<String>? = null,
    val branding: Branding,
    val push: PushConfig = PushConfig(),
    val apiVersion: Int = 1,
    val privacy: PrivacyDisclosure? = null,
) {
    /** The server's current grants are authoritative, including an empty list. */
    fun has(permission: String): Boolean = permissions?.contains(permission) ?: false
}

@Serializable
data class HostedAccount(val server: String, val session: Session) {
    val id: String get() = "$server|${session.clientId}|${session.userId ?: ""}"
}

@Serializable
data class HostedSignInResponse(val accounts: List<HostedAccount> = emptyList())

@Serializable
data class Attachment(val id: String, val kind: String = "", val mime: String = "", val filename: String? = null, val sizeBytes: Long = 0)

@Serializable
enum class ConversationMode { @SerialName("ai") AI, @SerialName("human") HUMAN }

@Serializable
enum class ConversationStatus { @SerialName("open") OPEN, @SerialName("resolved") RESOLVED }

@Serializable
enum class Availability { @SerialName("online") ONLINE, @SerialName("away") AWAY }

/** What a channel accepts; `null` means the server did not say, which reads as allowed. */
@Serializable
data class ChannelCapabilities(
    val text: Boolean? = null,
    val image: Boolean? = null,
    val audio: Boolean? = null,
    val video: Boolean? = null,
    val file: Boolean? = null,
    val quotes: Boolean? = null,
    val reactions: Boolean? = null,
    val templates: Boolean? = null,
) {
    fun mergedOver(base: ChannelCapabilities): ChannelCapabilities = ChannelCapabilities(
        text ?: base.text, image ?: base.image, audio ?: base.audio, video ?: base.video,
        file ?: base.file, quotes ?: base.quotes, reactions ?: base.reactions, templates ?: base.templates,
    )

    companion object {
        val everything = ChannelCapabilities(true, true, true, true, true, true, true, true)
    }
}

@Serializable
data class Message(
    val id: String,
    val role: String = "",
    val kind: String = "message",
    /** The event name and its variables on an activity row. */
    val activity: JsonObject? = null,
    val content: String = "",
    val senderType: String = "",
    val senderName: String? = null,
    val externalMessageId: String? = null,
    val deliveryStatus: String? = null,
    val deliveryError: String? = null,
    val reaction: String? = null,
    val incomingReaction: String? = null,
    val quotedMessageId: String? = null,
    /** What the person could tap on a template that was sent; a record, never a control. */
    val buttons: List<MessageButton>? = null,
    val createdAt: String = "",
    val attachments: List<Attachment> = emptyList(),
) {
    val isActivity: Boolean get() = kind == "activity"
    val isOutgoing: Boolean get() = role == "assistant"
    val isAI: Boolean get() = isOutgoing && senderType == "ai"

    /** How a variable reads inside an activity sentence. */
    fun activityValue(key: String): String? {
        val value = activity?.get(key) ?: return null
        val primitive = value as? JsonPrimitive ?: return null
        val raw = primitive.content
        return if (!primitive.isString) raw.toDoubleOrNull()?.let { if (it == Math.floor(it)) it.toLong().toString() else raw } ?: raw else raw
    }
}

@Serializable
data class MessageButton(val type: String = "", val text: String = "")

/** The call a phone conversation was. */
@Serializable
data class PhoneCall(
    val caller: String? = null, val startedAt: String = "", val endedAt: String? = null,
    val durationSeconds: Int? = null, val costUsd: Double? = null, val summary: String? = null,
)

/** A file staged for sending: where it is, what to call it and its type. */
data class OutgoingFile(val file: java.io.File, val name: String, val mime: String) {
    val isAudio: Boolean get() = mime.startsWith("audio/")
}

/** The list row: everything a conversation is, except its messages. */
@Serializable
data class Conversation(
    val id: String,
    val clientId: String = "",
    val agentId: String = "",
    val title: String = "",
    val mode: ConversationMode = ConversationMode.HUMAN,
    val status: ConversationStatus = ConversationStatus.OPEN,
    val channel: String = "",
    val externalChatId: String? = null,
    val contactName: String? = null,
    val contactId: String? = null,
    val contactEmail: String? = null,
    val preview: String = "",
    val unread: Boolean = false,
    val unreadCount: Int = 0,
    val assigneeId: String? = null,
    val assigneeName: String? = null,
    val teamId: String? = null,
    val teamName: String? = null,
    val replyWindowUntil: String? = null,
    val replyWindowOpen: Boolean = true,
    val humanReplyWindowOpen: Boolean? = null,
    val humanReplyWindowUntil: String? = null,
    val replyBlockReason: String? = null,
    val socialChannelId: String? = null,
    val channelCapabilities: ChannelCapabilities? = null,
    val lastInboundAt: String? = null,
    val resolvedAt: String? = null,
    val archivedAt: String? = null,
    /** Set after a reply from the business's own phone: the assistant stays quiet until then. */
    val phonePauseUntil: String? = null,
    /** The account this runs on, when the business has several on one channel. */
    val accountLabel: String? = null,
    /** The ad or post the case started from. */
    val acquisition: JsonObject? = null,
    val firstReplyAt: String? = null,
    val takenOverAt: String? = null,
    val waitingSince: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

/** A conversation with its messages. */
@Serializable
data class ConversationDetail(
    val id: String,
    val clientId: String = "",
    val agentId: String = "",
    val title: String = "",
    val mode: ConversationMode = ConversationMode.HUMAN,
    val status: ConversationStatus = ConversationStatus.OPEN,
    val channel: String = "",
    val externalChatId: String? = null,
    val contactName: String? = null,
    val contactId: String? = null,
    val contactEmail: String? = null,
    val preview: String = "",
    val unread: Boolean = false,
    val unreadCount: Int = 0,
    val assigneeId: String? = null,
    val assigneeName: String? = null,
    val teamId: String? = null,
    val teamName: String? = null,
    val replyWindowUntil: String? = null,
    val replyWindowOpen: Boolean = true,
    val humanReplyWindowOpen: Boolean? = null,
    val humanReplyWindowUntil: String? = null,
    val replyBlockReason: String? = null,
    val socialChannelId: String? = null,
    val channelCapabilities: ChannelCapabilities? = null,
    val lastInboundAt: String? = null,
    val resolvedAt: String? = null,
    val archivedAt: String? = null,
    /** Set after a reply from the business's own phone: the assistant stays quiet until then. */
    val phonePauseUntil: String? = null,
    /** The account this runs on, when the business has several on one channel. */
    val accountLabel: String? = null,
    /** The ad or post the case started from. */
    val acquisition: JsonObject? = null,
    val firstReplyAt: String? = null,
    val takenOverAt: String? = null,
    val waitingSince: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
    val messages: List<Message> = emptyList(),
    /** Only on a phone conversation. */
    val phoneCall: PhoneCall? = null,
) {
    /** The list row shape, for everything that reasons about a conversation without its messages. */
    val summary: Conversation
        // By name: the two classes list the same fields, and a positional copy shifts silently when one is added.
        get() = Conversation(
            id = id, clientId = clientId, agentId = agentId, title = title, mode = mode, status = status, channel = channel,
            externalChatId = externalChatId, contactName = contactName, contactId = contactId, contactEmail = contactEmail, preview = preview,
            unread = unread, unreadCount = unreadCount, assigneeId = assigneeId, assigneeName = assigneeName, teamId = teamId, teamName = teamName,
            replyWindowUntil = replyWindowUntil, replyWindowOpen = replyWindowOpen, humanReplyWindowOpen = humanReplyWindowOpen,
            humanReplyWindowUntil = humanReplyWindowUntil, replyBlockReason = replyBlockReason, socialChannelId = socialChannelId,
            channelCapabilities = channelCapabilities, lastInboundAt = lastInboundAt, resolvedAt = resolvedAt, archivedAt = archivedAt,
            phonePauseUntil = phonePauseUntil, accountLabel = accountLabel, acquisition = acquisition, firstReplyAt = firstReplyAt,
            takenOverAt = takenOverAt, waitingSince = waitingSince, createdAt = createdAt, updatedAt = updatedAt,
        )

    companion object {
        /** A row opened from the list, before its messages have loaded. */
        fun opening(c: Conversation): ConversationDetail = ConversationDetail(
            id = c.id, clientId = c.clientId, agentId = c.agentId, title = c.title, mode = c.mode, status = c.status, channel = c.channel,
            externalChatId = c.externalChatId, contactName = c.contactName, contactId = c.contactId, contactEmail = c.contactEmail,
            preview = c.preview, unread = c.unread, unreadCount = c.unreadCount, assigneeId = c.assigneeId, assigneeName = c.assigneeName,
            teamId = c.teamId, teamName = c.teamName, replyWindowUntil = c.replyWindowUntil, replyWindowOpen = c.replyWindowOpen,
            humanReplyWindowOpen = c.humanReplyWindowOpen, humanReplyWindowUntil = c.humanReplyWindowUntil, replyBlockReason = c.replyBlockReason,
            socialChannelId = c.socialChannelId, channelCapabilities = c.channelCapabilities, lastInboundAt = c.lastInboundAt,
            resolvedAt = c.resolvedAt, archivedAt = c.archivedAt, phonePauseUntil = c.phonePauseUntil, accountLabel = c.accountLabel,
            acquisition = c.acquisition, firstReplyAt = c.firstReplyAt, takenOverAt = c.takenOverAt, waitingSince = c.waitingSince,
            createdAt = c.createdAt, updatedAt = c.updatedAt,
        )
    }
}

@Serializable
data class InboxSummary(
    val open: Int = 0, val resolved: Int = 0, val human: Int = 0, val ai: Int = 0,
    val unread: Int = 0, val mine: Int = 0, val unassigned: Int = 0, val archived: Int = 0,
)

/** How many conversations a bulk action touched. */
@Serializable
data class BulkResult(val count: Int = 0)

/** The team's summary of a conversation; `stale` once messages arrived after it was written. */
@Serializable
data class ConversationSummary(
    val summary: String? = null, val summaryAt: String? = null, val summaryBy: String? = null,
    val messageCount: Int = 0, val currentMessageCount: Int = 0, val stale: Boolean = false,
)

@Serializable
data class PortalMember(val id: String, val name: String = "", val email: String = "", val availability: Availability = Availability.AWAY)

@Serializable
data class Team(
    val id: String,
    val name: String = "",
    val description: String = "",
    val strategy: String = "round_robin",
    val channels: List<String> = emptyList(),
    val isDefault: Boolean = false,
    val members: List<PortalMember> = emptyList(),
    val openCount: Int = 0,
    val unassignedCount: Int = 0,
)

@Serializable
data class ContactTag(
    val id: String,
    val name: String = "",
    val color: String = "#6b7280",
    val contactCount: Int = 0,
    val routeTeamId: String? = null,
    val routeTeamName: String? = null,
    val routeAssigneeId: String? = null,
    val routeAssigneeName: String? = null,
)

@Serializable data class ContactTagCreate(val name: String, val color: String? = null)
@Serializable data class ContactTagUpdate(val name: String? = null, val color: String? = null)
@Serializable data class ContactTagsSet(val tagIds: List<String>)

@Serializable
data class CannedReply(val id: String, val shortcut: String = "", val content: String = "", val updatedAt: String = "")

@Serializable data class CannedReplyCreate(val shortcut: String, val content: String)
@Serializable data class CannedReplyUpdate(val shortcut: String? = null, val content: String? = null)

@Serializable
data class Contact(
    val id: String,
    val name: String = "",
    val phone: String? = null,
    val email: String? = null,
    val notes: String = "",
    /** Custom field values by key, as the client defined them. */
    val attributes: Map<String, String>? = null,
    val tags: List<ContactTag>? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
    val conversationCount: Int = 0,
    val openCount: Int = 0,
    val lastActivityAt: String? = null,
    val blockedAt: String? = null,
    /** Blocked on WhatsApp itself as well, not only inside the inbox. */
    val hardBlocked: Boolean = false,
) {
    val isBlocked: Boolean get() = blockedAt != null
}

/** Whether a hard block can go through right now; the reason is `no_whatsapp_api` or `window_closed`. */
@Serializable
data class ContactBlockOptions(val hardAvailable: Boolean = false, val hardUnavailableReason: String? = null)

@Serializable
data class ContactCreate(val name: String? = null, val phone: String, val email: String? = null, val notes: String? = null, val attributes: Map<String, String>? = null)

/** A custom field the client defined for its contacts; the built-in ones are the name, phone and e-mail. */
@Serializable
data class ContactField(val key: String, val label: String = "", val kind: String = "text", val description: String = "", val builtin: Boolean = false) {
    companion object {
        /** The server replaces the whole set, so every field travels, empty ones included; null when there is nothing to send. */
        fun payload(fields: List<ContactField>, values: Map<String, String>): Map<String, String>? {
            if (fields.isEmpty()) return null
            return fields.associate { it.key to (values[it.key] ?: "").trim() }
        }

        /**
         * The same set, but only when the person changed a custom value. A save
         * replaces the whole set on the server, so an edit of the name alone must
         * not carry values read earlier over what the agent or a teammate stored since.
         */
        fun payload(fields: List<ContactField>, values: Map<String, String>, stored: Map<String, String>): Map<String, String>? {
            val next = payload(fields, values) ?: return null
            val changed = fields.any { (next[it.key] ?: "") != (stored[it.key] ?: "").trim() }
            return if (changed) next else null
        }
    }
}

/** A PATCH body: an absent field keeps its value; `clearEmail` sends `email: null`. */
data class ContactUpdate(
    val name: String? = null, val phone: String? = null, val email: String? = null, val clearEmail: Boolean = false, val notes: String? = null,
    val attributes: Map<String, String>? = null,
) {
    fun toJson(): String {
        val parts = ArrayList<String>()
        fun quote(value: String) = JsonPrimitive(value).toString()
        name?.let { parts.add("\"name\":${quote(it)}") }
        phone?.let { parts.add("\"phone\":${quote(it)}") }
        if (email != null) parts.add("\"email\":${quote(email)}") else if (clearEmail) parts.add("\"email\":null")
        notes?.let { parts.add("\"notes\":${quote(it)}") }
        attributes?.let { values -> parts.add("\"attributes\":{" + values.entries.joinToString(",") { "${quote(it.key)}:${quote(it.value)}" } + "}") }
        return "{" + parts.joinToString(",") + "}"
    }
}

@Serializable
data class TeamUpdate(
    val name: String, val description: String = "", val strategy: String = "round_robin", val channels: List<String> = emptyList(),
    val isDefault: Boolean = false, val memberIds: List<String> = emptyList(),
)

@Serializable data class ReportDay(val date: String = "", val started: Int = 0, val resolved: Int = 0)
@Serializable data class ReportChannel(val channel: String = "", val started: Int = 0)
@Serializable data class ReportAgent(val name: String = "", val availability: String = "", val replies: Int = 0, val assigned: Int = 0, val openNow: Int = 0)

@Serializable
data class PortalReport(
    val started: Int = 0, val resolved: Int = 0, val openNow: Int = 0, val inboundMessages: Int = 0, val humanReplies: Int = 0,
    val aiReplies: Int = 0, val activeContacts: Int = 0, val agentsOnline: Int = 0, val avgFirstReplySeconds: Double? = null,
    val avgResolutionSeconds: Double? = null, val byDay: List<ReportDay> = emptyList(), val byChannel: List<ReportChannel> = emptyList(),
    val byAgent: List<ReportAgent> = emptyList(),
)

@Serializable
data class PortalChannel(
    val channel: String = "", val status: String = "", val label: String? = null, val phoneNumber: String? = null, val displayName: String? = null,
    val supportsTemplates: Boolean = false, val id: String? = null, val provider: String? = null, val externalAccountId: String? = null,
    val username: String? = null, val capabilities: ChannelCapabilities? = null,
) {
    val listId: String get() = id ?: channel
}

@Serializable data class TemplateHeader(val format: String = "", val text: String = "", val parameters: List<String> = emptyList())

@Serializable
data class TemplateButton(
    val type: String = "", val text: String = "", val url: String = "", val phoneNumber: String = "", val example: String = "", val dynamic: Boolean = false,
)

@Serializable
data class Template(
    val id: String? = null, val name: String = "", val language: String = "", val category: String = "", val status: String = "",
    val parameterFormat: String = "POSITIONAL", val header: TemplateHeader? = null, val body: String = "", val footer: String = "",
    val buttons: List<TemplateButton> = emptyList(), val parameters: List<String> = emptyList(), val variables: Int = 0, val rejectedReason: String? = null,
) {
    val listId: String get() = "$name:$language"
}

@Serializable data class TemplateLocation(val latitude: Double, val longitude: Double, val name: String, val address: String)

/** What sending an approved template needs. No defaults, so every key reaches the server. */
@Serializable
data class TemplateSend(
    val name: String,
    val language: String,
    /** Body values in the order of the template's parameters. */
    val variables: List<String>,
    /** The header's variable, or the https link of its media. */
    val headerValue: String,
    val location: TemplateLocation?,
    /** One slot per button; only the dynamic ones are read. */
    val buttonValues: List<String>,
)

/** One conversation in the reports list: state, who handled it and timing. No message content. */
@Serializable
data class ReportConversation(
    val id: String, val createdAt: String = "", val status: String = "", val mode: String = "", val channel: String = "",
    val contactName: String? = null, val contactPhone: String? = null, val assigneeName: String? = null, val teamName: String? = null,
    val firstReplyS: Double? = null, val resolutionS: Double? = null,
)

@Serializable data class ReportConversationPage(val items: List<ReportConversation> = emptyList(), val total: Int = 0)

/** A template's header as it is submitted; `handle` is the uploaded sample of a media header. */
@Serializable data class TemplateHeaderIn(val format: String, val text: String, val handle: String)

@Serializable data class TemplateButtonIn(val type: String, val text: String, val url: String, val phoneNumber: String, val example: String)

/** A template sent for review. No defaults, so every key reaches the server. */
@Serializable
data class TemplateCreate(
    val name: String, val language: String, val category: String, val header: TemplateHeaderIn?, val body: String, val footer: String,
    val buttons: List<TemplateButtonIn>,
    /** One example per variable, by its name. */
    val examples: Map<String, String>,
)

@Serializable data class TemplateSampleOut(val handle: String = "")

/** Reaching out first: free text on the bridge, an approved template on WhatsApp Business. */
@Serializable
data class ConversationStart(val channel: String, val channelId: String? = null, val text: String? = null, val template: TemplateSend? = null)

@Serializable
data class DeviceRegistration(val token: String, val provider: String, val platform: String)

@Serializable
data class DeviceOut(val registered: Boolean = false, val provider: String = "")
