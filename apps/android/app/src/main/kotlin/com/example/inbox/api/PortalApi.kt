package com.example.inbox.api

import java.net.URL
import java.net.URLEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** The portal endpoints the app calls, one function per route. */
object PortalApi {
    private fun enc(value: String) = ApiClient.encodePathComponent(value)
    private fun portal(session: Session, path: String) = ApiClient.portalPath(session, path)
    private fun q(value: String) = URLEncoder.encode(value, "UTF-8")
    /** Bodies whose null keys the server must see, such as clearing a team. */
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private val explicit = kotlinx.serialization.json.Json(ApiClient.json) { explicitNulls = true }

    data class ConversationFilters(
        val status: ConversationStatus? = null,
        /** The archive is its own inbox: asking for it replaces the status. */
        val archived: Boolean = false,
        val mode: ConversationMode? = null,
        val assignee: String? = null,
        val team: String? = null,
        val unread: Boolean = false,
        val channel: String? = null,
        val search: String? = null,
        val limit: Int? = null,
        val offset: Int? = null,
    )

    /** Only advertised filters are sent; the server owns unread and assignment semantics. */
    fun conversationQuery(o: ConversationFilters): String {
        val items = ArrayList<String>()
        if (o.archived) items.add("archived=1") else o.status?.let { items.add("status=${it.name.lowercase()}") }
        o.mode?.let { items.add("mode=${it.name.lowercase()}") }
        o.assignee?.takeIf { it.isNotEmpty() }?.let { items.add("assignee=${q(it)}") }
        o.team?.takeIf { it.isNotEmpty() }?.let { items.add("team=${q(it)}") }
        o.channel?.takeIf { it.isNotEmpty() }?.let { items.add("channel=${q(it)}") }
        o.search?.trim()?.takeIf { it.isNotEmpty() }?.let { items.add("search=${q(it)}") }
        if (o.unread) items.add("unread=true")
        o.limit?.let { items.add("limit=${it.coerceIn(1, 200)}") }
        o.offset?.let { items.add("offset=${it.coerceAtLeast(0)}") }
        return if (items.isEmpty()) "" else "?" + items.joinToString("&")
    }

    @Serializable
    private data class Credentials(val email: String, val password: String)

    suspend fun signIn(server: String, email: String, password: String): Session =
        ApiClient.request(server, "/mobile/sign-in", Session.serializer(), "POST", ApiClient.encode(Credentials(email, password)))

    /** Sign in by e-mail alone through the hosted service's directory. */
    suspend fun hostedSignIn(url: URL, email: String, password: String): List<HostedAccount> =
        ApiClient.request(url, HostedSignInResponse.serializer(), "POST", ApiClient.encode(Credentials(email, password))).accounts

    /** Re-checks a stored token on launch and refreshes branding the agency may have changed. */
    suspend fun resumeSession(server: String, token: String): Session =
        ApiClient.request(server, "/mobile/session", Session.serializer(), token = token)

    suspend fun listConversations(server: String, session: Session, filters: ConversationFilters): List<Conversation> =
        ApiClient.request(server, portal(session, "/conversations${conversationQuery(filters)}"), ListSerializer(Conversation.serializer()), token = session.token)

    suspend fun inboxSummary(server: String, session: Session): InboxSummary =
        ApiClient.request(server, portal(session, "/conversations/summary"), InboxSummary.serializer(), token = session.token)

    suspend fun conversation(server: String, session: Session, id: String): ConversationDetail =
        ApiClient.request(server, portal(session, "/conversations/${enc(id)}"), ConversationDetail.serializer(), token = session.token)

    private suspend fun change(server: String, session: Session, id: String, action: String, method: String, body: String): ConversationDetail =
        ApiClient.request(server, portal(session, "/conversations/${enc(id)}/$action"), ConversationDetail.serializer(), method, body, session.token)

    @Serializable private data class ModeBody(val mode: ConversationMode)
    @Serializable private data class StatusBody(val status: String)
    @Serializable private data class AssignBody(val assigneeId: String)
    @Serializable private data class TeamBody(val teamId: String?)
    @Serializable private data class ReplyBody(val content: String, val quotedMessageId: String?)
    @Serializable private data class ReactionBody(val emoji: String)
    @Serializable private data class AvailabilityBody(val availability: Availability)
    @Serializable private data class ArchiveBody(val archived: Boolean)
    @Serializable private data class SelectionBody(val ids: List<String>)
    @Serializable private data class SummaryBody(val language: String)
    @Serializable private data class MergeBody(val primaryContactId: String)

    suspend fun setMode(server: String, session: Session, id: String, mode: ConversationMode) =
        change(server, session, id, "mode", "PATCH", ApiClient.encode(ModeBody(mode)))

    /** Resolved cases are final. New customer messages create another case. */
    suspend fun resolve(server: String, session: Session, id: String) =
        change(server, session, id, "status", "PATCH", ApiClient.encode(StatusBody("resolved")))

    suspend fun assign(server: String, session: Session, id: String, assigneeId: String) =
        change(server, session, id, "assignment", "POST", ApiClient.encode(AssignBody(assigneeId)))

    suspend fun setTeam(server: String, session: Session, id: String, teamId: String?) =
        change(server, session, id, "team", "PATCH", explicit.encodeToString(TeamBody.serializer(), TeamBody(teamId)))

    /** Archiving takes a resolved conversation out of the inbox; restoring puts it back among the resolved. */
    suspend fun setArchived(server: String, session: Session, id: String, archived: Boolean) =
        change(server, session, id, "archive", "PATCH", ApiClient.encode(ArchiveBody(archived)))

    /** Removes the conversation with its messages and attachments. Final. */
    suspend fun deleteConversation(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/conversations/${enc(id)}"), "DELETE", token = session.token)

    suspend fun archiveResolved(server: String, session: Session): BulkResult =
        ApiClient.request(server, portal(session, "/conversations/archive-resolved"), BulkResult.serializer(), "POST", token = session.token)

    /**
     * Deletes the given archived conversations. The ids always travel: without
     * them the route deletes every archived row, the ones no list shows included.
     */
    suspend fun deleteArchived(server: String, session: Session, ids: List<String>): BulkResult =
        ApiClient.request(server, portal(session, "/conversations/delete-archived"), BulkResult.serializer(), "POST", ApiClient.encode(SelectionBody(ids)), session.token)

    /** The stored summary; reading never writes one. */
    suspend fun conversationSummary(server: String, session: Session, id: String): ConversationSummary =
        ApiClient.request(server, portal(session, "/conversations/${enc(id)}/summary"), ConversationSummary.serializer(), token = session.token)

    /** Writes the summary again, in the reader's language. Runs the model, so only on request. */
    suspend fun summarize(server: String, session: Session, id: String, language: String): ConversationSummary =
        ApiClient.request(server, portal(session, "/conversations/${enc(id)}/summary"), ConversationSummary.serializer(), "POST", ApiClient.encode(SummaryBody(language)), session.token)

    suspend fun markRead(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/conversations/${enc(id)}/read"), "POST", token = session.token)

    suspend fun reply(server: String, session: Session, id: String, content: String, quotedMessageId: String?) =
        change(server, session, id, "reply", "POST", explicit.encodeToString(ReplyBody.serializer(), ReplyBody(content, quotedMessageId)))

    /** Reaches a person again once the reply window has closed. */
    suspend fun replyWithTemplate(server: String, session: Session, id: String, template: TemplateSend) =
        change(server, session, id, "reply-template", "POST", ApiClient.encode(template))

    suspend fun replyWithFile(server: String, session: Session, id: String, file: OutgoingFile, caption: String): ConversationDetail =
        ApiClient.upload(server, portal(session, "/conversations/${enc(id)}/reply-media"), session.token, file, caption, ConversationDetail.serializer())

    suspend fun react(server: String, session: Session, id: String, messageId: String, emoji: String) =
        change(server, session, id, "messages/${enc(messageId)}/reaction", "POST", ApiClient.encode(ReactionBody(emoji)))

    /** Where an attachment can be fetched from, with the session's credentials. */
    fun attachmentUrl(server: String, session: Session, conversationId: String, attachmentId: String): String =
        "$server/api${portal(session, "/conversations/${enc(conversationId)}/attachments/${enc(attachmentId)}")}"

    suspend fun members(server: String, session: Session): List<PortalMember> =
        ApiClient.request(server, portal(session, "/members"), ListSerializer(PortalMember.serializer()), token = session.token)

    suspend fun teams(server: String, session: Session): List<Team> =
        ApiClient.request(server, portal(session, "/teams"), ListSerializer(Team.serializer()), token = session.token)

    suspend fun setAvailability(server: String, session: Session, availability: Availability): PortalMember =
        ApiClient.request(server, portal(session, "/me"), PortalMember.serializer(), "PATCH", ApiClient.encode(AvailabilityBody(availability)), session.token)

    suspend fun createTeam(server: String, session: Session, team: TeamUpdate): Team =
        ApiClient.request(server, portal(session, "/teams"), Team.serializer(), "POST", ApiClient.encode(team), session.token)

    suspend fun updateTeam(server: String, session: Session, id: String, team: TeamUpdate): Team =
        ApiClient.request(server, portal(session, "/teams/${enc(id)}"), Team.serializer(), "PATCH", ApiClient.encode(team), session.token)

    suspend fun deleteTeam(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/teams/${enc(id)}"), "DELETE", token = session.token)

    data class ReportFilters(val from: String, val to: String, val tzOffset: Int, val channel: String? = null, val teamId: String? = null, val assigneeId: String? = null)

    /** What narrows the conversations list on top of the report's own filters. */
    data class ReportListFilters(val status: String? = null, val mode: String? = null, val search: String = "", val limit: Int = 50, val offset: Int = 0)

    fun reportQuery(f: ReportFilters): String {
        val items = arrayListOf("from=${q(f.from)}", "to=${q(f.to)}", "tz_offset=${f.tzOffset}")
        f.channel?.takeIf { it.isNotEmpty() }?.let { items.add("channel=${q(it)}") }
        f.assigneeId?.takeIf { it.isNotEmpty() }?.let { items.add("assignee_id=${q(it)}") }
        f.teamId?.takeIf { it.isNotEmpty() }?.let { items.add("team_id=${q(it)}") }
        return "?" + items.joinToString("&")
    }

    /** The list groups days by a named zone, where the summary takes an offset. */
    fun reportConversationsQuery(f: ReportFilters, o: ReportListFilters, zone: String): String {
        val items = arrayListOf("from=${q(f.from)}", "to=${q(f.to)}")
        if (zone.isNotEmpty()) items.add("tz=${q(zone)}")
        f.channel?.takeIf { it.isNotEmpty() }?.let { items.add("channel=${q(it)}") }
        o.status?.takeIf { it.isNotEmpty() }?.let { items.add("status=${q(it)}") }
        o.mode?.takeIf { it.isNotEmpty() }?.let { items.add("mode=${q(it)}") }
        f.assigneeId?.takeIf { it.isNotEmpty() }?.let { items.add("assignee_id=${q(it)}") }
        f.teamId?.takeIf { it.isNotEmpty() }?.let { items.add("team_id=${q(it)}") }
        o.search.trim().takeIf { it.isNotEmpty() }?.let { items.add("q=${q(it)}") }
        items.add("limit=${o.limit.coerceIn(1, 200)}")
        items.add("offset=${o.offset.coerceAtLeast(0)}")
        return "?" + items.joinToString("&")
    }

    suspend fun report(server: String, session: Session, f: ReportFilters): PortalReport =
        ApiClient.request(server, portal(session, "/reports" + reportQuery(f)), PortalReport.serializer(), token = session.token)

    /** The conversations that started in the range, one row each. */
    suspend fun reportConversations(server: String, session: Session, f: ReportFilters, o: ReportListFilters, zone: String = java.time.ZoneId.systemDefault().id): ReportConversationPage =
        ApiClient.request(server, portal(session, "/reports/conversations" + reportConversationsQuery(f, o, zone)), ReportConversationPage.serializer(), token = session.token)

    suspend fun channels(server: String, session: Session): List<PortalChannel> =
        ApiClient.request(server, portal(session, "/channels"), ListSerializer(PortalChannel.serializer()), token = session.token)

    suspend fun templates(server: String, session: Session): List<Template> =
        ApiClient.request(server, portal(session, "/templates"), ListSerializer(Template.serializer()), token = session.token)

    /** Submits a template for review. */
    suspend fun createTemplate(server: String, session: Session, template: TemplateCreate): Template =
        ApiClient.request(server, portal(session, "/templates"), Template.serializer(), "POST", ApiClient.encode(template), session.token)

    /** Stores the sample file a media header is reviewed with and returns its handle. */
    suspend fun uploadTemplateSample(server: String, session: Session, file: OutgoingFile): String =
        ApiClient.upload(server, portal(session, "/templates/samples"), session.token, file, "", TemplateSampleOut.serializer()).handle

    suspend fun deleteTemplate(server: String, session: Session, name: String) =
        ApiClient.requestVoid(server, portal(session, "/templates/${enc(name)}"), "DELETE", token = session.token)

    suspend fun cannedReplies(server: String, session: Session): List<CannedReply> =
        ApiClient.request(server, portal(session, "/canned-responses"), ListSerializer(CannedReply.serializer()), token = session.token)

    suspend fun createCannedReply(server: String, session: Session, reply: CannedReplyCreate): CannedReply =
        ApiClient.request(server, portal(session, "/canned-responses"), CannedReply.serializer(), "POST", ApiClient.encode(reply), session.token)

    suspend fun updateCannedReply(server: String, session: Session, id: String, reply: CannedReplyUpdate): CannedReply =
        ApiClient.request(server, portal(session, "/canned-responses/${enc(id)}"), CannedReply.serializer(), "PATCH", ApiClient.encode(reply), session.token)

    suspend fun deleteCannedReply(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/canned-responses/${enc(id)}"), "DELETE", token = session.token)

    suspend fun tags(server: String, session: Session): List<ContactTag> =
        ApiClient.request(server, portal(session, "/tags"), ListSerializer(ContactTag.serializer()), token = session.token)

    suspend fun createTag(server: String, session: Session, tag: ContactTagCreate): ContactTag =
        ApiClient.request(server, portal(session, "/tags"), ContactTag.serializer(), "POST", ApiClient.encode(tag), session.token)

    suspend fun updateTag(server: String, session: Session, id: String, tag: ContactTagUpdate): ContactTag =
        ApiClient.request(server, portal(session, "/tags/${enc(id)}"), ContactTag.serializer(), "PATCH", ApiClient.encode(tag), session.token)

    suspend fun deleteTag(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/tags/${enc(id)}"), "DELETE", token = session.token)

    /** Replace the contact's tags with the given set. */
    suspend fun setContactTags(server: String, session: Session, id: String, tagIds: List<String>): Contact =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}/tags"), Contact.serializer(), "PUT", ApiClient.encode(ContactTagsSet(tagIds)), session.token)

    suspend fun createContact(server: String, session: Session, contact: ContactCreate): Contact =
        ApiClient.request(server, portal(session, "/contacts"), Contact.serializer(), "POST", ApiClient.encode(contact), session.token)

    suspend fun updateContact(server: String, session: Session, id: String, contact: ContactUpdate): Contact =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}"), Contact.serializer(), "PATCH", contact.toJson(), session.token)

    /** Folds the contact into `primaryId` and returns the one that stays. */
    suspend fun mergeContact(server: String, session: Session, id: String, primaryId: String): Contact =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}/merge"), Contact.serializer(), "POST", ApiClient.encode(MergeBody(primaryId)), session.token)

    /** Removes the contact and every conversation with them. Final. */
    suspend fun deleteContact(server: String, session: Session, id: String) =
        ApiClient.requestVoid(server, portal(session, "/contacts/${enc(id)}"), "DELETE", token = session.token)

    /** Every field a contact of this client has, the built-in ones included. */
    suspend fun contactFields(server: String, session: Session): List<ContactField> =
        ApiClient.request(server, portal(session, "/contact-fields"), ListSerializer(ContactField.serializer()), token = session.token)

    /** Whether the contact can also be blocked on WhatsApp itself right now. */
    suspend fun contactBlockOptions(server: String, session: Session, id: String): ContactBlockOptions =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}/block"), ContactBlockOptions.serializer(), token = session.token)

    @Serializable private data class BlockBody(val blocked: Boolean, val hard: Boolean)

    /** Blocks or unblocks a contact. `hard` is only read when blocking; unblocking lifts both kinds. */
    suspend fun setContactBlocked(server: String, session: Session, id: String, blocked: Boolean, hard: Boolean = false): Contact =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}/block"), Contact.serializer(), "POST", ApiClient.encode(BlockBody(blocked, hard)), session.token)

    /** Reaching out first: the message opens a case assigned to the sender. */
    suspend fun startConversation(server: String, session: Session, contactId: String, start: ConversationStart): ConversationDetail =
        ApiClient.request(server, portal(session, "/contacts/${enc(contactId)}/conversations"), ConversationDetail.serializer(), "POST", ApiClient.encode(start), session.token)

    fun contactsQuery(search: String?, tag: String?, limit: Int, offset: Int): String {
        val items = ArrayList<String>()
        search?.trim()?.takeIf { it.isNotEmpty() }?.let { items.add("search=${q(it)}") }
        tag?.takeIf { it.isNotEmpty() }?.let { items.add("tag=${q(it)}") }
        items.add("limit=${limit.coerceIn(1, 200)}")
        items.add("offset=${offset.coerceAtLeast(0)}")
        return "?" + items.joinToString("&")
    }

    suspend fun contacts(server: String, session: Session, search: String?, limit: Int, offset: Int, tag: String? = null): List<Contact> =
        ApiClient.request(server, portal(session, "/contacts" + contactsQuery(search, tag, limit, offset)), ListSerializer(Contact.serializer()), token = session.token)

    suspend fun contact(server: String, session: Session, id: String): Contact =
        ApiClient.request(server, portal(session, "/contacts/${enc(id)}"), Contact.serializer(), token = session.token)

    /** A contact's cases, newest first; `since` and `until` are days, both included, by when the case started. */
    suspend fun contactConversations(server: String, session: Session, id: String, since: String? = null, until: String? = null): List<Conversation> {
        val items = listOfNotNull(since?.takeIf { it.isNotEmpty() }?.let { "since=${q(it)}" }, until?.takeIf { it.isNotEmpty() }?.let { "until=${q(it)}" })
        val query = if (items.isEmpty()) "" else "?" + items.joinToString("&")
        return ApiClient.request(server, portal(session, "/contacts/${enc(id)}/conversations$query"), ListSerializer(Conversation.serializer()), token = session.token)
    }

    /** Tell the server where to reach this install. */
    suspend fun registerDevice(server: String, session: Session, device: DeviceRegistration): DeviceOut =
        ApiClient.request(server, "/mobile/devices", DeviceOut.serializer(), "POST", ApiClient.encode(device), session.token)

    /** Stop notifying this install, on sign-out. */
    suspend fun forgetDevice(server: String, session: Session, token: String) =
        ApiClient.requestVoid(server, "/mobile/devices/${enc(token)}", "DELETE", token = session.token)

    fun assetUrl(server: String, path: String?): String? {
        if (path.isNullOrEmpty()) return null
        return if (path.startsWith("http")) path else "$server$path"
    }
}
