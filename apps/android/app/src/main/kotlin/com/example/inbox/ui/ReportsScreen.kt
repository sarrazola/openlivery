package com.example.inbox.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.AppModel
import com.example.inbox.api.ApiException
import com.example.inbox.api.PortalApi
import com.example.inbox.api.PortalMember
import com.example.inbox.api.PortalReport
import com.example.inbox.api.ReportConversation
import com.example.inbox.api.ReportConversationPage
import com.example.inbox.api.Team
import com.example.inbox.localization.WorkspaceStrings
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.Reports
import com.example.inbox.rules.When
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

val teamChannels = listOf("whatsapp", "whatsapp_cloud", "instagram", "messenger", "telegram", "widget")
// Calls are reported like any channel, though no team can be given them.
private val reportChannels = teamChannels + "phone"

/**
 * What the reports tab is showing, kept while another tab or a thread opened
 * from its list is on screen, so coming back finds the same report, the same
 * filters and the rows already paged in.
 */
class ReportsStore {
    /** What the conversations list is narrowed by; an answer for another one is not shown. */
    data class ListQuery(val range: PortalApi.ReportFilters, val status: String, val mode: String, val search: String)

    // 0 stands for the hand-picked range.
    var days by mutableIntStateOf(7)
    var customFrom by mutableStateOf(LocalDate.now().minusDays(6))
    var customTo by mutableStateOf(LocalDate.now())
    var conversationsTab by mutableStateOf(false)
    var channel by mutableStateOf("")
    var team by mutableStateOf("")
    var agent by mutableStateOf("")
    var teams by mutableStateOf<List<Team>>(emptyList())
    var members by mutableStateOf<List<PortalMember>>(emptyList())
    var report by mutableStateOf<PortalReport?>(null)
    /** The filters `report` answers. */
    var reportRange: PortalApi.ReportFilters? = null
    var loading by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    val scroll = ScrollState(0)

    var status by mutableStateOf("")
    var mode by mutableStateOf("")
    var typed by mutableStateOf("")
    var search by mutableStateOf("")
    var rows by mutableStateOf<List<ReportConversation>>(emptyList())
    var total by mutableIntStateOf(0)
    /** The query `rows` answers. */
    var listQuery: ListQuery? = null
    var listLoading by mutableStateOf(true)
    var listError by mutableStateOf<String?>(null)
}

/** Operational reports, for the people whose role may see them. */
@Composable
fun ReportsScreen(model: AppModel, store: ReportsStore) {
    val s = WorkspaceStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    var days by store::days
    var customFrom by store::customFrom
    var customTo by store::customTo
    var conversationsTab by store::conversationsTab
    var channel by store::channel
    var team by store::team
    var agent by store::agent
    var teams by store::teams
    var members by store::members
    var report by store::report
    var loading by store::loading
    var error by store::error
    var reload by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val range = (if (days == 0) Reports.range(customFrom, customTo) else Reports.range(days))
        .copy(channel = channel.ifEmpty { null }, teamId = team.ifEmpty { null }, assigneeId = agent.ifEmpty { null })

    if (!session.has("reports.view")) {
        PlaceholderScreen(s.reports, s.noAccess)
        return
    }

    LaunchedEffect(Unit) {
        teams = runCatching { PortalApi.teams(server, session) }.getOrDefault(emptyList())
        members = runCatching { PortalApi.members(server, session) }.getOrDefault(emptyList())
    }
    // The summary is only read while its tab is the one showing.
    LaunchedEffect(range, conversationsTab, reload) {
        if (conversationsTab) return@LaunchedEffect
        // Coming back to the report that was showing draws it at once and reads it again behind.
        if (report == null || store.reportRange != range) { loading = true; report = null }
        error = null
        try {
            report = PortalApi.report(server, session, range)
            store.reportRange = range
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: ApiException) {
            if (failure.isUnauthorized) model.expireSession()
            error = failure.message
        } catch (failure: Exception) {
            error = s.loadFailed
        }
        loading = false
    }

    fun pickDay(current: LocalDate, onPick: (LocalDate) -> Unit) = pickDay(context, current, onPick)

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(store.scroll).padding(horizontal = 18.dp)) {
        Text(s.reports, color = palette.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text(s.reportsSubtitle, color = palette.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 14.dp))
        Segments(listOf(false to s.summaryTab, true to s.conversationsTab), conversationsTab) { conversationsTab = it }
        Spacer(Modifier.height(10.dp))
        Segments(listOf(7 to s.days7, 30 to s.days30, 90 to s.days90, 0 to s.custom), days) { days = it }
        if (days == 0) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DayButton(s.from, customFrom, Modifier.weight(1f)) { pickDay(customFrom) { picked -> Reports.customRange(picked, customTo, movedFrom = true).let { customFrom = it.first; customTo = it.second } } }
            DayButton(s.to, customTo, Modifier.weight(1f)) { pickDay(customTo) { picked -> Reports.customRange(customFrom, picked, movedFrom = false).let { customFrom = it.first; customTo = it.second } } }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterMenu(if (channel.isEmpty()) s.channels else Conversations.channelName(channel), channel.isNotEmpty(), Modifier.weight(1f),
                options = listOf("" to s.allChannels) + reportChannels.map { it to Conversations.channelName(it) }) { channel = it }
            if (teams.isNotEmpty()) {
                FilterMenu(if (team.isEmpty()) s.teams else teams.firstOrNull { it.id == team }?.name ?: s.teams, team.isNotEmpty(), Modifier.weight(1f),
                    options = listOf("" to s.allTeams) + teams.map { it.id to it.name }) { team = it }
            }
        }
        if (members.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            FilterMenu(if (agent.isEmpty()) s.agents else members.firstOrNull { it.id == agent }?.let { it.name.ifEmpty { it.email } } ?: s.agents, agent.isNotEmpty(), Modifier.weight(1f),
                options = listOf("" to s.allAgents) + members.map { it.id to it.name.ifEmpty { it.email } }) { agent = it }
        }
        Text("${Reports.dayLabel(range.from)} – ${Reports.dayLabel(range.to)} · ${Reports.utcLabel(range.tzOffset)}", color = palette.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
        if (conversationsTab) {
            ReportConversations(model, store, range)
            return@Column
        }
        error?.let { ErrorNotice(it, s.retry) { reload += 1 } }
        if (loading) {
            Sheen(com.example.inbox.localization.Strings.current.inbox.loading) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { SkeletonBlock(height = 94.dp, radius = 16.dp); } }
                }
            }
        } else report?.let { r ->
            val metrics = listOf(
                s.started to r.started.toString(), s.resolved to r.resolved.toString(), s.openNow to r.openNow.toString(), s.agentsOnline to r.agentsOnline.toString(),
                s.inbound to r.inboundMessages.toString(), s.humanReplies to r.humanReplies.toString(), s.aiReplies to r.aiReplies.toString(), s.activeContacts to r.activeContacts.toString(),
                s.firstReply to Reports.duration(r.avgFirstReplySeconds, s), s.resolutionTime to Reports.duration(r.avgResolutionSeconds, s),
            )
            metrics.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (label, value) ->
                        Column(Modifier.weight(1f).height(94.dp).clip(RoundedCornerShape(16.dp)).background(palette.raised).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(value, color = palette.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(label, color = palette.muted, fontSize = 12.sp)
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text(s.currentHint, color = palette.muted, fontSize = 12.sp)
            Text(s.averageHint, color = palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            SectionTitle(s.daily, Modifier.padding(top = 24.dp, bottom = 10.dp))
            if (r.started == 0 && r.resolved == 0) Text(s.noActivity, color = palette.muted, fontSize = 14.sp)
            else DailyBars(r, accent.color, Theme.onlineGreen)
            SectionTitle(s.channelActivity, Modifier.padding(top = 24.dp, bottom = 6.dp))
            if (r.byChannel.isEmpty()) Text(s.noActivity, color = palette.muted)
            r.byChannel.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(Conversations.channelName(row.channel), color = palette.ink, modifier = Modifier.weight(1f))
                    Text(row.started.toString(), color = accent.color, fontWeight = FontWeight.SemiBold)
                }
                Line()
            }
            SectionTitle(s.teamActivity, Modifier.padding(top = 24.dp, bottom = 10.dp))
            r.byAgent.forEach { member ->
                Box(Modifier.padding(bottom = 10.dp)) {
                    Card {
                        Text(member.name.ifEmpty { s.people }, color = palette.ink, fontWeight = FontWeight.SemiBold)
                        Text("${s.replies}: ${member.replies} · ${s.assigned}: ${member.assigned} · ${s.openNow}: ${member.openNow}", color = palette.muted, fontSize = 12.sp)
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}

@Composable
private fun DailyBars(report: PortalReport, started: androidx.compose.ui.graphics.Color, resolved: androidx.compose.ui.graphics.Color) {
    val s = WorkspaceStrings.current
    val palette = LocalAccent.current.palette
    val days = report.byDay
    val max = (days.maxOfOrNull { maxOf(it.started, it.resolved) } ?: 1).coerceAtLeast(1)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.raised).padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { CircleDot(started, 8.dp); Text(s.started, color = palette.muted, fontSize = 12.sp) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { CircleDot(resolved, 8.dp); Text(s.resolved, color = palette.muted, fontSize = 12.sp) }
        }
        Canvas(Modifier.fillMaxWidth().height(200.dp).padding(top = 12.dp)) {
            if (days.isEmpty()) return@Canvas
            val slot = size.width / days.size
            val bar = (slot * 0.36f).coerceAtMost(22f * density)
            days.forEachIndexed { index, day ->
                val x = index * slot + slot / 2
                val hs = size.height * day.started / max
                val hr = size.height * day.resolved / max
                drawRoundRect(started, Offset(x - bar - 1f, size.height - hs), Size(bar, hs), androidx.compose.ui.geometry.CornerRadius(3f))
                drawRoundRect(resolved, Offset(x + 1f, size.height - hr), Size(bar, hr), androidx.compose.ui.geometry.CornerRadius(3f))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            days.firstOrNull()?.let { Text(Reports.dayLabel(it.date), color = palette.muted, fontSize = 11.sp) }
            days.lastOrNull()?.takeIf { days.size > 1 }?.let { Text(Reports.dayLabel(it.date), color = palette.muted, fontSize = 11.sp) }
        }
    }
}

/** A segmented choice: one of a few values, all in view. */
@Composable
private fun <T> Segments(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    val palette = LocalAccent.current.palette
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.canvas).padding(3.dp)) {
        options.forEach { (value, label) ->
            Box(
                Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(8.dp)).background(if (selected == value) palette.surface else androidx.compose.ui.graphics.Color.Transparent).clickable { onPick(value) },
                contentAlignment = Alignment.Center,
            ) { Text(label, color = palette.ink, fontSize = 14.sp, maxLines = 1, fontWeight = if (selected == value) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

/** The system's date dialog, which never offers a day after today. */
fun pickDay(context: Context, current: LocalDate, onPick: (LocalDate) -> Unit) {
    DatePickerDialog(context, { _, year, month, day -> onPick(LocalDate.of(year, month + 1, day)) }, current.year, current.monthValue - 1, current.dayOfMonth)
        .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
}

@Composable
fun DayButton(label: String, day: LocalDate, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = LocalAccent.current
    val palette = accent.palette
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(palette.canvas).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, color = palette.muted, fontSize = 11.sp)
        Text(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())), color = accent.color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** How many rows the list asks for at a time, and the most the route gives at once. */
private const val PAGE = 50
private const val MAX_PAGE = 200

/** The conversations that started in the range, one row each; a row opens its thread. */
@Composable
private fun ReportConversations(model: AppModel, store: ReportsStore, range: PortalApi.ReportFilters) {
    val s = WorkspaceStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val scope = rememberCoroutineScope()
    var status by store::status
    var mode by store::mode
    var typed by store::typed
    var search by store::search
    var rows by store::rows
    var total by store::total
    var loading by store::listLoading
    var loadingMore by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<String?>(null) }
    var error by store::listError
    var reload by remember { mutableIntStateOf(0) }
    val query = ReportsStore.ListQuery(range, status, mode, search)
    val current by rememberUpdatedState(query)

    suspend fun page(asked: ReportsStore.ListQuery, offset: Int, limit: Int = PAGE): ReportConversationPage? = try {
        PortalApi.reportConversations(server, session, asked.range, PortalApi.ReportListFilters(asked.status.ifEmpty { null }, asked.mode.ifEmpty { null }, asked.search, limit = limit, offset = offset))
    } catch (failure: CancellationException) {
        throw failure
    } catch (failure: ApiException) {
        if (failure.isUnauthorized) model.expireSession()
        if (asked == current) error = failure.message
        null
    } catch (failure: Exception) {
        if (asked == current) error = s.loadFailed
        null
    }

    // Typing waits a moment before it becomes a request.
    LaunchedEffect(typed) { if (typed != search) { delay(300); search = typed } }
    LaunchedEffect(query, reload) {
        // Coming back to the list that was showing draws its rows at once and reads as many again behind.
        val shown = store.listQuery == query && rows.isNotEmpty()
        if (!shown) loading = true
        error = null
        val first = page(query, 0, if (shown) rows.size.coerceIn(PAGE, MAX_PAGE) else PAGE)
        if (first != null || !shown) { rows = first?.items ?: emptyList(); total = first?.total ?: 0 }
        store.listQuery = query
        loading = false
    }

    SearchField(typed, s.searchConversations, { typed = it })
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val statuses = listOf("" to s.anyStatus, "open" to s.statusOpen, "resolved" to s.statusResolved)
        val modes = listOf("" to s.anyMode, "ai" to s.modeAi, "human" to s.modePerson)
        FilterMenu(statuses.first { it.first == status }.second, status.isNotEmpty(), Modifier.weight(1f), options = statuses) { status = it }
        FilterMenu(modes.first { it.first == mode }.second, mode.isNotEmpty(), Modifier.weight(1f), options = modes) { mode = it }
    }
    error?.let { ErrorNotice(it, s.retry) { reload += 1 } }
    when {
        loading -> ContactsSkeleton(com.example.inbox.localization.Strings.current.inbox.loading, 5)
        rows.isEmpty() && error == null -> Column(Modifier.fillMaxWidth().padding(vertical = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(s.noRows, color = palette.ink, fontWeight = FontWeight.SemiBold)
            Text(s.noRowsHint, color = palette.muted, fontSize = 13.sp)
        }
        else -> {
            if (rows.isNotEmpty()) Text(s.total.replace("{count}", total.toString()), color = palette.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
            rows.forEach { row ->
                Column(
                    Modifier.fillMaxWidth().clickable(enabled = opening == null) {
                        scope.launch {
                            opening = row.id; error = null
                            // The list carries no thread, so the row is read in full before it opens.
                            try { model.openConversation(PortalApi.conversation(server, session, row.id).summary) }
                            catch (failure: CancellationException) { throw failure }
                            catch (failure: ApiException) { if (failure.isUnauthorized) model.expireSession(); error = failure.message }
                            catch (failure: Exception) { error = s.openFailed }
                            opening = null
                        }
                    }.padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.contactName?.takeIf { it.isNotEmpty() } ?: row.contactPhone?.takeIf { it.isNotEmpty() } ?: s.unknownContact, color = palette.ink, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                        Text(When.rowLabel(row.createdAt), color = palette.muted, fontSize = 12.sp)
                    }
                    val resolved = row.status == "resolved"
                    Text(
                        listOf(Conversations.channelName(row.channel), if (resolved) s.statusResolved else s.statusOpen, row.assigneeName?.takeIf { it.isNotEmpty() } ?: if (row.mode == "ai") s.modeAi else s.unassignedRow).joinToString(" · "),
                        color = if (resolved) palette.muted else accent.color, fontSize = 13.sp, maxLines = 1,
                    )
                    Text("${s.firstReplyShort}: ${Reports.duration(row.firstReplyS, s)} · ${s.resolutionShort}: ${Reports.duration(row.resolutionS, s)}", color = palette.muted, fontSize = 12.sp, maxLines = 1)
                }
                Line()
            }
            if (rows.size < total) Text(
                if (loadingMore) com.example.inbox.localization.Strings.current.inbox.loading else s.loadMore, color = accent.color, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().clickable(enabled = !loadingMore) {
                    scope.launch {
                        loadingMore = true
                        val asked = query
                        val more = page(asked, rows.size)
                        // The filters may have changed while this page was on its way: its rows belong to the list that was left.
                        if (more != null && asked == current) { rows = rows + more.items.filter { item -> rows.none { it.id == item.id } }; total = more.total }
                        loadingMore = false
                    }
                }.padding(vertical = 14.dp),
                textAlign = TextAlign.Center,
            )
        }
    }
    Spacer(Modifier.height(30.dp))
}

/** A dropdown that reads as a filter chip, filled when a value is chosen. */
@Composable
fun FilterMenu(label: String, active: Boolean, modifier: Modifier = Modifier, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val accent = LocalAccent.current
    val palette = accent.palette
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(19.dp)).background(if (active) accent.tint() else palette.canvas).clickable { open = true }.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (active) accent.color else palette.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            Text("▾", color = if (active) accent.color else palette.ink, fontSize = 12.sp)
        }
        AppMenu(open, onDismiss = { open = false }) {
            options.forEach { (value, text) -> AppMenuItem(text) { onPick(value); open = false } }
        }
    }
    Spacer(Modifier.width(0.dp))
}
