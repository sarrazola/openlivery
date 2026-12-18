import SwiftUI

/// The conversations behind the report's figures, one row each.
///
/// The web shows them as a table with a column picker; a phone gets the same
/// rows as cards, with the same filters and the same order, newest first.
struct ReportConversationsPanel: View {
    let server: String
    let session: Session
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent
    @State private var store = ReportConversationsStore()
    /// 1 is today and 0 a range picked by hand.
    @State private var days = 7
    @State private var fromDate = Calendar.current.date(byAdding: .day, value: -29, to: Date()) ?? Date()
    @State private var toDate = Date()
    @State private var status = ""
    @State private var mode = ""
    @State private var channel = ""
    @State private var assignee = ""
    @State private var team = ""
    @State private var search = ""
    /// The search as last sent, a moment behind what is being typed.
    @State private var query = ""
    @State private var teams: [Team] = []
    @State private var members: [PortalMember] = []
    @State private var reload = 0

    private var filters: PortalAPI.ReportConversationFilters {
        var filters = Reports.conversationFilters(days == 0 ? Reports.range(from: fromDate, to: toDate) : Reports.range(days: days))
        filters.status = status
        filters.mode = mode
        filters.channel = channel
        filters.assigneeId = assignee
        filters.teamId = team
        filters.search = query
        return filters
    }

    var body: some View {
        let s = WorkspaceStrings.current
        let filters = self.filters
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                Picker("", selection: $days) {
                    Text(s.today).tag(1)
                    Text(s.days7).tag(7)
                    Text(s.days30).tag(30)
                    Text(s.custom).tag(0)
                }
                .pickerStyle(.segmented)
                if days == 0 {
                    HStack(spacing: 10) {
                        DatePicker(s.from, selection: $fromDate, in: ...Date(), displayedComponents: .date).labelsHidden()
                        Text("–").foregroundStyle(accent.palette.muted)
                        DatePicker(s.to, selection: $toDate, in: fromDate...Date(), displayedComponents: .date).labelsHidden()
                        Spacer(minLength: 0)
                    }
                    .tint(accent.color)
                }
                LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible())], spacing: 10) {
                    FilterMenu(label: status.isEmpty ? s.anyStatus : status == "open" ? s.statusOpen : s.statusResolved, symbol: "checkmark.circle", active: !status.isEmpty) {
                        Button(s.anyStatus) { status = "" }
                        Button(s.statusOpen) { status = "open" }
                        Button(s.statusResolved) { status = "resolved" }
                    }
                    FilterMenu(label: mode.isEmpty ? s.handledByAny : mode == "ai" ? s.handledByAI : s.handledByPerson, symbol: "sparkles", active: !mode.isEmpty) {
                        Button(s.handledByAny) { mode = "" }
                        Button(s.handledByAI) { mode = "ai" }
                        Button(s.handledByPerson) { mode = "human" }
                    }
                    FilterMenu(label: channel.isEmpty ? s.allChannels : Conversations.channelName(channel), symbol: "bubble.left.and.bubble.right", active: !channel.isEmpty) {
                        Button(s.allChannels) { channel = "" }
                        ForEach(TeamEditor.channels, id: \.self) { value in Button(Conversations.channelName(value)) { channel = value } }
                    }
                    if !members.isEmpty {
                        FilterMenu(label: members.first { $0.id == assignee }.map(Reports.memberName) ?? s.anyone, symbol: "person", active: !assignee.isEmpty) {
                            Button(s.anyone) { assignee = "" }
                            ForEach(members) { row in Button(Reports.memberName(row)) { assignee = row.id } }
                        }
                    }
                    if !teams.isEmpty {
                        FilterMenu(label: teams.first { $0.id == team }?.name ?? s.allTeams, symbol: "person.3", active: !team.isEmpty) {
                            Button(s.allTeams) { team = "" }
                            ForEach(teams) { row in Button(row.name) { team = row.id } }
                        }
                    }
                }
                SearchField(text: $search, placeholder: s.searchConversations)
                if let error = store.error { ErrorNotice(message: error, retryLabel: s.retry, retry: { reload += 1 }, dismiss: { store.error = nil }) }
                if store.loading {
                    ProgressView().tint(accent.color).frame(maxWidth: .infinity).padding(30)
                } else if store.rows.isEmpty {
                    if store.error == nil {
                        VStack(spacing: 8) {
                            Image(systemName: "text.bubble").font(.system(size: 30)).foregroundStyle(accent.palette.subtle)
                            Text(s.noMatches).font(.subheadline.weight(.semibold)).foregroundStyle(accent.palette.ink).multilineTextAlignment(.center)
                            Text(s.noMatchesHint).font(.footnote).foregroundStyle(accent.palette.muted).multilineTextAlignment(.center)
                        }
                        .frame(maxWidth: .infinity).padding(30)
                    }
                } else {
                    Text(Reports.shownOf(s.shownOf, shown: store.rows.count, total: store.total)).font(.caption).foregroundStyle(accent.palette.muted)
                    ForEach(store.rows) { row in
                        Button { open(row) } label: { ReportConversationCard(row: row, opening: store.opening == row.id) }
                            .buttonStyle(.plain)
                            .disabled(store.opening != nil)
                    }
                    if store.rows.count < store.total {
                        ActionRow(label: store.loadingMore ? Strings.current.inbox.loadingMore : s.loadMore, disabled: store.loadingMore) {
                            Task { await store.loadMore(server, session, filters) }
                        }
                    }
                }
            }
            .padding(20)
        }
        .scrollDismissesKeyboard(.immediately)
        .refreshable { reload += 1 }
        .task {
            store.onExpired = { model.expireSession() }
            if teams.isEmpty { teams = (try? await PortalAPI.teams(server, session)) ?? [] }
            if members.isEmpty { members = (try? await PortalAPI.members(server, session)) ?? [] }
        }
        .task(id: search) {
            // Wait for a pause in the typing before asking the server again.
            try? await Task.sleep(for: .milliseconds(350))
            if !Task.isCancelled { query = search.trimmingCharacters(in: .whitespacesAndNewlines) }
        }
        .task(id: "\(PortalAPI.reportConversationsQuery(filters))|\(reload)") {
            await store.load(server, session, filters)
        }
    }

    /// The list row carries no messages or reply window, so the thread opens from the conversation itself.
    private func open(_ row: ConversationReportRow) {
        Task {
            if let conversation = await store.conversation(server, session, id: row.id) { model.openConversation(conversation) }
        }
    }
}

/// One conversation of the reports list: who, where, how it was handled and how long it took.
struct ReportConversationCard: View {
    let row: ConversationReportRow
    let opening: Bool
    @Environment(\.accent) private var accent

    var body: some View {
        let s = WorkspaceStrings.current
        let resolved = row.status == "resolved"
        let name = (row.contactName ?? "").isEmpty ? s.unknownContact : row.contactName!
        let handled = [row.mode == "human" ? s.handledByPerson : s.handledByAI, row.assigneeName, row.teamName].compactMap { $0 }.filter { !$0.isEmpty }
        Card {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(name).font(.body.weight(.semibold)).foregroundStyle(accent.palette.ink).lineLimit(1)
                Spacer(minLength: 4)
                if opening { ProgressView().controlSize(.small).tint(accent.color) }
                Text(started(row.createdAt)).font(.caption2).foregroundStyle(accent.palette.muted)
            }
            HStack(spacing: 6) {
                Text(resolved ? s.statusResolved : s.statusOpen).font(.caption2.weight(.semibold))
                    .foregroundStyle(resolved ? Theme.resolvedGreen : accent.color)
                    .padding(.horizontal, 7).padding(.vertical, 3)
                    .background((resolved ? Theme.resolvedGreen : accent.color).opacity(0.10), in: Capsule())
                Text([Conversations.channelLabel(row.channel), row.contactPhone.map { DialCodes.format($0) }].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "))
                    .font(.caption).foregroundStyle(accent.palette.muted).lineLimit(1)
            }
            Text("\(s.handledBy): \(handled.joined(separator: " · "))").font(.caption).foregroundStyle(accent.palette.muted).lineLimit(1)
            Text("\(s.rowFirstReply): \(Reports.compactDuration(row.firstReplyS, s)) · \(s.rowResolution): \(Reports.compactDuration(row.resolutionS, s))")
                .font(.caption).foregroundStyle(accent.palette.muted)
            Text("\(s.rowReceived): \(row.inbound) · \(s.rowAIReplies): \(row.aiReplies) · \(s.rowHumanReplies): \(row.humanReplies)")
                .font(.caption).foregroundStyle(accent.palette.muted)
            if let last = row.lastMessageAt, !last.isEmpty {
                Text("\(s.rowLastMessage): \(started(last))").font(.caption).foregroundStyle(accent.palette.muted)
            }
            if let source = InboxRules.acquisitionSource(row.acquisition) {
                Label([source == .post ? s.sourcePost : s.sourceAd, row.acquisition?.headline].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ": "), systemImage: "megaphone")
                    .font(.caption.weight(.semibold)).foregroundStyle(accent.color).lineLimit(1)
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    private func started(_ iso: String) -> String {
        ISODate.parse(iso)?.formatted(date: .abbreviated, time: .shortened) ?? ""
    }
}

/// Loads and pages the reports list for one set of filters.
@MainActor
@Observable
final class ReportConversationsStore {
    var rows: [ConversationReportRow] = []
    var total = 0
    var loading = true
    var loadingMore = false
    /// The row whose conversation is being fetched to open its thread.
    var opening: String?
    var error: String?
    var onExpired: (() -> Void)?

    /// Counts the filter changes, so a page asked for under older filters is dropped.
    private var revision = 0

    private func report(_ error: Error, fallback: String) {
        if let failure = error as? APIError, failure.isUnauthorized { onExpired?() }
        self.error = (error as? APIError)?.message ?? fallback
    }

    func load(_ server: String, _ session: Session, _ filters: PortalAPI.ReportConversationFilters) async {
        revision += 1
        let current = revision
        loading = true
        loadingMore = false
        error = nil
        do {
            var first = filters
            first.offset = 0
            let page = try await PortalAPI.reportConversations(server, session, first)
            guard current == revision else { return }
            rows = page.items
            total = page.total
        } catch is CancellationError {
            // Newer filters took over; their load owns the spinner now.
            return
        } catch {
            guard current == revision else { return }
            rows = []
            total = 0
            report(error, fallback: WorkspaceStrings.current.loadFailed)
        }
        loading = false
    }

    func loadMore(_ server: String, _ session: Session, _ filters: PortalAPI.ReportConversationFilters) async {
        guard !loading, !loadingMore, rows.count < total else { return }
        let current = revision
        loadingMore = true
        error = nil
        defer { if current == revision { loadingMore = false } }
        do {
            var next = filters
            next.offset = rows.count
            let page = try await PortalAPI.reportConversations(server, session, next)
            guard current == revision else { return }
            // A conversation that started meanwhile shifts the pages by one.
            let known = Set(rows.map(\.id))
            rows += page.items.filter { !known.contains($0.id) }
            total = page.total
            // Nothing new came back, so there is nothing more to ask for.
            if page.items.isEmpty { total = rows.count }
        } catch is CancellationError {
        } catch {
            guard current == revision else { return }
            report(error, fallback: WorkspaceStrings.current.loadFailed)
        }
    }

    func conversation(_ server: String, _ session: Session, id: String) async -> Conversation? {
        guard opening == nil else { return nil }
        opening = id
        error = nil
        defer { opening = nil }
        do {
            return try await PortalAPI.conversation(server, session, id: id).summary
        } catch is CancellationError {
            return nil
        } catch {
            report(error, fallback: WorkspaceStrings.current.openFailed)
            return nil
        }
    }
}
