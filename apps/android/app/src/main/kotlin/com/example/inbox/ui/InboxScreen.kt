package com.example.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.AppModel
import com.example.inbox.api.ApiException
import com.example.inbox.api.Availability
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.InboxSummary
import com.example.inbox.api.PortalApi
import com.example.inbox.api.Session
import com.example.inbox.api.Team
import com.example.inbox.localization.Strings
import com.example.inbox.localization.WorkspaceStrings
import com.example.inbox.push.LocalAlerts
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.InboxRules
import com.example.inbox.rules.When
import com.example.inbox.storage.ComposerDrafts
import com.example.inbox.storage.DeviceCache
import com.example.inbox.storage.SnapshotStore
import com.example.inbox.storage.ThreadCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Loads, filters, pages and polls the list. */
class ConversationsStore {
    enum class Folder { ALL, UNREAD, MINE, AI }
    /** The three lists a conversation can be in; the archive is one of them, not a filter over the others. */
    enum class Inbox { OPEN, RESOLVED, ARCHIVED }

    var items by mutableStateOf<List<Conversation>>(emptyList())
    var summary by mutableStateOf<InboxSummary?>(null)
    var teams by mutableStateOf<List<Team>>(emptyList())
    var inbox by mutableStateOf(Inbox.OPEN)
        private set
    var folder by mutableStateOf(Folder.ALL)
    var team by mutableStateOf("")
    var channel by mutableStateOf("")
    var search by mutableStateOf("")
    var availability by mutableStateOf(Availability.AWAY)
    var availabilityBusy by mutableStateOf(false)
    var loaded by mutableStateOf(false)
    var loadingMore by mutableStateOf(false)
    var hasMore by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var bulkBusy by mutableStateOf(false)
    var bulkError by mutableStateOf<String?>(null)
    /** What deleting the whole archive would remove, counted when the person asks for it. */
    var deletable by mutableStateOf<List<String>>(emptyList())
        private set
    var onExpired: (() -> Unit)? = null
    /** The thread on screen, which never rings for its own messages. */
    var openConversation: () -> String? = { null }
    /** False while the app is in the background: the poll waits instead of asking. */
    var foreground = true
    /** The list's scroll position, kept while the same filter is on screen. */
    var listState by mutableStateOf(LazyListState())
        private set

    /** What a filter last showed, so going back to it draws at once. */
    private class Page(val items: List<Conversation>, val nextOffset: Int, val hasMore: Boolean)

    private var nextOffset = 0
    private var requestId = 0
    private var fetching = false
    private var contextLoaded = false
    private var prefetching = false
    private var scope: CoroutineScope? = null
    private var shownKey: String? = null
    private val pages = LinkedHashMap<String, Page>()

    val query: String get() = search.trim()
    val filterActive: Boolean get() = team.isNotEmpty() || channel.isNotEmpty()
    /** The unfiltered open list: the one view the launch snapshot keeps. */
    private val isDefaultView: Boolean get() = inbox == Inbox.OPEN && folder == Folder.ALL && query.isEmpty() && !filterActive
    /** Changing any of these shows another list. */
    val filterKey: String get() = "$scopeKey|$query"
    /** The filter without the search text. */
    private val scopeKey: String get() = "${inbox.name}|$folder|$team|$channel"

    /** Open, resolved and archived are separate inboxes: each starts on its whole list. */
    fun show(next: Inbox) {
        if (next == inbox) return
        // A failure belongs to the list it happened on.
        bulkError = null
        folder = Folder.ALL
        inbox = next
    }

    /** Drops what was remembered of these inboxes, after an action that moved their rows elsewhere. */
    private fun forget(inboxes: List<Inbox>) {
        pages.keys.filter { key -> inboxes.any { key.startsWith("${it.name}|") } }.forEach { pages.remove(it) }
    }

    private fun remember(key: String, page: Page) {
        pages.remove(key)
        pages[key] = page
        while (pages.size > REMEMBERED_FILTERS) pages.remove(pages.keys.first())
    }

    fun clearFilters() { search = ""; folder = Folder.ALL; team = ""; channel = "" }

    private fun filters(limit: Int, offset: Int) = PortalApi.ConversationFilters(
        status = if (inbox == Inbox.RESOLVED) ConversationStatus.RESOLVED else ConversationStatus.OPEN, archived = inbox == Inbox.ARCHIVED,
        mode = if (folder == Folder.AI) ConversationMode.AI else null,
        assignee = if (folder == Folder.MINE) "me" else null, team = team.ifEmpty { null },
        unread = folder == Folder.UNREAD, channel = channel.ifEmpty { null }, search = query.ifEmpty { null }, limit = limit, offset = offset,
    )

    /** Runs for as long as the screen is on with this filter key. */
    suspend fun start(server: String, session: Session, scope: CoroutineScope) {
        this.scope = scope
        requestId += 1
        val key = filterKey
        if (key != shownKey) {
            val sameScope = shownKey?.startsWith("$scopeKey|") == true
            shownKey = key
            error = null
            listState = LazyListState()
            val page = pages[key]
            if (page != null) {
                // Seen before: its rows are back at once and refresh behind.
                items = page.items; nextOffset = page.nextOffset; hasMore = page.hasMore; loaded = true
            } else if (sameScope && loaded) {
                // Only the search text changed: the rows stay until the answer replaces them.
                nextOffset = 0; hasMore = false
            } else {
                items = emptyList(); loaded = false; hasMore = false; nextOffset = 0
                // The last launch's first page fills the screen while this one loads.
                if (isDefaultView) SnapshotStore.load(server, session.token)?.let { snapshot ->
                    items = snapshot.conversations
                    if (summary == null) summary = snapshot.summary
                }
            }
        }
        // Teams and availability are not needed to draw the list, so they load beside it.
        if (!contextLoaded) scope.launch { loadContext(server, session) }
        // Debounce typing: a search key change waits before hitting the server.
        if (query.isNotEmpty()) delay(300)
        load(server, session, reset = true)
        while (true) {
            delay(8_000)
            if (foreground) load(server, session)
        }
    }

    private suspend fun loadContext(server: String, session: Session) {
        try {
            teams = PortalApi.teams(server, session)
            PortalApi.members(server, session).firstOrNull { it.id == session.userId }?.let { availability = it.availability }
            contextLoaded = true
        } catch (error: ApiException) {
            if (error.isUnauthorized) onExpired?.invoke()
        } catch (error: Exception) {}
    }

    suspend fun load(server: String, session: Session, append: Boolean = false, reset: Boolean = false) {
        if (fetching && !reset) return
        requestId += 1
        val id = requestId
        val key = filterKey
        fetching = true
        if (append) loadingMore = true
        try {
            val offset = if (append) nextOffset else 0
            val target = maxOf(PAGE, nextOffset)
            // Refresh every loaded row so changed assignments and resolved cases disappear.
            val limit = if (append) PAGE else minOf(target, 200)
            var rows = PortalApi.listConversations(server, session, filters(limit, offset))
            var exhausted = rows.size < limit
            if (!append && !exhausted && target > limit) {
                while (rows.size < target) {
                    val nextLimit = minOf(200, target - rows.size)
                    val next = PortalApi.listConversations(server, session, filters(nextLimit, rows.size))
                    rows = rows + next
                    exhausted = next.size < nextLimit
                    if (exhausted) break
                }
            }
            // An answer for a filter the person has since left is not shown.
            if (id != requestId || key != filterKey) return
            nextOffset = offset + rows.size
            items = InboxRules.mergePages(if (append) items else emptyList(), rows)
            hasMore = !exhausted
            error = null
            if (query.isEmpty()) remember(key, Page(items, nextOffset, hasMore))
            // Only the unfiltered open list is a faithful picture of what needs a person.
            if (isDefaultView) LocalAlerts.observe(items, session, openConversation())
            runCatching { PortalApi.inboxSummary(server, session) }.getOrNull()?.let { if (id == requestId) summary = it }
            if (isDefaultView && !append && id == requestId) {
                val rows = items
                val counts = summary
                DeviceCache.write { SnapshotStore.save(server, session, rows, counts) }
                scope?.launch { prefetchThreads(server, session) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (failure: ApiException) {
            if (id != requestId) return
            if (failure.isUnauthorized) onExpired?.invoke() else if (!failure.isGated) error = failure.message
        } catch (failure: Exception) {
            if (id != requestId) return
            error = Strings.current.list.loadFailed
        } finally {
            if (id == requestId) { fetching = false; loaded = true; loadingMore = false }
        }
    }

    private suspend fun bulk(server: String, session: Session, touching: List<Inbox>, action: suspend () -> Unit): Boolean {
        if (bulkBusy) return false
        bulkBusy = true
        bulkError = null
        return try {
            action()
            forget(touching)
            load(server, session, reset = true)
            true
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiException && failure.isUnauthorized) onExpired?.invoke()
            bulkError = (failure as? ApiException)?.message ?: Strings.current.errors.generic
            false
        } finally {
            bulkBusy = false
        }
    }

    suspend fun archiveResolved(server: String, session: Session): Boolean =
        bulk(server, session, listOf(Inbox.RESOLVED, Inbox.ARCHIVED)) { PortalApi.archiveResolved(server, session) }

    /**
     * Reads every archived conversation the person can see, whatever the list
     * is narrowed to, so the confirmation counts exactly what will go. A
     * failure leaves nothing collected and nothing to delete.
     */
    suspend fun collectArchived(server: String, session: Session): Boolean {
        if (bulkBusy) return false
        bulkBusy = true
        bulkError = null
        deletable = emptyList()
        return try {
            val ids = LinkedHashSet<String>()
            var offset = 0
            while (true) {
                val rows = PortalApi.listConversations(server, session, PortalApi.ConversationFilters(archived = true, limit = COLLECT_PAGE, offset = offset))
                rows.forEach { ids.add(it.id) }
                offset += rows.size
                if (rows.size < COLLECT_PAGE) break
            }
            deletable = ids.toList()
            true
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiException && failure.isUnauthorized) onExpired?.invoke()
            bulkError = (failure as? ApiException)?.message ?: Strings.current.errors.generic
            false
        } finally {
            bulkBusy = false
        }
    }

    /** The collected archive is deleted for good, the copies kept on this phone included. */
    suspend fun deleteArchived(server: String, session: Session): Boolean {
        val ids = deletable
        if (ids.isEmpty()) return true
        return bulk(server, session, listOf(Inbox.ARCHIVED)) {
            PortalApi.deleteArchived(server, session, ids)
            deletable = emptyList()
            DeviceCache.write { ThreadCache.remove(ids) }
            ComposerDrafts.removeConversations(ids)
        }
    }

    /**
     * Fetch the newest open threads that moved since they were cached, so they
     * open at once and read offline even before anyone taps them.
     */
    private suspend fun prefetchThreads(server: String, session: Session) {
        if (prefetching) return
        prefetching = true
        try {
            val newest = items.take(ThreadCache.PREFETCH_LIMIT)
            val wanted = withContext(Dispatchers.IO) { newest.filter { ThreadCache.updatedAt(it.id) != it.updatedAt } }
            for (item in wanted) {
                val detail = try {
                    PortalApi.conversation(server, session, item.id)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    continue
                }
                DeviceCache.write { ThreadCache.save(detail) }
            }
        } finally {
            prefetching = false
        }
    }

    suspend fun toggleAvailability(server: String, session: Session) {
        if (availabilityBusy) return
        availabilityBusy = true
        try {
            availability = PortalApi.setAvailability(server, session, if (availability == Availability.ONLINE) Availability.AWAY else Availability.ONLINE).availability
        } catch (failure: Exception) {
            error = failure.message
        } finally {
            availabilityBusy = false
        }
    }

    companion object {
        const val PAGE = 40
        const val REMEMBERED_FILTERS = 8
        /** The most rows the list route gives at once. */
        private const val COLLECT_PAGE = 200
    }
}

/** The inbox: open and resolved cases, folders, search, team and channel filters. */
@Composable
fun InboxScreen(model: AppModel, store: ConversationsStore, foreground: Boolean, onAccount: () -> Unit) {
    val s = Strings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val scope = rememberCoroutineScope()
    var filtersOpen by remember { mutableStateOf(false) }
    var confirmArchiveAll by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }
    val archive = store.inbox == ConversationsStore.Inbox.ARCHIVED
    // A bulk action takes the whole inbox, so it is only offered while the whole inbox is what is on screen.
    val canBulk = session.has("inbox.delete") && store.query.isEmpty() && !store.filterActive

    LaunchedEffect(foreground) { store.foreground = foreground; if (foreground && store.loaded) store.load(server, session, reset = true) }
    LaunchedEffect(model.inboxPath.size) { if (model.inboxPath.isEmpty() && store.loaded) store.load(server, session, reset = true) }
    BackHandler(enabled = archive) { store.show(ConversationsStore.Inbox.OPEN) }

    Column(Modifier.fillMaxSize().background(palette.surface).statusBarsPadding()) {
        // Header
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            val logo = PortalApi.assetUrl(server, session.branding.clientLogoUrl ?: session.branding.agencyLogoUrl)
            if (logo != null) Box(Modifier.size(43.dp).clip(RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                RemoteImage(logo, null, session.branding.clientName, Modifier.size(43.dp), androidx.compose.ui.layout.ContentScale.Fit) { Avatar(session.branding.clientName, 43.dp, 13.dp) }
            } else Avatar(session.branding.clientName, 43.dp, 13.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(session.branding.clientName, color = palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.inbox.title, color = palette.ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.Default.AccountCircle, contentDescription = s.inbox.account, tint = accent.color, modifier = Modifier.size(32.dp).clickable(onClick = onAccount))
        }
        Line()
        // Controls
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SearchField(store.search, s.inbox.search, { store.search = it })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (archive) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.archive.back, tint = accent.color, modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).clickable { store.show(ConversationsStore.Inbox.OPEN) }.padding(8.dp))
                    Text(listOfNotNull(s.archive.title, store.summary?.archived?.toString()).joinToString(" · "), color = palette.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                } else Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(palette.canvas).padding(3.dp)) {
                    Segment("${s.inbox.open} ${store.summary?.open ?: ""}".trim(), store.inbox == ConversationsStore.Inbox.OPEN, Modifier.weight(1f)) { store.show(ConversationsStore.Inbox.OPEN) }
                    Segment("${s.inbox.resolved} ${store.summary?.resolved ?: ""}".trim(), store.inbox == ConversationsStore.Inbox.RESOLVED, Modifier.weight(1f)) { store.show(ConversationsStore.Inbox.RESOLVED) }
                }
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.size(width = 45.dp, height = 38.dp).clip(shape).background(if (store.filterActive) accent.tint() else palette.surface)
                        .border(1.dp, if (store.filterActive) accent.color else palette.line, shape).clickable { filtersOpen = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Tune, contentDescription = s.inbox.filters, tint = accent.color, modifier = Modifier.size(20.dp)) }
            }
            val archivedCount = store.summary?.archived ?: 0
            // The archive is out of the way: its door only shows while it holds something.
            if (!archive && archivedCount > 0) Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable { store.show(ConversationsStore.Inbox.ARCHIVED) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Archive, null, tint = palette.muted, modifier = Modifier.size(16.dp))
                Text("${s.archive.open} · $archivedCount", color = palette.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (archive && canBulk && store.items.isNotEmpty()) Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !store.bulkBusy) {
                    // The sheet opens on a count of what it would delete, so the archive is read first.
                    scope.launch { if (store.collectArchived(server, session)) confirmDeleteAll = true }
                }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Delete, null, tint = palette.danger, modifier = Modifier.size(16.dp))
                Text(s.archive.deleteAll, color = palette.danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (store.inbox == ConversationsStore.Inbox.OPEN) {
                val folders = if (session.userId == null) listOf(ConversationsStore.Folder.ALL, ConversationsStore.Folder.UNREAD, ConversationsStore.Folder.AI)
                else ConversationsStore.Folder.entries
                // Pills take the width their label needs and the row scrolls, so no language overflows.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    folders.forEach { folder ->
                        val count = store.summary?.let { summary ->
                            when (folder) {
                                ConversationsStore.Folder.ALL -> summary.open; ConversationsStore.Folder.UNREAD -> summary.unread
                                ConversationsStore.Folder.MINE -> summary.mine; ConversationsStore.Folder.AI -> summary.ai
                            }
                        }?.takeIf { it > 0 }
                        val label = when (folder) {
                            ConversationsStore.Folder.ALL -> s.inbox.all; ConversationsStore.Folder.UNREAD -> s.inbox.unread
                            ConversationsStore.Folder.MINE -> s.inbox.mine; ConversationsStore.Folder.AI -> s.inbox.ai
                        }
                        Pill(label, count?.let { if (it > 99) "99+" else it.toString() }, store.folder == folder) { store.folder = folder }
                    }
                }
            }
            // What narrows the list stays on screen, each with its own way out.
            if (store.filterActive) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (store.channel.isNotEmpty()) FilterChip(channelIcon(store.channel), Conversations.channelName(store.channel), s.inbox.clearFilters) { store.channel = "" }
                if (store.team.isNotEmpty()) FilterChip(Icons.Default.Groups, store.teams.firstOrNull { it.id == store.team }?.name ?: s.inbox.teams, s.inbox.clearFilters) { store.team = "" }
            }
        }
        store.error?.let { error ->
            Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
                ErrorNotice(if (store.items.isEmpty()) error else s.inbox.connectionError, s.inbox.retry) { scope.launch { store.load(server, session, reset = true) } }
            }
        }
        // The delete sheet shows its own failure; this is for the archive-all, which has no sheet to land in.
        if (!confirmDeleteAll) store.bulkError?.let { Text(it, color = palette.danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) }
        if (!store.loaded && store.items.isEmpty()) {
            InboxSkeleton(s.inbox.loading)
        } else {
            val filtered = store.query.isNotEmpty() || store.filterActive || store.folder != ConversationsStore.Folder.ALL
            LazyColumn(Modifier.fillMaxSize(), state = store.listState) {
                if (store.items.isEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(36.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.size(70.dp).clip(RoundedCornerShape(25.dp)).background(accent.tint()), contentAlignment = Alignment.Center) {
                                val icon = when (store.inbox) {
                                    ConversationsStore.Inbox.ARCHIVED -> Icons.Default.Archive
                                    ConversationsStore.Inbox.RESOLVED -> Icons.Default.CheckCircle
                                    ConversationsStore.Inbox.OPEN -> Icons.Default.Chat
                                }
                                Icon(icon, null, tint = accent.color, modifier = Modifier.size(30.dp))
                            }
                            Text(if (filtered) s.inbox.noResults else if (archive) s.archive.empty else s.list.emptyTitle, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                            if (filtered || !archive) Text(if (filtered) s.inbox.noResultsBody else s.list.emptyBody, color = palette.muted, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            if (filtered) Text(s.inbox.clearFilters, color = accent.color, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { store.clearFilters() }.padding(top = 8.dp))
                        }
                    }
                }
                items(store.items, key = { it.id }) { item ->
                    val unread = item.mode == ConversationMode.HUMAN && item.unreadCount > 0
                    Box(Modifier.fillMaxWidth().background(if (unread) accent.tint(0.035f) else palette.surface).clickable { model.openConversation(item) }) {
                        ConversationRow(item)
                    }
                    Box(Modifier.padding(start = 83.dp)) { Line() }
                    if (item.id == store.items.lastOrNull()?.id && store.hasMore) {
                        LaunchedEffect(item.id) { store.load(server, session, append = true) }
                    }
                }
                if (store.hasMore) {
                    item {
                        Box(Modifier.fillMaxWidth().height(56.dp).clickable { scope.launch { store.load(server, session, append = true) } }, contentAlignment = Alignment.Center) {
                            if (store.loadingMore) CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            else Text(s.inbox.loadMore, color = accent.color)
                        }
                    }
                } else if (store.inbox == ConversationsStore.Inbox.RESOLVED && canBulk && !store.loadingMore && store.items.size > 1) {
                    // Offered at the end of the whole list, where the person has seen what would be archived.
                    item {
                        Box(Modifier.fillMaxWidth().height(56.dp).clickable(enabled = !store.bulkBusy) { confirmArchiveAll = true }, contentAlignment = Alignment.Center) {
                            if (store.bulkBusy) CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Archive, null, tint = accent.color, modifier = Modifier.size(16.dp))
                                Text(s.archive.archiveAll, color = accent.color, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (filtersOpen) {
        SheetScaffold(s.inbox.filters, s.inbox.done, onClose = { filtersOpen = false }) {
            FieldLabel(WorkspaceStrings.current.channels)
            FILTER_CHANNELS.forEach { value ->
                ChoiceRow(if (value.isEmpty()) s.inbox.allChannels else Conversations.channelName(value), selected = store.channel == value) { store.channel = value }
            }
            FieldLabel(s.inbox.teams)
            ChoiceRow(s.inbox.allTeams, selected = store.team.isEmpty()) { store.team = ""; filtersOpen = false }
            store.teams.forEach { team -> ChoiceRow(team.name, selected = store.team == team.id) { store.team = team.id; filtersOpen = false } }
        }
    }

    if (confirmArchiveAll) {
        AlertDialog(
            onDismissRequest = { confirmArchiveAll = false },
            title = { Text(s.archive.archiveAllTitle) },
            text = { Text(s.archive.archiveAllCopy.replace("{count}", (store.summary?.resolved ?: store.items.size).toString())) },
            confirmButton = { TextButton({ confirmArchiveAll = false; scope.launch { store.archiveResolved(server, session) } }) { Text(s.archive.archive) } },
            dismissButton = { TextButton({ confirmArchiveAll = false }) { Text(s.inbox.cancel) } },
        )
    }
    if (confirmDeleteAll) {
        TypedConfirmationSheet(
            title = s.archive.deleteAllTitle, detail = s.archive.deleteAllCopy.replace("{count}", store.deletable.size.toString()),
            warning = s.archive.deleteUltimatum, prompt = s.archive.typeToConfirm, word = s.archive.deleteWord, confirmLabel = s.archive.deleteAll,
            closeLabel = s.inbox.cancel, busy = store.bulkBusy, error = store.bulkError, onClose = { confirmDeleteAll = false; store.bulkError = null },
        ) { scope.launch { if (store.deleteArchived(server, session)) confirmDeleteAll = false } }
    }
}

/** The channels the list can be narrowed to; empty is all of them. */
// Phone calls are left out: the list's channel filter does not take them.
private val FILTER_CHANNELS = listOf("", "whatsapp", "whatsapp_cloud", "instagram", "messenger", "telegram", "widget")

/** An active filter, removed by tapping it. */
@Composable
private fun FilterChip(icon: ImageVector, label: String, clearLabel: String, onClear: () -> Unit) {
    val accent = LocalAccent.current
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(accent.tint()).clickable(onClickLabel = clearLabel, onClick = onClear).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = accent.color, modifier = Modifier.size(14.dp))
        Text(label, color = accent.color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Icon(Icons.Default.Close, null, tint = accent.color, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalAccent.current.palette
    Box(
        modifier.height(32.dp).clip(RoundedCornerShape(8.dp)).background(if (selected) palette.surface else androidx.compose.ui.graphics.Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = palette.ink, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) }
}

fun channelIcon(channel: String): ImageVector = when {
    InboxRules.isWhatsApp(channel) -> Icons.Default.Phone
    channel == "instagram" -> Icons.Default.PhotoCamera
    channel == "messenger" -> Icons.Default.Chat
    channel == "telegram" -> Icons.AutoMirrored.Filled.Send
    channel == "phone" -> Icons.Default.PhoneInTalk
    channel == "playground" -> Icons.Default.Science
    else -> Icons.Default.Language
}

/** One conversation in the list. */
@Composable
fun ConversationRow(item: Conversation) {
    val s = Strings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val name = Conversations.name(item)
    val unread = item.mode == ConversationMode.HUMAN && item.unreadCount > 0
    val owner = if (item.mode == ConversationMode.AI) s.inbox.aiHandling else item.assigneeName ?: s.inbox.legacyHuman
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Box {
            Avatar(name)
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 0.dp).size(20.dp).clip(CircleShape).background(palette.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(channelIcon(item.channel), null, tint = if (item.channel.startsWith("whatsapp")) Theme.whatsappGreen else palette.muted, modifier = Modifier.size(12.dp))
            }
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, color = palette.ink, fontWeight = if (unread) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text(When.rowLabel(InboxRules.timestamp(item)), color = if (unread) accent.color else palette.muted, fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.Top) {
                Text(item.preview.ifEmpty { s.list.noMessages }, color = if (unread) palette.ink else palette.muted, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (unread) {
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.defaultMinSize(20.dp, 20.dp).clip(RoundedCornerShape(50)).background(accent.color).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                        Text(if (item.unreadCount > 99) "99+" else item.unreadCount.toString(), color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 3.dp)) {
                val archived = item.archivedAt != null
                Icon(
                    when { archived -> Icons.Default.Archive; item.status == ConversationStatus.RESOLVED -> Icons.Default.CheckCircle; item.mode == ConversationMode.AI -> Icons.Default.AutoAwesome; else -> Icons.Default.Person },
                    null, tint = palette.muted, modifier = Modifier.size(12.dp),
                )
                Text((if (archived) s.archive.badge else if (item.status == ConversationStatus.RESOLVED) s.inbox.resolved else owner) + (item.teamName?.let { " · $it" } ?: ""), color = palette.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                // The account's name is sent only when the business has more than one on the channel.
                Text(listOfNotNull(Conversations.channelLabel(item.channel), item.accountLabel?.takeIf { it.isNotEmpty() }).joinToString(" · "), color = palette.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 150.dp))
            }
        }
    }
}
