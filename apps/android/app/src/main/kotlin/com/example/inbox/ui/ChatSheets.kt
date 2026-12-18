package com.example.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.inbox.api.ApiException
import com.example.inbox.api.ConversationSummary
import com.example.inbox.localization.AppLocale
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.api.Contact
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationDetail
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.Message
import com.example.inbox.api.PortalApi
import com.example.inbox.api.Session
import com.example.inbox.localization.ChatStrings
import com.example.inbox.localization.ContactsStrings
import com.example.inbox.localization.Strings
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.DialCodes
import com.example.inbox.rules.InboxRules
import com.example.inbox.rules.When
import java.time.Instant
import kotlinx.coroutines.launch

/** What a thread can raise over itself; one is up at a time. */
enum class ThreadSheet { DETAILS, ASSIGNEE, TEAM, MEDIA, CANNED, SUMMARY }

/**
 * The thread's details and the lists it opens: who has the conversation, its
 * team, what was shared in it and the saved replies. One sheet whose content
 * changes, so going from the details to a list and back never closes it.
 */
@Composable
fun ThreadSheetView(
    which: ThreadSheet, store: ChatStore, server: String, session: Session, who: String,
    templatesAllowed: Boolean, canBlock: Boolean,
    onSheet: (ThreadSheet?) -> Unit, onInsertReply: (String) -> Unit, onTemplate: () -> Unit, onBlock: () -> Unit, onOpen: (Conversation) -> Unit,
) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val scope = rememberCoroutineScope()
    val detail = store.detail
    val resolved = detail.status == ConversationStatus.RESOLVED
    val title = when (which) {
        ThreadSheet.DETAILS -> c.details; ThreadSheet.ASSIGNEE -> c.assignee; ThreadSheet.TEAM -> c.team
        ThreadSheet.MEDIA -> c.shared; ThreadSheet.CANNED -> c.canned; ThreadSheet.SUMMARY -> c.summaryTitle
    }
    // The shared files and the summary do not wait on the thread's context, so its spinner and failure are not theirs.
    val usesContext = which != ThreadSheet.MEDIA && which != ThreadSheet.SUMMARY
    fun reload() { scope.launch { if (which == ThreadSheet.CANNED) store.loadCanned(server, session) else store.loadContext(server, session) } }

    SheetScaffold(title, c.close, closeEnabled = !store.busy, onClose = { onSheet(null) }) {
        if (store.contextLoading && usesContext) {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(22.dp)) }
        }
        when (which) {
            ThreadSheet.DETAILS -> {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Avatar(who, 70.dp, 24.dp, 26)
                    Text(who, color = palette.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(listOfNotNull(Conversations.channelLabel(detail.channel), detail.accountLabel?.takeIf { it.isNotEmpty() }, if (resolved) c.resolved else c.open).joinToString(" · "), color = palette.muted, textAlign = TextAlign.Center)
                    Conversations.acquisitionKind(detail.acquisition)?.let { kind ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Campaign, null, tint = palette.muted, modifier = Modifier.size(16.dp))
                            Text(listOfNotNull(if (kind == "post") c.fromPost else c.fromAd, Conversations.acquisitionDetail(detail.acquisition)).joinToString(" · "), color = palette.muted, fontSize = 13.sp, maxLines = 2, textAlign = TextAlign.Center)
                        }
                    }
                    store.contact?.let { BlockedBadge(it) }
                }
                val changeable = !resolved && !store.busy && !store.contextLoading
                SheetRow(Icons.Default.Person, c.assignee, subtitle = detail.assigneeName ?: if (detail.mode == ConversationMode.AI) c.agent else c.unassigned, enabled = changeable) { onSheet(ThreadSheet.ASSIGNEE) }
                SheetRow(Icons.Default.Groups, c.team, subtitle = detail.teamName ?: c.noTeam, enabled = changeable) { onSheet(ThreadSheet.TEAM) }
                SheetRow(Icons.Default.PhotoLibrary, c.shared) { onSheet(ThreadSheet.MEDIA) }
                SheetRow(Icons.Default.Summarize, c.summarize) { onSheet(ThreadSheet.SUMMARY) }
                if (templatesAllowed) SheetRow(Icons.Default.Description, c.sendTemplate, enabled = !store.busy, onClick = onTemplate)
                val contact = store.contact
                // Blocking is offered on the contact the server returned, so one already blocked never shows it.
                if (canBlock && contact?.isBlocked == false) SheetRow(Icons.Default.Block, c.blockContact, danger = true, enabled = !store.busy, onClick = onBlock)
                if (contact != null) LinkedContact(contact, store, server, session, who, onOpen = { onSheet(null); onOpen(it) })
                else store.contactPhone(detail)?.let { PhoneLine(it, Modifier.padding(vertical = 8.dp)) }
            }
            ThreadSheet.ASSIGNEE -> store.members.forEach { member ->
                val name = member.name.ifEmpty { member.email } + if (member.id == session.userId) " (${c.me})" else ""
                ChoiceRow(name, member.email, selected = detail.assigneeId == member.id, enabled = !store.busy) {
                    scope.launch { if (store.mutate { PortalApi.assign(server, session, detail.id, member.id) }) onSheet(ThreadSheet.DETAILS) }
                }
            }
            ThreadSheet.TEAM -> {
                ChoiceRow(c.noTeam, selected = detail.teamId == null, enabled = !store.busy) {
                    scope.launch { if (store.mutate { PortalApi.setTeam(server, session, detail.id, null) }) onSheet(ThreadSheet.DETAILS) }
                }
                store.teams.forEach { team ->
                    ChoiceRow(team.name, team.description, selected = detail.teamId == team.id, enabled = !store.busy) {
                        scope.launch { if (store.mutate { PortalApi.setTeam(server, session, detail.id, team.id) }) onSheet(ThreadSheet.DETAILS) }
                    }
                }
            }
            ThreadSheet.MEDIA -> {
                val withFiles = detail.messages.filter { it.attachments.isNotEmpty() }
                if (withFiles.isEmpty()) Text(c.noMedia, color = palette.muted, modifier = Modifier.padding(16.dp))
                withFiles.forEach { message ->
                    message.attachments.forEach { attachment ->
                        Card {
                            AttachmentView(attachment, server, session, detail.id, outgoing = false)
                            Text("${When.shortDate(message.createdAt)} · ${When.time(message.createdAt)}", color = palette.muted, fontSize = 11.sp)
                        }
                    }
                }
            }
            ThreadSheet.CANNED -> {
                FormTextField(store.cannedQuery, { store.cannedQuery = it }, placeholder = c.searchReplies)
                val query = store.cannedQuery.trim().lowercase()
                store.canned.filter { query.isEmpty() || "${it.shortcut} ${it.content}".lowercase().contains(query) }.forEach { item ->
                    SheetRow(null, "/${item.shortcut}", subtitle = item.content) {
                        onInsertReply(InboxRules.interpolate(item.content, InboxRules.CannedVariables(
                            contactName = detail.contactName?.takeIf { it.isNotEmpty() } ?: detail.title,
                            contactPhone = store.contactPhone(detail) ?: "",
                            contactEmail = store.contact?.email ?: detail.contactEmail ?: "",
                            agentName = session.userName,
                        )))
                    }
                }
                if (!store.contextLoading && store.canned.isEmpty() && store.contextError == null) Text(c.noCanned, color = palette.muted, modifier = Modifier.padding(12.dp))
            }
            ThreadSheet.SUMMARY -> SummaryContent(detail.id, server, session) { store.onExpired?.invoke() }
        }
        if (usesContext) store.contextError?.let { ErrorNotice(it, c.retry) { reload() } }
        if (!store.busy && (which == ThreadSheet.TEAM || which == ThreadSheet.ASSIGNEE)) store.error?.let { Text(it, color = palette.danger, modifier = Modifier.padding(10.dp)) }
    }
}

/**
 * The conversation's summary, for the team only.
 *
 * Reading the stored one is free. Writing one is a model call, so it happens
 * only when the person asked for it: by opening this from "Summarize" when
 * nothing is stored yet, or by tapping Update on one that new messages have
 * overtaken. A stored summary is shown as it is, never rewritten on its own.
 */
@Composable
private fun ColumnScope.SummaryContent(conversationId: String, server: String, session: Session, onExpired: () -> Unit) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<ConversationSummary?>(null) }
    var reading by remember { mutableStateOf(true) }
    var writing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun report(failure: Exception) {
        if (failure is ApiException && failure.isUnauthorized) onExpired()
        error = (failure as? ApiException)?.message ?: c.summaryFailed
    }
    suspend fun write() {
        if (writing) return
        writing = true
        error = null
        try {
            data = PortalApi.summarize(server, session, conversationId, AppLocale.languageCode)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            report(failure)
        } finally {
            writing = false
        }
    }
    suspend fun read() {
        reading = true
        error = null
        try {
            val stored = PortalApi.conversationSummary(server, session, conversationId)
            data = stored
            reading = false
            // Nothing stored yet: opening this was the request to write one.
            if (stored.summary.isNullOrEmpty()) write()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            report(failure)
        } finally {
            reading = false
        }
    }
    LaunchedEffect(conversationId) { read() }

    val lines = InboxRules.summaryLines(data?.summary)
    if (reading || writing) Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        if (writing) Text(c.summaryWriting, color = palette.muted)
    }
    error?.let { ErrorNotice(it, c.retry) { scope.launch { if (data == null) read() else write() } } }
    if (!writing && lines.isNotEmpty()) {
        val current = data
        current?.summaryAt?.let { at ->
            val counted = c.summaryMeta.replace("{count}", current.messageCount.toString()).replace("{when}", "${When.shortDate(at)} ${When.time(at)}")
            Text(listOfNotNull(current.summaryBy?.takeIf { it.isNotEmpty() }, counted).joinToString(" · "), color = palette.muted, fontSize = 12.sp)
        }
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", color = accent.color)
                        Text(line, color = palette.ink, fontSize = 15.sp)
                    }
                }
            }
        }
        if (current?.stale == true) {
            Text(c.summaryStale, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            SheetRow(Icons.Default.Refresh, c.summaryUpdate) { scope.launch { write() } }
        }
        Text(c.summaryPrivate, color = palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
    }
}

/** The contact's number as the sheet reads it, with a way to copy it in international form. */
@Composable
private fun PhoneLine(phone: String, modifier: Modifier = Modifier) {
    val cs = ContactsStrings.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("${ChatStrings.current.phone}: ${DialCodes.format(phone)}", color = LocalAccent.current.palette.muted)
        CopyButton(DialCodes.international(phone), cs.copyPhone, cs.copied)
    }
}

/** The linked contact inside the details: its name, email and notes, and the other cases it has had. */
@Composable
private fun ColumnScope.LinkedContact(contact: Contact, store: ChatStore, server: String, session: Session, who: String, onOpen: (Conversation) -> Unit) {
    val c = ChatStrings.current
    val palette = LocalAccent.current.palette
    val scope = rememberCoroutineScope()
    val saved = contact.attributes ?: emptyMap()
    val dirty = store.contactName != contact.name || store.contactEmail != (contact.email ?: "") || store.contactNotes != contact.notes ||
        store.fields.any { (store.contactAttributes[it.key] ?: "").trim() != (saved[it.key] ?: "") }
    SectionTitle(c.contact, Modifier.padding(top = 14.dp))
    store.contactPhone(store.detail)?.let { PhoneLine(it) }
    FieldLabel(c.name)
    FormTextField(store.contactName, { store.contactName = it }, enabled = !store.busy)
    Row(verticalAlignment = Alignment.CenterVertically) {
        FieldLabel(c.email, Modifier.weight(1f))
        // The stored address, not what is being typed below.
        contact.email?.trim()?.takeIf { it.isNotEmpty() }?.let { CopyButton(it, ContactsStrings.current.copyEmail, ContactsStrings.current.copied) }
    }
    FormTextField(store.contactEmail, { store.contactEmail = it }, enabled = !store.busy, keyboard = KeyboardType.Email)
    store.fields.forEach { field ->
        FieldLabel(field.label.ifEmpty { field.key })
        FormTextField(store.contactAttributes[field.key] ?: "", { store.contactAttributes = store.contactAttributes + (field.key to it) }, enabled = !store.busy, keyboard = fieldKeyboard(field.kind))
    }
    FieldLabel(c.notes)
    FormTextField(store.contactNotes, { store.contactNotes = it }, multiline = true, enabled = !store.busy)
    Text(c.notesHint, color = palette.muted, fontSize = 12.sp)
    if (dirty) PrimaryButton(c.save, busy = store.busy) {
        // The thread carries the contact's name, so it is read again once the contact is saved.
        scope.launch { if (store.saveContact(server, session)) store.load(server, session, manual = true) }
    }
    SectionTitle(c.history, Modifier.padding(top = 14.dp))
    if (store.history.isEmpty()) Text(c.noHistory, color = palette.muted, fontSize = 13.sp)
    store.history.forEach { item ->
        val closed = item.status == ConversationStatus.RESOLVED
        val preview = if (item.preview.isEmpty()) "" else " · ${item.preview.take(90)}"
        SheetRow(
            if (closed) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.Chat, item.title.ifEmpty { who },
            subtitle = "${if (closed) c.resolved else c.open} · ${When.shortDate(item.createdAt)}$preview",
        ) { onOpen(item) }
    }
}

/** What can be done with one message: answer it quoting it, or react to it. */
@Composable
fun MessageActionsSheet(message: Message, detail: ConversationDetail, busy: Boolean, now: Instant, onClose: () -> Unit, onQuote: () -> Unit, onReact: (String) -> Unit) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    SheetScaffold(c.actions, c.close, onClose = onClose) {
        Text(message.content.ifEmpty { Strings.current.attachment.generic }, color = palette.muted, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 8.dp))
        if (InboxRules.canQuote(detail, message, now)) SheetRow(Icons.AutoMirrored.Filled.Reply, c.quote, onClick = onQuote)
        if (InboxRules.canReact(detail, message)) {
            FieldLabel(c.react)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                REACTIONS.forEach { emoji ->
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (message.reaction == emoji) accent.tint() else palette.canvas)
                            .clickable(enabled = !busy) { onReact(emoji) }.padding(vertical = 10.dp).semantics { contentDescription = "${c.react} $emoji" },
                        contentAlignment = Alignment.Center,
                    ) { Text(emoji, fontSize = 24.sp) }
                }
            }
            // An empty emoji is how the server is asked to take the reaction back.
            if (!message.reaction.isNullOrEmpty()) SheetRow(null, c.removeReaction, enabled = !busy) { onReact("") }
        }
    }
}

private val REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
