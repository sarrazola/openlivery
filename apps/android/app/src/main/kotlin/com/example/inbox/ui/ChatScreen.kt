package com.example.inbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.foundation.border
import com.example.inbox.api.PhoneCall
import com.example.inbox.api.MessageButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.AppModel
import com.example.inbox.api.ApiException
import com.example.inbox.api.CannedReply
import com.example.inbox.api.Contact
import com.example.inbox.api.ContactField
import com.example.inbox.api.ContactUpdate
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationDetail
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.ConversationSummary
import com.example.inbox.api.Message
import com.example.inbox.api.PortalApi
import com.example.inbox.api.PortalMember
import com.example.inbox.api.Session
import com.example.inbox.api.Team
import com.example.inbox.localization.ChatStrings
import com.example.inbox.localization.Strings
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.InboxRules
import com.example.inbox.rules.When
import com.example.inbox.storage.ComposerDrafts
import com.example.inbox.storage.DeviceCache
import com.example.inbox.storage.ThreadCache
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatStore(conversation: Conversation) {
    var detail by mutableStateOf(ConversationDetail.opening(conversation))
    var loaded by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    /** The message the next text reply answers. */
    var quote by mutableStateOf<Message?>(null)
    var hasNewMessages by mutableStateOf(false)
    var nearBottom = true
    /** True until the thread has made its first jump to the latest message. */
    var initialScrollPending = true
    var foreground = true
    var members by mutableStateOf<List<PortalMember>>(emptyList())
    var teams by mutableStateOf<List<Team>>(emptyList())
    var contact by mutableStateOf<Contact?>(null)
    var contactName by mutableStateOf("")
    var contactEmail by mutableStateOf("")
    var contactNotes by mutableStateOf("")
    /** The client's custom fields and what the editor holds for each. */
    var fields by mutableStateOf<List<ContactField>>(emptyList())
    var contactAttributes by mutableStateOf<Map<String, String>>(emptyMap())
    var history by mutableStateOf<List<Conversation>>(emptyList())
    var canned by mutableStateOf<List<CannedReply>>(emptyList())
    var cannedQuery by mutableStateOf("")
    var contextLoading by mutableStateOf(false)
    var contextError by mutableStateOf<String?>(null)
    // The summary and its request live here and not in the sheet: writing one runs the model,
    // so a sheet closed and opened again must find the write under way, not start another.
    var summary by mutableStateOf<ConversationSummary?>(null)
        private set
    var summaryReading by mutableStateOf(false)
        private set
    var summaryWriting by mutableStateOf(false)
        private set
    var summaryError by mutableStateOf<String?>(null)
        private set
    /** The screen's scope, which outlives any sheet raised over the thread. */
    var scope: CoroutineScope? = null
    var onExpired: (() -> Unit)? = null

    private var errorSource: String? = null
    private var loading = false
    private var mutating = false
    private var revision = 0
    private var lastMessageId: String? = null
    private var readSignature: String? = null
    /** What the copy on the phone holds, so a poll that brings nothing new writes nothing. */
    private var cached: ConversationDetail? = null
    /** Set once the conversation is deleted, so no poll asks for what is gone. */
    private var removed = false

    fun contactPhone(detail: ConversationDetail): String? =
        contact?.phone ?: if (InboxRules.isWhatsApp(detail.channel)) Conversations.phone(detail.externalChatId) else null

    private fun report(error: Exception, source: String = "action") {
        if (error is ApiException && error.isUnauthorized) onExpired?.invoke()
        errorSource = source
        this.error = (error as? ApiException)?.message ?: ChatStrings.current.updateFailed
    }

    private fun apply(next: ConversationDetail) {
        val nextId = next.messages.lastOrNull()?.id
        if (lastMessageId != null && nextId != lastMessageId && !nearBottom) hasNewMessages = true
        lastMessageId = nextId
        detail = next
        if (next != cached) {
            cached = next
            DeviceCache.write { ThreadCache.save(next) }
        }
    }

    suspend fun start(server: String, session: Session) {
        // The cached copy opens the thread at once; the server's answer replaces it.
        if (!loaded) {
            val copy = withContext(Dispatchers.IO) { ThreadCache.load(detail.id) }
            if (copy != null && !loaded) {
                cached = copy
                detail = copy
                lastMessageId = copy.messages.lastOrNull()?.id
                loaded = true
            }
        }
        load(server, session)
        while (true) {
            delay(5_000)
            if (foreground) load(server, session)
        }
    }

    suspend fun load(server: String, session: Session, manual: Boolean = false) {
        if (removed || loading || mutating || (!foreground && !manual)) return
        loading = true
        val generation = revision
        try {
            val next = PortalApi.conversation(server, session, detail.id)
            if (generation != revision) return
            apply(next)
            loaded = true
            if (manual || errorSource == "load") { error = null; errorSource = null }
            // Reading activity alone must not generate another write every poll.
            val signature = "${next.id}:${next.lastInboundAt ?: next.createdAt}"
            if (readSignature != signature) {
                PortalApi.markRead(server, session, next.id)
                readSignature = signature
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // The app closes its own gate while the session is checked; the next tick asks again.
            if ((error as? ApiException)?.isGated != true) report(error, "load")
        } finally {
            loading = false
        }
    }

    suspend fun mutate(action: suspend () -> ConversationDetail): Boolean {
        if (mutating) return false
        mutating = true
        revision += 1
        busy = true
        error = null
        return try {
            apply(action())
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            report(error)
            false
        } finally {
            mutating = false
            busy = false
        }
    }

    /** Final: the conversation, the copy kept on this phone and what was typed for it all go. */
    suspend fun delete(server: String, session: Session): Boolean {
        if (mutating) return false
        mutating = true
        revision += 1
        busy = true
        error = null
        return try {
            val id = detail.id
            PortalApi.deleteConversation(server, session, id)
            removed = true
            DeviceCache.write { ThreadCache.remove(listOf(id)) }
            ComposerDrafts.removeConversations(listOf(id))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            report(error)
            false
        } finally {
            mutating = false
            busy = false
        }
    }

    private fun adopt(saved: Contact) {
        contact = saved
        contactName = saved.name
        contactEmail = saved.email ?: ""
        contactNotes = saved.notes
        contactAttributes = saved.attributes ?: emptyMap()
    }

    private fun contextFailure(error: Exception, fallback: String): String {
        if (error is ApiException && error.isUnauthorized) onExpired?.invoke()
        return (error as? ApiException)?.message ?: fallback
    }

    /** What the details sheet shows beside the thread: who can take it, the teams, and its contact. */
    suspend fun loadContext(server: String, session: Session) {
        contextLoading = true
        contextError = null
        var failure: Exception? = null
        // Each part is asked for on its own, so one refusal does not empty the rest of the sheet.
        suspend fun <T> attempt(request: suspend () -> T): T? = try {
            request()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failure = error
            null
        }
        try {
            attempt { PortalApi.members(server, session) }?.let { members = it }
            attempt { PortalApi.teams(server, session) }?.let { teams = it }
            detail.contactId?.let { contactId ->
                attempt { PortalApi.contact(server, session, contactId) }?.let { adopt(it) }
                attempt { PortalApi.contactConversations(server, session, contactId) }?.let { rows -> history = rows.filter { it.id != detail.id } }
                // Without the definitions the editor only loses its custom fields, so a refusal here is not the sheet's failure.
                runCatching { PortalApi.contactFields(server, session) }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { rows -> fields = rows.filter { !it.builtin } }
            }
            failure?.let { contextError = contextFailure(it, ChatStrings.current.loadFailed) }
        } finally {
            contextLoading = false
        }
    }

    /** Opening the summary reads the stored one, which is free, and writes one only when nothing is stored yet. */
    fun openSummary(server: String, session: Session, language: String) {
        val scope = scope ?: return
        if (summaryReading || summaryWriting) return
        summaryReading = true
        summaryError = null
        scope.launch {
            try {
                val stored = PortalApi.conversationSummary(server, session, detail.id)
                summary = stored
                summaryReading = false
                if (stored.summary.isNullOrEmpty()) writeSummary(server, session, language)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                summaryError = contextFailure(error, ChatStrings.current.summaryFailed)
            } finally {
                summaryReading = false
            }
        }
    }

    /** Asked for by the person: the summary is written again over the one new messages have overtaken. */
    fun updateSummary(server: String, session: Session, language: String) {
        val scope = scope ?: return
        if (summaryReading || summaryWriting) return
        scope.launch { writeSummary(server, session, language) }
    }

    private suspend fun writeSummary(server: String, session: Session, language: String) {
        if (summaryWriting) return
        summaryWriting = true
        summaryError = null
        try {
            summary = PortalApi.summarize(server, session, detail.id, language)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            summaryError = contextFailure(error, ChatStrings.current.summaryFailed)
        } finally {
            summaryWriting = false
        }
    }

    suspend fun loadCanned(server: String, session: Session) {
        cannedQuery = ""
        contextLoading = true
        contextError = null
        try {
            canned = PortalApi.cannedReplies(server, session)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            contextError = contextFailure(error, ChatStrings.current.loadFailed)
        } finally {
            contextLoading = false
        }
    }

    suspend fun saveContact(server: String, session: Session): Boolean {
        val current = contact ?: return false
        if (mutating) return false
        mutating = true
        busy = true
        contextError = null
        return try {
            val email = contactEmail.trim()
            adopt(PortalApi.updateContact(server, session, current.id, ContactUpdate(
                name = contactName.trim(), email = email.ifEmpty { null }, clearEmail = email.isEmpty(), notes = contactNotes,
                attributes = ContactField.payload(fields, contactAttributes, current.attributes ?: emptyMap()),
            )))
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            contextError = contextFailure(error, ChatStrings.current.updateFailed)
            false
        } finally {
            mutating = false
            busy = false
        }
    }
}

/** The portal's case lifecycle and permissions, presented as a native thread. */
@Composable
fun ChatScreen(model: AppModel, conversation: Conversation, foreground: Boolean) {
    val c = ChatStrings.current
    val s = Strings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val scope = rememberCoroutineScope()
    val store = remember(conversation.id) { ChatStore(conversation) }
    store.scope = scope
    var now by remember { mutableStateOf(Instant.now()) }
    val draftKey = ComposerDrafts.key(server, session, conversation.id)
    var draft by remember(draftKey) { mutableStateOf(ComposerDrafts.get(draftKey)?.text ?: "") }
    var staged by remember(draftKey) { mutableStateOf(ComposerDrafts.get(draftKey)?.file) }
    var confirmResolve by remember { mutableStateOf(false) }
    var sheet by remember(conversation.id) { mutableStateOf<ThreadSheet?>(null) }
    var messageAction by remember(conversation.id) { mutableStateOf<Message?>(null) }
    var templateOpen by remember(conversation.id) { mutableStateOf(false) }
    var blocking by remember(conversation.id) { mutableStateOf(false) }
    var deleting by remember(conversation.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val detail = store.detail
    val who = Conversations.name(detail)
    val resolved = detail.status == ConversationStatus.RESOLVED
    val archived = detail.archivedAt != null
    val replyAllowed = store.loaded && InboxRules.canReply(detail, now)
    val windowClosed = InboxRules.isReplyWindowClosed(detail, now)
    val capabilities = InboxRules.capabilities(detail)
    val social = InboxRules.isSocialChannel(detail.channel)
    val templatesAllowed = detail.channel == "whatsapp_cloud" && capabilities.templates != false && detail.mode == ConversationMode.HUMAN && !resolved
    fun openDetails() { sheet = ThreadSheet.DETAILS; scope.launch { store.loadContext(server, session) } }
    // What is typed is kept as it changes, so it is there when the thread is opened again.
    fun keepDraft(text: String) { draft = text; ComposerDrafts.set(draftKey, text, staged) }

    BackHandler { model.back() }
    LaunchedEffect(conversation.id) { store.onExpired = { model.expireSession() }; store.start(server, session) }
    LaunchedEffect(foreground) { store.foreground = foreground; if (foreground) { now = Instant.now(); store.load(server, session) } }
    OnReconnect { store.load(server, session, manual = true) }
    // A resolved case is read-only and the contact's next message opens another, so what was typed for it has nowhere to go.
    LaunchedEffect(resolved, store.loaded) {
        if (store.loaded && resolved && ComposerDrafts.get(draftKey) != null) { staged = null; keepDraft("") }
    }
    LaunchedEffect(Unit) { while (true) { delay(5_000); now = Instant.now() } }
    // Whether the latest message is on screen, read from the list itself: a
    // person reading further up is not pulled down when a new one arrives.
    val atBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last == null || last.index >= info.totalItemsCount - 1
        }
    }
    LaunchedEffect(atBottom) {
        if (store.initialScrollPending) return@LaunchedEffect
        store.nearBottom = atBottom
        if (atBottom) store.hasNewMessages = false
    }
    LaunchedEffect(detail.messages.lastOrNull()?.id, store.loaded) {
        if (store.loaded && detail.messages.isNotEmpty() && (store.initialScrollPending || store.nearBottom)) {
            listState.scrollToItem(detail.messages.size - 1)
            store.initialScrollPending = false
            store.nearBottom = true
        }
    }

    Column(Modifier.fillMaxSize().background(palette.canvas).statusBarsPadding().imePadding().navigationBarsPadding()) {
        // Header
        Column(Modifier.fillMaxWidth().background(palette.surface)) {
            Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.chat.back, tint = accent.color, modifier = Modifier.size(44.dp).clickable { model.back() }.padding(10.dp))
                Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = c.details) { openDetails() }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(who, 40.dp, 14.dp, 18)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(who, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(Conversations.channelName(detail.channel), detail.accountLabel?.takeIf { it.isNotEmpty() }, detail.assigneeName ?: if (detail.mode == ConversationMode.AI) s.inbox.aiHandling else null).joinToString(" · "),
                            color = palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Icon(Icons.Default.MoreVert, contentDescription = c.details, tint = palette.muted, modifier = Modifier.size(44.dp).clickable { openDetails() }.padding(10.dp))
            }
            // The case's state and what can be done with it sit under the name, which stays wide enough to read.
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val badge = if (archived) palette.muted else if (resolved) Theme.resolvedGreen else accent.color
                Text(
                    if (archived) s.archive.badge else if (resolved) c.resolved else c.open, color = badge, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(badge.copy(alpha = 0.10f)).padding(horizontal = 8.dp, vertical = 5.dp),
                )
                // Where the case came from; the details sheet names the ad.
                Conversations.acquisitionKind(detail.acquisition)?.let { kind ->
                    Icon(
                        Icons.Default.Campaign, contentDescription = if (kind == "post") c.fromPost else c.fromAd, tint = palette.muted,
                        modifier = Modifier.padding(start = 6.dp).size(26.dp).clip(RoundedCornerShape(8.dp)).background(palette.canvas).clickable { openDetails() }.padding(5.dp),
                    )
                }
                detail.teamName?.let { Text(it, color = palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(start = 9.dp)) }
                Spacer(Modifier.weight(1f))
                if (!resolved) {
                    // Taking over lives in the footer while the assistant replies; the header only offers the way back.
                    if (detail.mode == ConversationMode.HUMAN) {
                        Text(
                            s.chat.handBack, color = accent.color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accent.tint()).clickable(enabled = store.loaded && !store.busy) {
                                scope.launch { store.mutate { PortalApi.setMode(server, session, detail.id, ConversationMode.AI) } }
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        c.resolve, color = palette.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clickable(enabled = store.loaded && !store.busy) { confirmResolve = true }.padding(6.dp),
                    )
                } else if (session.has("inbox.delete")) {
                    // An archived or restored thread belongs to another list, so the thread is left once it moves.
                    fun setArchived(value: Boolean) { scope.launch { if (store.mutate { PortalApi.setArchived(server, session, detail.id, value) }) model.back() } }
                    Text(
                        if (archived) s.archive.restore else s.archive.archive, color = accent.color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accent.tint()).clickable(enabled = store.loaded && !store.busy) { setArchived(!archived) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    if (archived) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            s.archive.delete, color = palette.danger, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            modifier = Modifier.clickable(enabled = store.loaded && !store.busy) { store.error = null; deleting = true }.padding(6.dp),
                        )
                    }
                }
            }
        }
        Line()
        detail.phoneCall?.let { CallCard(it) }
        // Messages
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!store.loaded) {
                if (store.error != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.CloudOff, null, tint = palette.muted, modifier = Modifier.size(36.dp)) }
                else ChatSkeleton(s.inbox.loading)
            } else if (detail.messages.isEmpty()) {
                Centered(s.chat.empty)
            } else {
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    itemsIndexed(detail.messages, key = { _, m -> m.id }) { index, message ->
                        val previous = if (index > 0) detail.messages[index - 1] else null
                        if (previous == null || !When.sameDay(previous.createdAt, message.createdAt)) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                                Text(When.dayLabel(message.createdAt), color = palette.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(palette.surface).padding(horizontal = 12.dp, vertical = 5.dp))
                            }
                        }
                        MessageBubble(message, who, detail, server, session, now, store.busy) { messageAction = it }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
            if (store.hasNewMessages) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clip(RoundedCornerShape(50)).background(palette.surface).clickable {
                    store.hasNewMessages = false; scope.launch { listState.animateScrollToItem(detail.messages.size - 1) }
                }.padding(horizontal = 14.dp, vertical = 10.dp)) { Text(c.newMessages, color = accent.color, fontWeight = FontWeight.SemiBold) }
            }
        }
        store.error?.let { error ->
            Row(Modifier.fillMaxWidth().background(palette.surface).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(error, color = palette.danger, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(c.retry, color = accent.color, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { scope.launch { store.load(server, session, manual = true) } }.padding(8.dp))
            }
        }
        // Footer
        Column(Modifier.fillMaxWidth().background(palette.surface)) {
            Line()
            store.quote?.takeIf { replyAllowed }?.let { quote ->
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(accent.color))
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${c.quoting} ${quote.senderName ?: if (quote.isOutgoing) c.agent else who}", color = accent.color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(quote.content.ifEmpty { s.attachment.generic }, color = palette.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Default.Close, contentDescription = c.cancelQuote, tint = palette.muted, modifier = Modifier.size(44.dp).clickable { store.quote = null }.padding(12.dp))
                }
            }
            InboxRules.phonePause(detail)?.let { until ->
                Row(Modifier.fillMaxWidth().background(accent.tint(0.08f)).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.phonePaused.replace("{time}", When.time(until)), color = palette.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        c.keepHuman, color = accent.color, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = store.loaded && !store.busy) { scope.launch { store.mutate { PortalApi.setMode(server, session, detail.id, ConversationMode.HUMAN) } } }.padding(8.dp),
                    )
                }
            }
            when {
                resolved -> Text(if (archived) s.archive.locked else c.resolvedHint, color = palette.muted, fontSize = 13.sp, modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                // Nothing typed here reaches a call, so no composer is offered for one.
                InboxRules.isCall(detail.channel) -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.callNoReply, color = palette.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    // Taking over still matters on a call: it keeps the case open after the hang-up.
                    if (detail.mode == ConversationMode.AI) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            s.chat.takeOver, color = accent.onColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accent.color).clickable(enabled = store.loaded && !store.busy) {
                                scope.launch { store.mutate { PortalApi.setMode(server, session, detail.id, ConversationMode.HUMAN) } }
                            }.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
                detail.mode == ConversationMode.AI -> Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AutoAwesome, null, tint = palette.muted, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.inbox.aiHandling, color = palette.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(
                        s.chat.takeOver, color = accent.onColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(accent.color).clickable(enabled = store.loaded && !store.busy) {
                            scope.launch { store.mutate { PortalApi.setMode(server, session, detail.id, ConversationMode.HUMAN) } }
                        }.padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
                windowClosed -> Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (social) c.socialBlocked else c.windowClosed, color = palette.ink, fontWeight = FontWeight.SemiBold)
                    Text(if (social) c.socialHint(InboxRules.socialBlock(detail.replyBlockReason)) else c.windowHint, color = palette.muted, fontSize = 13.sp)
                    // A template is the one message WhatsApp Business lets through once the window has closed.
                    if (templatesAllowed) Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).background(accent.color).clickable(enabled = store.loaded && !store.busy) { templateOpen = true }.padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Default.Description, null, tint = accent.onColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(c.sendTemplate, color = accent.onColor, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                }
                else -> ComposerView(
                    channel = detail.channel, capabilities = capabilities, textAllowed = replyAllowed, busy = store.busy,
                    draft = draft, onDraft = { keepDraft(it) },
                    stagedFile = staged, onStagedFile = { staged = it; ComposerDrafts.set(draftKey, draft, it) },
                    onSavedReplies = { sheet = ThreadSheet.CANNED; scope.launch { store.loadCanned(server, session) } },
                    // A file goes out without a quote, so the bar comes down as soon as one is staged.
                    onAttachmentSelected = { store.quote = null },
                    onSendText = { text ->
                        keepDraft("")
                        val quoted = store.quote?.takeIf { InboxRules.canQuote(detail, it) }?.id
                        scope.launch {
                            store.nearBottom = true
                            if (store.mutate { PortalApi.reply(server, session, detail.id, text, quoted) }) store.quote = null else keepDraft(text)
                        }
                    },
                    onSendFile = { file, caption ->
                        keepDraft("")
                        scope.launch {
                            store.nearBottom = true
                            val sent = store.mutate { PortalApi.replyWithFile(server, session, detail.id, file, caption) }
                            if (sent) { file.file.delete(); store.quote = null } else keepDraft(caption)
                        }
                    },
                )
            }
        }
    }

    if (confirmResolve) {
        AlertDialog(
            onDismissRequest = { confirmResolve = false },
            title = { Text(c.resolveTitle) }, text = { Text(c.resolveHint) },
            confirmButton = { TextButton({ confirmResolve = false; scope.launch { store.mutate { PortalApi.resolve(server, session, detail.id) } } }) { Text(c.resolveConfirm) } },
            dismissButton = { TextButton({ confirmResolve = false }) { Text(c.cancel) } },
        )
    }
    sheet?.let { which ->
        ThreadSheetView(
            which, store, server, session, who, templatesAllowed, canBlock = detail.contactId != null && !archived && session.has("contacts.manage"),
            onSheet = { sheet = it }, onInsertReply = { keepDraft(it); sheet = null },
            onTemplate = { sheet = null; templateOpen = true }, onBlock = { sheet = null; blocking = true },
            onOpen = { model.openConversation(it) },
        )
    }
    messageAction?.let { message ->
        MessageActionsSheet(
            message, detail, store.busy, now, onClose = { messageAction = null },
            onQuote = { store.quote = message; messageAction = null },
            onReact = { emoji -> messageAction = null; scope.launch { store.mutate { PortalApi.react(server, session, detail.id, message.id, emoji) } } },
        )
    }
    if (templateOpen) {
        TemplatePicker(
            server, session,
            TemplateContactValues(
                contactName = detail.contactName?.takeIf { it.isNotEmpty() } ?: detail.title,
                contactPhone = store.contactPhone(detail)?.filter { it.isDigit() } ?: "",
                contactEmail = store.contact?.email ?: detail.contactEmail ?: "",
                agentName = session.userName,
            ),
            externalError = store.error, onExpired = { model.expireSession() }, onClose = { templateOpen = false },
        ) { payload ->
            // The thread can change under the picker; the conditions are read again at the moment of sending.
            val current = store.detail
            val allowed = current.channel == "whatsapp_cloud" && InboxRules.capabilities(current).templates != false &&
                current.mode == ConversationMode.HUMAN && current.status != ConversationStatus.RESOLVED
            if (allowed) { store.nearBottom = true; store.mutate { PortalApi.replyWithTemplate(server, session, current.id, payload) } } else false
        }
    }
    if (deleting) {
        TypedConfirmationSheet(
            title = s.archive.deleteTitle.replace("{title}", who), detail = s.archive.deleteCopy, warning = s.archive.deleteUltimatum,
            prompt = s.archive.typeToConfirm, word = s.archive.deleteWord, confirmLabel = s.archive.delete, closeLabel = c.close,
            busy = store.busy, error = store.error, onClose = { deleting = false },
        ) { scope.launch { if (store.delete(server, session)) { deleting = false; model.back() } } }
    }
    val contactId = detail.contactId
    if (blocking && contactId != null) {
        BlockContactSheet(server, session, contactId, who, onExpired = { model.expireSession() }, onClose = { blocking = false }) {
            // A blocked contact's conversations leave the inbox, so the thread is left too.
            blocking = false
            model.back()
        }
    }
}

/** A call as the thread opens with it: who rang, how long it took and what was said in short. */
@Composable
private fun CallCard(call: PhoneCall) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(palette.surface).clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.PhoneInTalk, null, tint = accent.color, modifier = Modifier.size(16.dp))
            Text(c.callTitle, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f))
            // The cost is only known once the call has ended.
            val facts = listOfNotNull("${c.callDuration}: ${Conversations.callDuration(call.durationSeconds)}", call.costUsd?.let { "${c.callCost}: ${Conversations.callCost(it)}" })
            Text(
                if (call.endedAt.isNullOrEmpty()) c.callInProgress else facts.joinToString(" · "),
                color = if (call.endedAt.isNullOrEmpty()) accent.color else palette.muted, fontSize = 12.sp,
            )
        }
        call.caller?.takeIf { it.isNotEmpty() }?.let { Text("${c.callCaller}: $it", color = palette.muted, fontSize = 13.sp) }
        call.summary?.takeIf { it.isNotEmpty() }?.let { Text("${c.callSummary}: $it", color = palette.ink, fontSize = 13.sp, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis) }
    }
    Line()
}

@Composable
private fun BubbleButtons(buttons: List<MessageButton>) {
    val c = ChatStrings.current
    val palette = LocalAccent.current.palette
    Column(Modifier.widthIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        buttons.forEach { button ->
            val icon = when (button.type) {
                "URL" -> Icons.Default.OpenInNew
                "PHONE_NUMBER" -> Icons.Default.Call
                "COPY_CODE" -> Icons.Default.ContentCopy
                else -> Icons.AutoMirrored.Filled.Reply
            }
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).background(palette.surface).border(0.5.dp, palette.line, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(icon, null, tint = palette.muted, modifier = Modifier.size(14.dp))
                Text(if (button.type == "COPY_CODE") c.copyOfferCode else button.text, color = palette.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(message: Message, who: String, detail: ConversationDetail, server: String, session: Session, now: Instant, busy: Boolean, onAction: (Message) -> Unit) {
    val accent = LocalAccent.current
    val palette = accent.palette
    val c = ChatStrings.current
    val s = Strings.current
    if (message.isActivity) {
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text("${c.activityLabel(message)} · ${When.time(message.createdAt)}", color = palette.muted, fontSize = 12.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        return
    }
    val outgoing = message.isOutgoing
    val ai = message.isAI
    val bubble = if (outgoing && !ai) accent.color else if (ai) accent.tint(if (accent.dark) 0.23f else 0.12f) else palette.bubbleIn
    val text = if (outgoing && !ai) accent.onColor else palette.ink
    val quoted = message.quotedMessageId?.let { id -> detail.messages.firstOrNull { it.id == id } }
    val delivery = InboxRules.delivery(message.deliveryStatus)
    val actionable = InboxRules.canQuote(detail, message, now) || InboxRules.canReact(detail, message)
    val uriHandler = LocalUriHandler.current
    val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (outgoing) 18.dp else 5.dp, bottomEnd = if (outgoing) 5.dp else 18.dp)
    val buttons = message.buttons?.filter { it.text.isNotEmpty() || it.type == "COPY_CODE" } ?: emptyList()
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalAlignment = if (outgoing) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // A long press opens the same actions as the dots; taps still reach the links and attachments inside.
        val press = if (actionable && !busy) Modifier.combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClick = { onAction(message) }, onClick = {}) else Modifier
        Column(Modifier.widthIn(min = 94.dp, max = 320.dp).clip(shape).background(bubble).then(press).padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((message.senderName ?: if (outgoing) c.agent else who) + (if (ai) " · ${c.ai}" else ""), color = text.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (actionable) {
                    Icon(Icons.Default.MoreHoriz, contentDescription = c.actions, tint = text.copy(alpha = if (busy) 0.4f else 0.8f), modifier = Modifier.size(18.dp).clip(RoundedCornerShape(50)).clickable(enabled = !busy) { onAction(message) })
                }
            }
            if (message.quotedMessageId != null) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(Color.Gray.copy(alpha = 0.12f)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(quoted?.senderName ?: if (quoted?.isOutgoing == true) c.agent else who, color = text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(quoted?.let { if (it.content.isEmpty()) (if (it.attachments.isEmpty()) c.unavailableQuote else s.attachment.generic) else it.content } ?: c.unavailableQuote, color = text, fontSize = 12.sp, maxLines = 3)
                }
            }
            message.attachments.forEach { attachment ->
                Box(Modifier.padding(vertical = 4.dp)) { AttachmentView(attachment, server, session, detail.id, outgoing && !ai) }
            }
            if (message.content.isNotEmpty()) {
                Text(remember(message.content) { richText(message.content) { url -> runCatching { uriHandler.openUri(url) } } }, color = text, fontSize = 15.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(When.time(message.createdAt), color = text.copy(alpha = 0.7f), fontSize = 10.sp)
                if (outgoing && (detail.channel == "whatsapp_cloud" || InboxRules.isSocialChannel(detail.channel)) && delivery != null) {
                    Spacer(Modifier.width(5.dp))
                    Icon(delivery.second, null, tint = text, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(c.delivery(delivery.first), color = text.copy(alpha = 0.8f), fontSize = 10.sp)
                }
            }
            message.deliveryError?.takeIf { it.isNotEmpty() }?.let { Text(it, color = text, fontSize = 11.sp) }
            val reactions = listOfNotNull(message.reaction, message.incomingReaction).filter { it.isNotEmpty() }
            if (reactions.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                reactions.forEach { Text(it, fontSize = 15.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(palette.surface).padding(horizontal = 7.dp, vertical = 2.dp)) }
            }
        }
        // What the contact was offered to tap, shown under the message; nothing happens when it is pressed here.
        if (buttons.isNotEmpty()) BubbleButtons(buttons)
    }
}
