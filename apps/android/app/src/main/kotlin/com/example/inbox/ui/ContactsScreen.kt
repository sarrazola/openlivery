package com.example.inbox.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.AppModel
import com.example.inbox.api.ApiException
import com.example.inbox.api.Contact
import com.example.inbox.api.ContactCreate
import com.example.inbox.api.ContactField
import com.example.inbox.api.ContactTag
import com.example.inbox.api.ContactUpdate
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.ConversationStart
import com.example.inbox.api.PortalApi
import com.example.inbox.api.PortalChannel
import com.example.inbox.api.Session
import com.example.inbox.api.Template
import com.example.inbox.localization.ChatStrings
import com.example.inbox.localization.ContactsStrings
import com.example.inbox.localization.Strings
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.DialCodes
import com.example.inbox.rules.InboxRules
import com.example.inbox.rules.Reports
import java.time.LocalDate
import com.example.inbox.rules.When
import com.example.inbox.storage.ComposerDrafts
import com.example.inbox.storage.DeviceCache
import com.example.inbox.storage.ThreadCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class ContactsStore {
    var items by mutableStateOf<List<Contact>>(emptyList())
    var search by mutableStateOf("")
    var loading by mutableStateOf(true)
    var loadingMore by mutableStateOf(false)
    var hasMore by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var selected by mutableStateOf<Contact?>(null)
    var history by mutableStateOf<List<Conversation>>(emptyList())
    /** The tags the list can be narrowed to, and the one it is narrowed to now. */
    var tags by mutableStateOf<List<ContactTag>>(emptyList())
    var tag by mutableStateOf("")
    /** The days a contact's history is narrowed to; both or neither. */
    var historyRange by mutableStateOf<Pair<LocalDate, LocalDate>?>(null)
    var historyLoading by mutableStateOf(false)
    var channels by mutableStateOf<List<PortalChannel>>(emptyList())
    /** The custom fields the client defined; the built-in ones have their own inputs. */
    var fields by mutableStateOf<List<ContactField>>(emptyList())
    var detailLoading by mutableStateOf(false)
    var detailError by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var onExpired: (() -> Unit)? = null

    private var generation = 0
    private var detailGeneration = 0
    private var offset = 0
    /** Every case of the open contact, whatever days its history is narrowed to. */
    private var threads: List<String> = emptyList()

    val query: String get() = search.trim()

    fun name(contact: Contact): String = contact.name.trim().ifEmpty { contact.phone ?: contact.email ?: ContactsStrings.current.unnamed }

    private fun message(error: Exception, fallback: String): String {
        if (error is ApiException) { if (error.isUnauthorized) onExpired?.invoke(); return error.message ?: fallback }
        return fallback
    }

    suspend fun load(server: String, session: Session) {
        generation += 1
        val current = generation
        loadingMore = false
        try {
            val rows = PortalApi.contacts(server, session, query.ifEmpty { null }, PAGE, 0, tag)
            if (current != generation) return
            items = rows; offset = rows.size; hasMore = rows.size == PAGE; error = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (current == generation) error = message(e, ContactsStrings.current.loadFailed) }
        if (current == generation) loading = false
    }

    suspend fun loadMore(server: String, session: Session) {
        if (!hasMore || loadingMore || loading) return
        loadingMore = true
        val current = generation
        try {
            val rows = PortalApi.contacts(server, session, query.ifEmpty { null }, PAGE, offset, tag)
            if (current != generation) return
            val seen = items.map { it.id }.toMutableSet()
            items = items + rows.filter { seen.add(it.id) }
            offset += rows.size; hasMore = rows.size == PAGE; error = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (current == generation) error = message(e, ContactsStrings.current.loadFailed) }
        // Also when the row that asked scrolled away mid-request, or no later page could ever be asked for.
        finally { if (current == generation) loadingMore = false }
    }

    /** A failure here only hides the tag strip; the list still loads whole. */
    suspend fun loadTags(server: String, session: Session) {
        try {
            tags = PortalApi.tags(server, session)
            // A tag removed elsewhere would leave the list narrowed to nothing, with no pill to undo it.
            if (tag.isNotEmpty() && tags.none { it.id == tag }) tag = ""
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (e is ApiException && e.isUnauthorized) onExpired?.invoke() }
    }

    /** Reads the open contact's cases again for the chosen days. */
    suspend fun narrowHistory(range: Pair<LocalDate, LocalDate>?, server: String, session: Session) {
        val current = selected ?: return
        historyRange = range; historyLoading = true; detailError = null
        val generation = detailGeneration
        try {
            val rows = PortalApi.contactConversations(server, session, current.id, range?.first?.let { Reports.isoDay(it) }, range?.second?.let { Reports.isoDay(it) })
            if (generation == detailGeneration && historyRange == range) history = rows
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (generation == detailGeneration) detailError = message(e, ContactsStrings.current.loadFailed) }
        if (generation == detailGeneration && historyRange == range) historyLoading = false
    }

    /** A failure here only hides the custom fields; everything else about a contact still works. */
    suspend fun loadFields(server: String, session: Session) {
        try {
            fields = PortalApi.contactFields(server, session).filter { !it.builtin }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (e is ApiException && e.isUnauthorized) onExpired?.invoke() }
    }

    suspend fun open(contact: Contact, server: String, session: Session) {
        selected = contact; history = emptyList(); threads = emptyList(); channels = emptyList(); detailLoading = true; detailError = null
        historyRange = null; historyLoading = false
        detailGeneration += 1
        val current = detailGeneration
        try {
            val fresh = PortalApi.contact(server, session, contact.id)
            val rows = PortalApi.contactConversations(server, session, contact.id)
            val lines = runCatching { PortalApi.channels(server, session) }.getOrDefault(emptyList())
            loadFields(server, session)
            if (current != detailGeneration) return
            selected = fresh; threads = rows.map { it.id }; channels = lines.filter { InboxRules.isWhatsApp(it.channel) }
            // Days picked while this was on its way already narrowed the list; the whole history must not replace it.
            if (historyRange == null) history = rows
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (current == detailGeneration) detailError = message(e, ContactsStrings.current.loadFailed) }
        if (current == detailGeneration) detailLoading = false
    }

    suspend fun save(patch: ContactUpdate, creating: Boolean, server: String, session: Session): Boolean {
        if (busy) return false
        busy = true; detailError = null
        return try {
            val saved = if (creating) PortalApi.createContact(server, session, ContactCreate(patch.name, patch.phone ?: "", patch.email, patch.notes, patch.attributes))
            else PortalApi.updateContact(server, session, selected?.id ?: return false, patch)
            selected = saved
            load(server, session)
            open(saved, server, session)
            true
        } catch (e: ApiException) {
            detailError = if (e.status == 409) ContactsStrings.current.duplicatePhone else message(e, ContactsStrings.current.saveFailed); false
        } catch (e: Exception) { detailError = ContactsStrings.current.saveFailed; false }
        finally { busy = false }
    }

    /** A contact the server just changed: shown at once, in the detail and in its row. */
    fun adopt(contact: Contact) {
        selected = contact
        items = items.map { if (it.id == contact.id) contact else it }
    }

    /** Lifts the block, the WhatsApp one included, and reads the contact's cases again: the open one was resolved. */
    suspend fun unblock(server: String, session: Session) {
        val current = selected ?: return
        if (busy) return
        busy = true; detailError = null
        try {
            val updated = PortalApi.setContactBlocked(server, session, current.id, blocked = false)
            adopt(updated)
            open(updated, server, session)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { detailError = message(e, ContactsStrings.current.blockFailed) }
        finally { busy = false }
    }

    /** Folds the open contact into `primary`, which stays and becomes the one on screen. */
    suspend fun merge(primary: Contact, server: String, session: Session): Boolean {
        val current = selected ?: return false
        if (busy) return false
        busy = true; detailError = null
        return try {
            val kept = PortalApi.mergeContact(server, session, current.id, primary.id)
            selected = kept
            load(server, session)
            open(kept, server, session)
            true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { detailError = message(e, ContactsStrings.current.mergeFailed); false }
        finally { busy = false }
    }

    /** Final: the contact's conversations go with it, the copies on this phone included. */
    suspend fun delete(server: String, session: Session): Boolean {
        val current = selected ?: return false
        if (busy) return false
        busy = true; detailError = null
        return try {
            val gone = (threads + history.map { it.id }).distinct()
            PortalApi.deleteContact(server, session, current.id)
            DeviceCache.write { ThreadCache.remove(gone) }
            ComposerDrafts.removeConversations(gone)
            items = items.filter { it.id != current.id }
            load(server, session)
            true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { detailError = message(e, ContactsStrings.current.deleteFailed); false }
        finally { busy = false }
    }

    companion object { const val PAGE = 40 }
}

/** A native contact directory sharing the portal's contact and case records. */
@Composable
fun ContactsScreen(model: AppModel) {
    val cs = ContactsStrings.current
    val s = Strings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val store = remember { ContactsStore() }
    var panel by remember { mutableStateOf("") }   // "", contact, new, edit, start, tags, merge
    val scope = rememberCoroutineScope()

    LaunchedEffect(store.query, store.tag) {
        store.onExpired = { model.expireSession() }
        if (store.query.isNotEmpty()) delay(300)
        store.load(server, session)
    }
    // Counts on the pills move when a contact is tagged or removed, so they are read again on the way back to the list.
    LaunchedEffect(panel.isEmpty()) { if (panel.isEmpty()) store.loadTags(server, session) }

    if (panel.isNotEmpty()) {
        ContactPanel(model, store, panel, onPanel = { panel = it }, onClose = { panel = "" }) { conversation -> panel = ""; model.openConversation(conversation) }
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(cs.title, color = palette.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(cs.subtitle, color = palette.muted, fontSize = 13.sp)
            }
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(accent.tint()).clickable { store.detailError = null; panel = "new"; scope.launch { store.loadFields(server, session) } }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.PersonAdd, contentDescription = cs.newContact, tint = accent.color)
            }
        }
        Box(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp)) { SearchField(store.search, cs.search, { store.search = it }) }
        if (store.tags.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(cs.allTags, selected = store.tag.isEmpty()) { store.tag = "" }
            // Tapping the tag already chosen clears it.
            store.tags.forEach { tag -> Pill(tag.name, tag.contactCount.toString(), selected = store.tag == tag.id) { store.tag = if (store.tag == tag.id) "" else tag.id } }
        }
        store.error?.let { Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp)) { ErrorNotice(it, cs.retry) { scope.launch { store.load(server, session) } } } }
        if (store.loading && store.items.isEmpty()) {
            ContactsSkeleton(s.inbox.loading)
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                if (store.items.isEmpty()) item {
                    Column(Modifier.fillMaxWidth().padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val narrowed = store.query.isNotEmpty() || store.tag.isNotEmpty()
                        Text(if (narrowed) cs.noMatches else cs.empty, color = palette.ink, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                        if (!narrowed) Text(cs.emptyHint, color = palette.muted, textAlign = TextAlign.Center)
                    }
                }
                items(store.items, key = { it.id }) { contact ->
                    Row(Modifier.fillMaxWidth().clickable { panel = "contact"; scope.launch { store.open(contact, server, session) } }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(store.name(contact), fontSize = 20)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(store.name(contact), color = palette.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                BlockedBadge(contact)
                            }
                            val line = listOfNotNull(contact.phone?.let { DialCodes.format(it) }, contact.email).filter { it.isNotEmpty() }.joinToString(" · ")
                            if (line.isNotEmpty()) Text(line, color = palette.muted, fontSize = 12.sp, maxLines = 1)
                            Text("${contact.conversationCount} ${if (contact.conversationCount == 1) cs.conversation else cs.conversations}" + (if (contact.openCount > 0) " · ${contact.openCount} ${if (contact.openCount == 1) cs.openCase else cs.openCases}" else ""), color = palette.muted, fontSize = 12.sp)
                        }
                    }
                    Box(Modifier.padding(start = 20.dp)) { Line() }
                    if (contact.id == store.items.lastOrNull()?.id && store.hasMore) LaunchedEffect(contact.id) { store.loadMore(server, session) }
                }
            }
        }
    }
}

/** The full-screen panel that shows, creates, edits a contact, picks its tags or starts a conversation. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ContactPanel(model: AppModel, store: ContactsStore, panel: String, onPanel: (String) -> Unit, onClose: () -> Unit, onOpen: (Conversation) -> Unit) {
    val cs = ContactsStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val scope = rememberCoroutineScope()
    val selected = store.selected
    val canManage = session.has("contacts.manage")
    var blocking by remember { mutableStateOf("") }   // "", block, upgrade
    var deleting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val nested = panel == "edit" || panel == "start" || panel == "tags" || panel == "merge"
    val title = when (panel) {
        "new" -> cs.newContact; "edit" -> cs.edit; "start" -> cs.start; "tags" -> cs.editTags
        "merge" -> cs.mergeTitle.replace("{name}", selected?.let { store.name(it) } ?: "")
        else -> selected?.let { store.name(it) } ?: ""
    }
    BackHandler { if (!store.busy) { if (nested) { store.detailError = null; onPanel("contact") } else onClose() } }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(
            title, if (nested) cs.back else cs.close, onBack = { if (!store.busy) { if (nested) { store.detailError = null; onPanel("contact") } else onClose() } },
            // What only people who manage contacts may do: merge, block and delete.
            trailing = if (panel == "contact" && selected != null && canManage) {
                {
                    val ready = !store.detailLoading && !store.busy
                    Box {
                        Icon(Icons.Default.MoreVert, contentDescription = cs.moreActions, tint = if (ready) accent.color else palette.subtle, modifier = Modifier.size(44.dp).clickable(enabled = ready) { menu = true }.padding(10.dp))
                        AppMenu(menu, onDismiss = { menu = false }) {
                            fun pick(action: () -> Unit) { menu = false; store.detailError = null; action() }
                            AppMenuItem(cs.merge, Icons.Default.CallMerge) { pick { onPanel("merge") } }
                            if (selected.isBlocked) {
                                AppMenuItem(cs.unblock, Icons.Default.Block) { menu = false; scope.launch { store.unblock(server, session) } }
                                // A soft block can be taken further; the sheet says whether WhatsApp will accept it.
                                if (!selected.hardBlocked) AppMenuItem(cs.blockOnWhatsapp, Icons.Default.Block, danger = true) { pick { blocking = "upgrade" } }
                            } else {
                                AppMenuItem(cs.block, Icons.Default.Block, danger = true) { pick { blocking = "block" } }
                            }
                            AppMenuItem(cs.delete, Icons.Default.Delete, danger = true) { pick { deleting = true } }
                        }
                    }
                }
            } else null,
        )
        Line()
        when (panel) {
            "new", "edit" -> ContactEditor(if (panel == "edit") selected else null, store.fields, store.busy, store.detailError) { patch ->
                scope.launch { if (store.save(patch, panel == "new", server, session)) onPanel("contact") }
            }
            "tags" -> selected?.let { contact -> ContactTagsPicker(model, contact) { updated -> store.selected = updated; onPanel("contact") } }
            "start" -> selected?.let { contact -> StartConversation(model, contact, store.channels, store.history, onOpen) }
            "merge" -> selected?.let { contact -> ContactMergePicker(model, store, contact) { onPanel("contact") } }
            else -> selected?.let { contact ->
                Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                    store.detailError?.let { Box(Modifier.padding(bottom = 12.dp)) { ErrorNotice(it, cs.retry) { scope.launch { store.open(contact, server, session) } } } }
                    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Avatar(store.name(contact), 80.dp, 28.dp, 34)
                        Text(store.name(contact), color = palette.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        BlockedBadge(contact)
                        contact.phone?.takeIf { it.isNotEmpty() }?.let { phone ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(DialCodes.format(phone), color = palette.muted)
                                CopyButton(DialCodes.international(phone), cs.copyPhone, cs.copied)
                            }
                        }
                        contact.email?.trim()?.takeIf { it.isNotEmpty() }?.let { email ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(email, color = palette.muted, modifier = Modifier.weight(1f, fill = false))
                                CopyButton(email, cs.copyEmail, cs.copied)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionTile(cs.edit, Icons.Default.Edit, enabled = !store.detailLoading && !store.busy, Modifier.weight(1f)) {
                            store.detailError = null; onPanel("edit")
                            // The definitions can change while the card stays open; a save built on stale ones is refused.
                            scope.launch { store.loadFields(server, session) }
                        }
                        ActionTile(cs.start, Icons.Default.Chat, enabled = !store.detailLoading && !contact.phone.isNullOrEmpty() && store.channels.isNotEmpty(), Modifier.weight(1f)) { store.detailError = null; onPanel("start") }
                    }
                    if (contact.phone.isNullOrEmpty()) Text(cs.noPhone, color = palette.muted, fontSize = 13.sp)
                    if (!store.detailLoading && !contact.phone.isNullOrEmpty() && store.channels.isEmpty()) Text(cs.noLine, color = palette.muted, fontSize = 13.sp)
                    if (store.fields.isNotEmpty()) {
                        SectionTitle(cs.fieldsHeading, Modifier.padding(top = 24.dp, bottom = 12.dp))
                        val filled = store.fields.mapNotNull { field -> contact.attributes?.get(field.key)?.takeIf { it.isNotEmpty() }?.let { field to it } }
                        if (filled.isEmpty()) Text(cs.fieldsEmpty, color = palette.muted)
                        filled.forEach { (field, value) ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Text(field.label.ifEmpty { field.key }, color = palette.muted, fontSize = 12.sp)
                                Text(value, color = palette.ink)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(cs.tags, Modifier.weight(1f))
                        Text(cs.editTags, color = accent.color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.clickable(enabled = !store.detailLoading && !store.busy) { store.detailError = null; onPanel("tags") })
                    }
                    val tags = contact.tags ?: emptyList()
                    if (tags.isEmpty()) Text(cs.noTags, color = palette.muted)
                    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { tags.forEach { Chip(it.name, Theme.hex(it.color)) } }
                    SectionTitle(cs.notes, Modifier.padding(top = 24.dp, bottom = 12.dp))
                    Text(contact.notes.ifEmpty { cs.noNotes }, color = if (contact.notes.isEmpty()) palette.muted else palette.ink)
                    val range = store.historyRange
                    val context = LocalContext.current
                    // Hand-picked days are a draft until Apply: each of the two pickers alone would ask for a range nobody chose.
                    var customRange by remember(contact.id) { mutableStateOf(false) }
                    var draftFrom by remember(contact.id) { mutableStateOf(LocalDate.now().minusDays(29)) }
                    var draftTo by remember(contact.id) { mutableStateOf(LocalDate.now()) }
                    fun narrow(next: Pair<LocalDate, LocalDate>?) { customRange = false; scope.launch { store.narrowHistory(next, server, session) } }
                    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(cs.history, Modifier.weight(1f))
                        val presets = listOf("last7" to cs.last7, "last30" to cs.last30, "thisMonth" to cs.thisMonth, "lastMonth" to cs.lastMonth)
                        FilterMenu(
                            if (range == null) cs.dates else "${When.shortDate(range.first)} – ${When.shortDate(range.second)}", range != null, Modifier.width(if (range == null) 110.dp else 200.dp),
                            options = presets + ("custom" to cs.customDates) + if (range != null) listOf("" to cs.clearDates) else emptyList(),
                        ) { key ->
                            when (key) {
                                "" -> narrow(null)
                                // Custom starts from what is showing, and nothing is asked for until the days are applied.
                                "custom" -> { range?.let { draftFrom = it.first; draftTo = it.second }; customRange = true }
                                else -> narrow(Reports.preset(key))
                            }
                        }
                    }
                    if (customRange) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        DayButton(cs.from, draftFrom, Modifier.weight(1f)) { pickDay(context, draftFrom) { picked -> draftFrom = picked; draftTo = maxOf(picked, draftTo) } }
                        DayButton(cs.to, draftTo, Modifier.weight(1f)) { pickDay(context, draftTo) { picked -> draftTo = picked; draftFrom = minOf(picked, draftFrom) } }
                        Text(cs.applyDates, color = accent.color, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { narrow(draftFrom to draftTo) }.padding(horizontal = 6.dp, vertical = 10.dp))
                    }
                    if (store.detailLoading || store.historyLoading) ContactsSkeleton(Strings.current.inbox.loading, 2)
                    else if (store.history.isEmpty()) Text(if (range != null) cs.noHistoryInRange else cs.noHistory, color = palette.muted)
                    (if (store.historyLoading) emptyList() else store.history).forEach { conversation ->
                        Box(Modifier.padding(bottom = 12.dp).clickable { onOpen(conversation) }) {
                            Card {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val label = if (conversation.status == ConversationStatus.RESOLVED) cs.resolved else if (conversation.mode == ConversationMode.AI) cs.ai else cs.human
                                    Text(label, color = if (conversation.status == ConversationStatus.RESOLVED) palette.muted else accent.color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(accent.tint(0.08f)).padding(horizontal = 9.dp, vertical = 5.dp))
                                    Spacer(Modifier.weight(1f))
                                    Text(When.shortDate(conversation.createdAt), color = palette.muted, fontSize = 12.sp)
                                }
                                Text(conversation.preview.ifEmpty { cs.noMessages }, color = palette.ink, maxLines = 2)
                                Text(Conversations.channelLabel(conversation.channel), color = palette.muted, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(30.dp))
                }
            }
        }
    }
    if (deleting && selected != null) {
        TypedConfirmationSheet(
            title = cs.deleteTitle.replace("{name}", store.name(selected)), detail = null,
            warning = cs.deleteWarning.replace("{count}", selected.conversationCount.toString()), prompt = cs.deleteTypeName, word = cs.deleteWord,
            confirmLabel = cs.deleteConfirm, closeLabel = cs.close, busy = store.busy, error = store.detailError, onClose = { deleting = false },
        ) { scope.launch { if (store.delete(server, session)) { deleting = false; onClose() } } }
    }
    if (blocking.isNotEmpty() && selected != null) {
        BlockContactSheet(server, session, selected.id, store.name(selected), upgrade = blocking == "upgrade", onExpired = { model.expireSession() }, onClose = { blocking = "" }) { updated ->
            blocking = ""
            store.adopt(updated)
            // Blocking moves the contact's open cases out of the inbox, so its history is read again.
            scope.launch { store.open(updated, server, session) }
        }
    }
}

@Composable
private fun ActionTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    Column(
        modifier.height(84.dp).clip(RoundedCornerShape(14.dp)).background(accent.tint()).clickable(enabled = enabled, onClick = onClick).padding(12.dp)
            .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = accent.color, modifier = Modifier.size(22.dp))
        Text(label, color = accent.color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Create or edit a contact's name, phone, email, notes and the custom fields the client defined. */
@Composable
private fun ContactEditor(contact: Contact?, fields: List<ContactField>, busy: Boolean, serverError: String?, onSave: (ContactUpdate) -> Unit) {
    val cs = ContactsStrings.current
    val palette = LocalAccent.current.palette
    var name by remember { mutableStateOf(contact?.name ?: "") }
    var phone by remember { mutableStateOf((contact?.phone ?: "").filter { it.isDigit() }) }
    var email by remember { mutableStateOf(contact?.email ?: "") }
    var notes by remember { mutableStateOf(contact?.notes ?: "") }
    var attributes by remember { mutableStateOf(contact?.attributes ?: emptyMap()) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(cs.name)
        FormTextField(name, { name = it }, enabled = !busy)
        FieldLabel(cs.phone)
        PhoneField(phone, enabled = !busy, searchPlaceholder = cs.search) { phone = it }
        FieldLabel(cs.email)
        FormTextField(email, { email = it }, enabled = !busy, keyboard = KeyboardType.Email)
        fields.forEach { field ->
            FieldLabel(field.label.ifEmpty { field.key })
            FormTextField(attributes[field.key] ?: "", { attributes = attributes + (field.key to it) }, enabled = !busy, keyboard = fieldKeyboard(field.kind))
        }
        FieldLabel(cs.notes)
        FormTextField(notes, { notes = it }, multiline = true, enabled = !busy)
        Text(cs.notesHint, color = palette.muted, fontSize = 12.sp)
        (error ?: serverError)?.let { Text(it, color = palette.danger) }
        Spacer(Modifier.height(14.dp))
        PrimaryButton(cs.save, busy = busy) {
            val digits = phone.filter { it.isDigit() }
            val trimmedPhone = phone.trim()
            // Existing web contacts can have no phone; editing notes must still work.
            if ((contact == null || !contact.phone.isNullOrEmpty() || trimmedPhone.isNotEmpty()) && (digits.length < 7 || digits.length > 15)) { error = cs.invalidPhone; return@PrimaryButton }
            val trimmedEmail = email.trim()
            if (trimmedEmail.isNotEmpty() && !Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(trimmedEmail)) { error = cs.invalidEmail; return@PrimaryButton }
            error = null
            onSave(ContactUpdate(name.trim(), trimmedPhone.ifEmpty { null }, trimmedEmail.ifEmpty { null }, clearEmail = trimmedEmail.isEmpty(), notes = notes.trim(), attributes = ContactField.payload(fields, attributes, contact?.attributes ?: emptyMap())))
        }
    }
}

/** The keyboard a custom field's kind asks for. */
fun fieldKeyboard(kind: String): KeyboardType = when (kind) {
    "number" -> KeyboardType.Number
    "email" -> KeyboardType.Email
    "phone" -> KeyboardType.Phone
    else -> KeyboardType.Text
}

/** Picks the contact that stays when two profiles are the same person. */
@Composable
private fun ContactMergePicker(model: AppModel, store: ContactsStore, contact: Contact, onMerged: () -> Unit) {
    val cs = ContactsStrings.current
    val palette = LocalAccent.current.palette
    val session = model.session ?: return
    val server = model.server
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<Contact>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var primary by remember { mutableStateOf<Contact?>(null) }
    LaunchedEffect(search.trim()) {
        if (search.isNotBlank()) delay(300)
        loading = true
        try {
            // One more than is shown, so leaving this contact out still fills the list.
            candidates = PortalApi.contacts(server, session, search.trim().ifEmpty { null }, MERGE_CANDIDATES + 1, 0).filter { it.id != contact.id }.take(MERGE_CANDIDATES)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (e is ApiException && e.isUnauthorized) model.expireSession(); candidates = emptyList() }
        loading = false
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(cs.mergeDescription, color = palette.muted, fontSize = 14.sp)
        FieldLabel(cs.mergePrimaryLabel)
        SearchField(search, cs.search, { search = it })
        if (loading && candidates.isEmpty()) ContactsSkeleton(Strings.current.inbox.loading, 3)
        else if (candidates.isEmpty()) Text(cs.mergeNoCandidates, color = palette.muted)
        candidates.forEach { row ->
            ChoiceRow(store.name(row), listOfNotNull(row.phone?.let { DialCodes.format(it) }, row.email).filter { it.isNotEmpty() }.joinToString(" · "), selected = primary?.id == row.id, enabled = !store.busy) { primary = row }
        }
        primary?.let { kept ->
            Text(cs.mergeWarning.replace("{merged}", store.name(contact)).replace("{primary}", store.name(kept)), color = palette.danger, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        }
        store.detailError?.let { Text(it, color = palette.danger) }
        Spacer(Modifier.height(12.dp))
        PrimaryButton(cs.mergeConfirm, enabled = primary != null, busy = store.busy) {
            val kept = primary ?: return@PrimaryButton
            scope.launch { if (store.merge(kept, server, session)) onMerged() }
        }
    }
}

private const val MERGE_CANDIDATES = 8

/** Pick which of the workspace's tags this contact carries. */
@Composable
private fun ContactTagsPicker(model: AppModel, contact: Contact, onSaved: (Contact) -> Unit) {
    val cs = ContactsStrings.current
    val palette = LocalAccent.current.palette
    val session = model.session ?: return
    val server = model.server
    var all by remember { mutableStateOf<List<ContactTag>>(emptyList()) }
    var chosen by remember { mutableStateOf(contact.tags?.map { it.id }?.toSet() ?: emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { all = runCatching { PortalApi.tags(server, session) }.getOrDefault(emptyList()); loading = false }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (loading) ContactsSkeleton(Strings.current.inbox.loading, 4)
        else if (all.isEmpty()) Text(cs.noTagsDefined, color = palette.muted)
        all.forEach { tag -> ChoiceRow(tag.name, null, tag.id in chosen, checkbox = true, enabled = !busy) { chosen = if (tag.id in chosen) chosen - tag.id else chosen + tag.id } }
        error?.let { Text(it, color = palette.danger) }
        Spacer(Modifier.height(12.dp))
        PrimaryButton(cs.done, busy = busy, enabled = !loading) {
            scope.launch {
                busy = true; error = null
                try { onSaved(PortalApi.setContactTags(server, session, contact.id, chosen.toList())) }
                catch (f: ApiException) { if (f.isUnauthorized) model.expireSession(); error = f.message } catch (f: Exception) { error = cs.saveFailed }
                busy = false
            }
        }
    }
}

/** Reaching out first: a free message on the bridge, an approved template on WhatsApp Business. */
@Composable
private fun StartConversation(model: AppModel, contact: Contact, channels: List<PortalChannel>, history: List<Conversation>, onOpen: (Conversation) -> Unit) {
    val cs = ContactsStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    // The line is kept by its id: a business can have several on one channel, and the server sends from the one named.
    var lineId by remember { mutableStateOf(channels.firstOrNull()?.listId ?: "") }
    val line = channels.firstOrNull { it.listId == lineId }
    val channel = line?.channel ?: ""
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var templates by remember { mutableStateOf<List<Template>?>(null) }
    var draft by remember { mutableStateOf<TemplateSendDraft?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val approved = channel == "whatsapp_cloud"
    val existing = line?.let { chosen -> history.firstOrNull { it.status == ConversationStatus.OPEN && Conversations.runsOn(it, chosen, channels) } }
    val values = remember(contact) { TemplateContactValues(contact.name ?: "", contact.phone?.filter { it.isDigit() } ?: "", contact.email ?: "", session.userName) }

    fun send(start: ConversationStart) {
        scope.launch {
            busy = true; error = null
            try { onOpen(PortalApi.startConversation(server, session, contact.id, start).summary) }
            catch (f: CancellationException) { throw f }
            catch (f: ApiException) { if (f.isUnauthorized) model.expireSession(); error = f.message } catch (f: Exception) { error = cs.sendFailed }
            busy = false
        }
    }
    // Only a line that needs a template loads them, and only once it is the one chosen.
    LaunchedEffect(approved, attempt) {
        if (!approved || templates != null) return@LaunchedEffect
        error = null
        try { templates = PortalApi.templates(server, session).filter { it.status == "APPROVED" } }
        catch (f: CancellationException) { throw f }
        catch (f: ApiException) { if (f.isUnauthorized) model.expireSession(); error = f.message } catch (f: Exception) { error = cs.loadFailed }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FieldLabel(cs.chooseLine)
        channels.forEach { option ->
            ChoiceRow(
                if (option.channel == "whatsapp_cloud") "WhatsApp Business" else "WhatsApp",
                listOfNotNull(option.label, option.displayName, option.phoneNumber).filter { it.isNotBlank() }.joinToString(" · "),
                lineId == option.listId, enabled = !busy,
            ) { lineId = option.listId; error = null }
        }
        when {
            existing != null -> {
                Text(cs.existing, color = palette.muted, fontSize = 13.sp)
                Text(cs.open, color = accent.color, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { onOpen(existing) }.padding(vertical = 10.dp))
            }
            approved -> {
                val list = templates
                val chosen = draft
                Text(cs.templateHint, color = palette.muted, fontSize = 13.sp)
                when {
                    list == null && error == null -> ContactsSkeleton(Strings.current.inbox.loading, 3)
                    list == null -> error?.let { ErrorNotice(it, cs.retry) { attempt += 1 } }
                    list.isEmpty() -> Text(ChatStrings.current.noTemplates, color = palette.muted)
                    // Once one is chosen the others fold away, so its form is not below a long list; tapping it brings them back.
                    chosen != null -> ChoiceRow("${chosen.template.name} · ${chosen.template.language}", null, selected = true, enabled = !busy) { draft = null }
                    else -> list.forEach { item -> ChoiceRow("${item.name} · ${item.language}", item.body, selected = false, enabled = !busy, subtitleLines = 2) { draft = TemplateSendDraft(item, values) } }
                }
                if (list != null && chosen != null) {
                    TemplateSendForm(chosen, enabled = !busy)
                    error?.let { Text(it, color = palette.danger) }
                    Spacer(Modifier.height(12.dp))
                    PrimaryButton(ChatStrings.current.sendTemplate, enabled = chosen.isComplete, busy = busy) { send(ConversationStart("whatsapp_cloud", channelId = line?.id, template = chosen.payload)) }
                }
            }
            else -> {
                Text(cs.startHint, color = palette.muted, fontSize = 13.sp)
                FieldLabel(cs.message)
                FormTextField(message, { message = it }, multiline = true, enabled = !busy)
                error?.let { Text(it, color = palette.danger) }
                Spacer(Modifier.height(12.dp))
                PrimaryButton(cs.send, enabled = message.isNotBlank(), busy = busy) { send(ConversationStart("whatsapp", channelId = line?.id, text = message.trim())) }
            }
        }
    }
}
