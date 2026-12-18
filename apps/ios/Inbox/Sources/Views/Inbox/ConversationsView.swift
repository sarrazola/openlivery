import SwiftUI

/// The inbox: open, resolved and archived cases, folders, search, team and channel filters.
struct ConversationsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent
    @Environment(\.scenePhase) private var scenePhase
    @State private var store = ConversationsStore()
    @State private var sheet: Sheet?
    @State private var confirmSignOut = false
    @State private var linkFailure: AppModel.AlertContent?
    @State private var confirmArchiveAll = false
    @State private var bulkFailure: AppModel.AlertContent?

    private enum Sheet: String, Identifiable { case filters, account, deleteArchived; var id: String { rawValue } }
    private static let pageSize = 40

    var body: some View {
        let s = Strings.current
        let palette = accent.palette
        guard let session = model.session else { return AnyView(EmptyView()) }
        let server = model.server
        let logo = PortalAPI.assetURL(server, session.branding.clientLogoUrl ?? session.branding.agencyLogoUrl)
        return AnyView(
            VStack(spacing: 0) {
                header(session: session, logo: logo)
                controls(session: session)
                if let error = store.error {
                    Button { Task { await store.load(server, session, reset: true) } } label: {
                        HStack {
                            Text(store.items.isEmpty ? error : s.inbox.connectionError).foregroundStyle(palette.danger).frame(maxWidth: .infinity, alignment: .leading)
                            Text(s.inbox.retry).fontWeight(.bold).foregroundStyle(palette.danger)
                        }
                        .padding(12)
                        .background(Theme.tint("#d95757"), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 8)
                }
                if !store.loaded, store.items.isEmpty {
                    InboxSkeleton(label: s.inbox.loading)
                } else {
                    list(server: server, session: session)
                }
            }
            .background(palette.surface)
            .toolbar(.hidden, for: .navigationBar)
            .task(id: store.filterKey) {
                store.onExpired = { model.expireSession() }
                store.openConversation = { model.inboxPath.last?.id ?? model.contactsPath.last?.id }
                LocalAlerts.shared.requestPermissionIfNeeded()
                await store.start(server, session)
            }
            .onChange(of: scenePhase) { _, phase in
                store.foreground = phase == .active
                if phase == .active, !model.privacyChecking { Task { await store.load(server, session, reset: true) } }
            }
            .onChange(of: model.privacyChecking) { _, checking in
                if !checking { Task { await store.load(server, session, reset: true) } }
            }
            .onChange(of: Connectivity.shared.online) { _, online in
                if online { Task { await store.load(server, session, reset: true) } }
            }
            .onChange(of: model.inboxPath.count) { old, new in
                if new < old { Task { await store.load(server, session, reset: true) } }
            }
            .sheet(item: $sheet) { which in
                switch which {
                case .filters: filtersSheet(session: session)
                case .account: accountSheet(server: server, session: session)
                case .deleteArchived: deleteArchivedSheet(server: server, session: session)
                }
            }
            .alert(s.archive.archiveAllTitle, isPresented: $confirmArchiveAll) {
                Button(s.archive.archiveAll) {
                    Task {
                        if !(await store.archiveResolved(server, session)) { bulkFailure = AppModel.AlertContent(title: store.bulkError ?? s.errors.generic, message: nil) }
                    }
                }
                Button(s.inbox.cancel, role: .cancel) {}
            } message: {
                Text(s.archive.archiveAllCopy.replacingOccurrences(of: "{count}", with: String(store.summary?.resolved ?? store.items.count)))
            }
            .alert(item: $bulkFailure) { Alert(title: Text($0.title)) }
            .alert(s.inbox.signOutTitle, isPresented: $confirmSignOut) {
                Button(s.inbox.signOut, role: .destructive) { sheet = nil; Task { await model.signOut() } }
                Button(s.inbox.cancel, role: .cancel) {}
            }
            .alert(item: $linkFailure) { Alert(title: Text($0.title)) }
        )
    }

    private func header(session: Session, logo: URL?) -> some View {
        let s = Strings.current.inbox
        return HStack(spacing: 12) {
            if let logo {
                AsyncImage(url: logo) { image in image.resizable().scaledToFit() } placeholder: { Avatar(name: session.branding.clientName, size: 43, radius: 13) }
                    .frame(width: 43, height: 43)
                    .clipShape(RoundedRectangle(cornerRadius: 13, style: .continuous))
            } else {
                Avatar(name: session.branding.clientName, size: 43, radius: 13)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(session.branding.clientName).font(.caption).foregroundStyle(accent.palette.muted).lineLimit(1)
                Text(s.title).font(.system(size: 23, weight: .bold)).foregroundStyle(accent.palette.ink)
            }
            Spacer()
            Button { sheet = .account } label: {
                Image(systemName: "person.crop.circle").font(.system(size: 28)).foregroundStyle(accent.color).frame(width: 44, height: 44)
            }
            .accessibilityLabel(s.account)
        }
        .padding(.horizontal, 20)
        .padding(.top, 10)
        .padding(.bottom, 12)
        .overlay(alignment: .bottom) { Rectangle().fill(accent.palette.line).frame(height: 0.5) }
    }

    private func controls(session: Session) -> some View {
        let s = Strings.current.inbox
        return VStack(alignment: .leading, spacing: 12) {
            SearchField(text: $store.search, placeholder: s.search)
            if store.inbox == .archived {
                archiveHeader(session: session)
            } else {
                HStack(spacing: 10) {
                    Picker("", selection: Binding(get: { store.inbox }, set: { store.show($0) })) {
                        Text("\(s.open) \(store.summary.map { String($0.open) } ?? "")").tag(ConversationsStore.Inbox.open)
                        Text("\(s.resolved) \(store.summary.map { String($0.resolved) } ?? "")").tag(ConversationsStore.Inbox.resolved)
                    }
                    .pickerStyle(.segmented)
                    filterButton
                }
                // The way into the archive shows only when it holds something.
                if let archived = store.summary?.archived, archived > 0 {
                    Button { store.show(.archived) } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "archivebox").font(.caption)
                            Text("\(Strings.current.archive.open) · \(archived)").font(.subheadline)
                        }
                        .foregroundStyle(accent.color)
                    }
                }
            }
            if store.inbox == .open {
                HStack(spacing: 8) {
                    ForEach(folders(session), id: \.self) { folder in
                        let count = folderCount(folder)
                        Pill(label: folderLabel(folder), count: count.map { $0 > 99 ? "99+" : String($0) }, expand: true, selected: store.folder == folder) { store.folder = folder }
                    }
                }
            }
            if !store.channel.isEmpty {
                Button { store.channel = "" } label: {
                    HStack(spacing: 6) {
                        Image(systemName: Conversations.channelSymbol(store.channel)).font(.caption)
                        Text(Conversations.channelName(store.channel)).font(.subheadline)
                        Image(systemName: "xmark").font(.caption)
                    }
                    .foregroundStyle(accent.color)
                }
                .accessibilityLabel(s.clearFilters)
            }
            if !store.team.isEmpty {
                Button { store.team = "" } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "person.2").font(.caption)
                        Text(store.teams.first { $0.id == store.team }?.name ?? s.teams).font(.subheadline)
                        Image(systemName: "xmark").font(.caption)
                    }
                    .foregroundStyle(accent.color)
                }
            }
        }
        .padding(16)
        .padding(.bottom, -8)
    }

    /// Both bulk actions reach past what a search or filter shows, so they are
    /// offered only on the whole list.
    private func canBulk(_ session: Session) -> Bool {
        session.has("inbox.delete") && store.query.isEmpty && !store.filterActive
    }

    private var filterButton: some View {
        Button { sheet = .filters } label: {
            Image(systemName: "slider.horizontal.3").foregroundStyle(accent.color)
                .frame(width: 45, height: 36)
                .background(store.filterActive ? accent.tint() : accent.palette.surface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).strokeBorder(store.filterActive ? accent.color : accent.palette.line, lineWidth: 1))
        }
        .accessibilityLabel(Strings.current.inbox.filters)
    }

    private func archiveHeader(session: Session) -> some View {
        let a = Strings.current.archive
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                Button { store.show(.open) } label: {
                    HStack(spacing: 4) {
                        Image(systemName: "chevron.left").font(.caption.weight(.semibold))
                        Text(a.back).font(.subheadline.weight(.semibold))
                    }
                    .foregroundStyle(accent.color)
                }
                Spacer()
                HStack(spacing: 5) {
                    Image(systemName: "archivebox").font(.caption)
                    Text("\(a.title)\(store.summary?.archived.map { " · \($0)" } ?? "")").font(.subheadline.weight(.semibold))
                }
                .foregroundStyle(accent.palette.ink)
                // A team or channel chosen before still narrows the archive, so it stays in reach.
                filterButton
            }
            if canBulk(session), !store.items.isEmpty {
                Button { store.bulkError = nil; sheet = .deleteArchived } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "trash").font(.caption)
                        Text(a.deleteAll).font(.subheadline)
                    }
                    .foregroundStyle(accent.palette.danger)
                }
                .disabled(store.bulkBusy)
            }
        }
    }

    private func folders(_ session: Session) -> [ConversationsStore.Folder] {
        session.userId == nil ? [.all, .unread, .ai] : [.all, .unread, .mine, .ai]
    }

    private func folderLabel(_ folder: ConversationsStore.Folder) -> String {
        let s = Strings.current.inbox
        switch folder {
        case .all: return s.all
        case .unread: return s.unread
        case .mine: return s.mine
        case .ai: return s.ai
        }
    }

    private func folderCount(_ folder: ConversationsStore.Folder) -> Int? {
        guard let summary = store.summary else { return nil }
        let value: Int
        switch folder {
        case .all: value = summary.open
        case .unread: value = summary.unread
        case .mine: value = summary.mine
        case .ai: value = summary.ai
        }
        return value > 0 ? value : nil
    }

    private func list(server: String, session: Session) -> some View {
        let s = Strings.current
        let filtered = !store.query.isEmpty || !store.team.isEmpty || !store.channel.isEmpty || store.folder != .all
        let archive = store.inbox == .archived
        return List {
            if store.items.isEmpty {
                VStack(spacing: 8) {
                    Image(systemName: archive ? "archivebox" : store.inbox == .resolved ? "checkmark.circle" : "bubble.left.and.bubble.right")
                        .font(.system(size: 30)).foregroundStyle(accent.color)
                        .padding(20).background(accent.tint(), in: RoundedRectangle(cornerRadius: 25, style: .continuous))
                        .padding(.bottom, 10)
                    Text(filtered ? s.inbox.noResults : archive ? s.archive.empty : s.list.emptyTitle).font(.headline).foregroundStyle(accent.palette.ink).multilineTextAlignment(.center)
                    if filtered || !archive {
                        Text(filtered ? s.inbox.noResultsBody : s.list.emptyBody).font(.subheadline).foregroundStyle(accent.palette.muted).multilineTextAlignment(.center)
                    }
                    if filtered { Button(s.inbox.clearFilters) { store.clearFilters() }.foregroundStyle(accent.color).fontWeight(.semibold).padding(.top, 8) }
                }
                .frame(maxWidth: .infinity)
                .padding(36)
                .listRowSeparator(.hidden)
                .listRowBackground(accent.palette.surface)
            }
            ForEach(store.items) { item in
                Button { model.openConversation(item) } label: { ConversationRow(item: item) }
                    .buttonStyle(.plain)
                    .listRowInsets(EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: 0))
                    .listRowBackground(item.mode == .human && item.unreadCount > 0 ? accent.tint(0.035) : accent.palette.surface)
                    .alignmentGuide(.listRowSeparatorLeading) { _ in 83 }
                    .onAppear {
                        if item.id == store.items.last?.id, store.hasMore { Task { await store.load(server, session, append: true) } }
                    }
            }
            if store.hasMore {
                HStack { Spacer(); if store.loadingMore { ProgressView().tint(accent.color) } else { Text(s.inbox.loadMore).foregroundStyle(accent.color) }; Spacer() }
                    .frame(minHeight: 56)
                    .listRowSeparator(.hidden)
                    .listRowBackground(accent.palette.surface)
                    .onTapGesture { Task { await store.load(server, session, append: true) } }
            }
            // Offered at the end of the list, once all of it has been paged in.
            if store.inbox == .resolved, !store.hasMore, !store.loadingMore, store.items.count > 1, canBulk(session) {
                Button { confirmArchiveAll = true } label: {
                    HStack(spacing: 6) {
                        if store.bulkBusy { ProgressView().tint(accent.color) } else { Image(systemName: "archivebox").font(.caption) }
                        Text(s.archive.archiveAll).font(.subheadline)
                    }
                    .foregroundStyle(accent.color)
                    .frame(maxWidth: .infinity, minHeight: 56)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(store.bulkBusy)
                .listRowSeparator(.hidden)
                .listRowBackground(accent.palette.surface)
            }
        }
        .id(store.filterKey)
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.immediately)
        .refreshable { await store.load(server, session, reset: true) }
    }

    private func filtersSheet(session: Session) -> some View {
        let s = Strings.current.inbox
        return SheetScaffold(title: s.filters, onClose: { sheet = nil }) {
            Text(s.allChannels).font(.subheadline).foregroundStyle(accent.palette.muted).padding(.top, 4)
            ForEach([""] + InboxRules.inboxChannels, id: \.self) { value in
                ActionRow(label: value.isEmpty ? s.allChannels : Conversations.channelName(value), selected: store.channel == value) { store.channel = value }
            }
            Text(s.teams).font(.subheadline).foregroundStyle(accent.palette.muted).padding(.top, 12)
            ActionRow(label: s.allTeams, selected: store.team.isEmpty) { store.team = ""; sheet = nil }
            ForEach(store.teams) { team in
                ActionRow(label: team.name, selected: store.team == team.id) { store.team = team.id; sheet = nil }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func deleteArchivedSheet(server: String, session: Session) -> some View {
        let a = Strings.current.archive
        return SheetScaffold(title: a.delete, closeDisabled: store.bulkBusy, onClose: { sheet = nil }) {
            TypedConfirmationForm(
                title: a.deleteAllTitle,
                detail: a.deleteAllCopy.replacingOccurrences(of: "{count}", with: String(store.summary?.archived ?? store.items.count)),
                warning: a.deleteUltimatum, prompt: a.typeToConfirm.replacingOccurrences(of: "{word}", with: a.deleteWord), word: a.deleteWord,
                confirmLabel: a.deleteAll, busy: store.bulkBusy, error: store.bulkError
            ) {
                Task { if await store.deleteArchived(server, session) { sheet = nil } }
            }
        }
        .presentationDetents([.medium, .large])
        .interactiveDismissDisabled(store.bulkBusy)
    }

    private func accountSheet(server: String, session: Session) -> some View {
        let s = Strings.current.inbox
        let p = PrivacyStrings.current
        return SheetScaffold(title: s.account, onClose: { sheet = nil }) {
            Text(session.userName.isEmpty ? session.branding.agencyName : session.userName).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink)
            Text(session.branding.clientName).foregroundStyle(accent.palette.muted).padding(.bottom, 8)
            if session.userId != nil {
                Button { Task { await store.toggleAvailability(server, session) } } label: {
                    HStack(spacing: 12) {
                        Circle().fill(store.availability == .online ? Theme.whatsappGreen : accent.palette.subtle).frame(width: 10, height: 10)
                        Text(store.availability == .online ? s.online : s.away).foregroundStyle(accent.palette.ink)
                        Spacer()
                        if store.availabilityBusy { ProgressView().tint(accent.color) } else { Image(systemName: "arrow.left.arrow.right").foregroundStyle(accent.color) }
                    }
                    .frame(minHeight: 56)
                }
                .buttonStyle(.plain)
                .disabled(store.availabilityBusy)
                Text(s.availabilityHint).font(.subheadline).foregroundStyle(accent.palette.muted)
            }
            Button { sheet = nil; model.showPrivacy() } label: {
                HStack(spacing: 12) { Image(systemName: "checkmark.shield").foregroundStyle(accent.color); Text(p.title).foregroundStyle(accent.palette.ink); Spacer() }.frame(minHeight: 56)
            }
            .buttonStyle(.plain)
            .padding(.top, 12)
            if let policy = Brand.privacyPolicyURL {
                Button { openExternal(policy, failure: $linkFailure) } label: {
                    HStack(spacing: 12) { Image(systemName: "arrow.up.right.square").foregroundStyle(accent.color); Text(p.policy).foregroundStyle(accent.palette.ink); Spacer() }.frame(minHeight: 56)
                }
                .buttonStyle(.plain)
            }
            if let support = Brand.supportURL {
                Button { openExternal(support, failure: $linkFailure) } label: {
                    HStack(spacing: 12) { Image(systemName: "arrow.up.right.square").foregroundStyle(accent.color); Text(p.support).foregroundStyle(accent.palette.ink); Spacer() }.frame(minHeight: 56)
                }
                .buttonStyle(.plain)
            }
            Button { confirmSignOut = true } label: {
                HStack(spacing: 12) { Image(systemName: "rectangle.portrait.and.arrow.right").foregroundStyle(accent.palette.danger); Text(s.signOut).foregroundStyle(accent.palette.danger); Spacer() }.frame(minHeight: 56)
            }
            .buttonStyle(.plain)
            .padding(.top, 12)
        }
        .presentationDetents([.medium, .large])
    }
}

/// One conversation in the list.
struct ConversationRow: View {
    let item: Conversation
    @Environment(\.accent) private var accent

    var body: some View {
        let s = Strings.current
        let name = Conversations.name(item)
        let unread = item.mode == .human && item.unreadCount > 0
        let owner = item.mode == .ai ? s.inbox.aiHandling : (item.assigneeName ?? s.inbox.legacyHuman)
        let archived = item.archivedAt != nil
        HStack(alignment: .top, spacing: 13) {
            Avatar(name: name)
                .overlay(alignment: .bottomTrailing) {
                    Image(systemName: Conversations.channelSymbol(item.channel))
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(item.channel.hasPrefix("whatsapp") ? Theme.whatsappGreen : accent.palette.muted)
                        .padding(3)
                        .background(accent.palette.surface, in: Circle())
                        .offset(x: 4, y: 3)
                }
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 8) {
                    Text(name).font(.body.weight(unread ? .heavy : .semibold)).foregroundStyle(accent.palette.ink).lineLimit(1)
                    Spacer(minLength: 4)
                    Text(When.rowLabel(InboxRules.timestamp(item))).font(.caption2).foregroundStyle(unread ? accent.color : accent.palette.muted)
                }
                HStack(alignment: .top, spacing: 8) {
                    Text(item.preview.isEmpty ? s.list.noMessages : item.preview).font(.subheadline).foregroundStyle(unread ? accent.palette.ink : accent.palette.muted).lineLimit(2)
                    Spacer(minLength: 4)
                    if unread {
                        Text(item.unreadCount > 99 ? "99+" : String(item.unreadCount))
                            .font(.system(size: 10, weight: .bold)).foregroundStyle(.white)
                            .padding(.horizontal, 6).frame(minWidth: 20, minHeight: 20)
                            .background(accent.color, in: Capsule())
                    }
                }
                HStack(spacing: 4) {
                    Image(systemName: archived ? "archivebox" : item.status == .resolved ? "checkmark.circle" : item.mode == .ai ? "sparkles" : "person")
                        .font(.system(size: 11)).foregroundStyle(accent.palette.muted)
                    Text((archived ? s.archive.badge : item.status == .resolved ? s.inbox.resolved : owner) + (item.teamName.map { " · \($0)" } ?? ""))
                        .font(.caption2).foregroundStyle(accent.palette.muted).lineLimit(1)
                    Spacer(minLength: 4)
                    Text(Conversations.channelLine(item.channel, account: item.accountLabel)).font(.system(size: 10)).foregroundStyle(accent.palette.muted).lineLimit(1)
                }
                .padding(.top, 3)
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(name), \(owner)\(unread ? ", \(s.inbox.unread)" : "")")
    }
}

/// Loads, filters, pages and polls the list.
@MainActor
@Observable
final class ConversationsStore {
    enum Folder: Hashable { case all, unread, mine, ai }
    /// The archive is a third inbox beside open and resolved, not a folder of either.
    enum Inbox: String, Hashable { case open, resolved, archived }

    var items: [Conversation] = []
    var summary: InboxSummary?
    var teams: [Team] = []
    private(set) var inbox: Inbox = .open
    var folder: Folder = .all
    var team = ""
    var channel = ""
    var search = ""
    var availability: Availability = .away
    var availabilityBusy = false
    var loaded = false
    var loadingMore = false
    var hasMore = false
    var error: String?
    var bulkBusy = false
    var bulkError: String?

    /// False while the app is in the background: the poll waits instead of asking.
    var foreground = true

    /// What a filter last showed, so going back to it draws at once.
    private struct Page { var items: [Conversation]; var nextOffset: Int; var hasMore: Bool }

    private static let pageSize = 40
    private static let rememberedFilters = 8
    private var nextOffset = 0
    private var requestId = 0
    private var fetching = false
    private var pollTask: Task<Void, Never>?
    private var contextLoaded = false
    private var shownKey: String?
    private var pages: [String: Page] = [:]
    private var pageOrder: [String] = []

    var query: String { search.trimmingCharacters(in: .whitespaces) }
    var filterActive: Bool { !team.isEmpty || !channel.isEmpty }
    /// The unfiltered open list: the one view the launch snapshot keeps.
    private var isDefaultView: Bool { inbox == .open && folder == .all && query.isEmpty && team.isEmpty && channel.isEmpty }
    /// Changing any of these shows another list.
    var filterKey: String { "\(scopeKey)|\(query)" }
    /// The filter without the search text.
    private var scopeKey: String { "\(inbox.rawValue)|\(folder)|\(team)|\(channel)" }

    /// Open, resolved and archived are separate inboxes: each starts on its whole list.
    func show(_ next: Inbox) {
        guard next != inbox else { return }
        folder = .all
        inbox = next
    }

    private func remember(_ key: String, _ page: Page) {
        pages[key] = page
        pageOrder.removeAll { $0 == key }
        pageOrder.append(key)
        while pageOrder.count > ConversationsStore.rememberedFilters { pages[pageOrder.removeFirst()] = nil }
    }

    /// What other inboxes last showed is wrong once a bulk action moved or removed their rows.
    private func forget(_ inboxes: [Inbox]) {
        for key in pageOrder where inboxes.contains(where: { key.hasPrefix("\($0.rawValue)|") }) { pages[key] = nil }
        pageOrder.removeAll { pages[$0] == nil }
    }

    func clearFilters() {
        search = ""
        folder = .all
        team = ""
        channel = ""
    }

    private func filters(limit: Int, offset: Int) -> PortalAPI.ConversationFilters {
        PortalAPI.ConversationFilters(
            status: inbox == .resolved ? .resolved : .open, archived: inbox == .archived, mode: folder == .ai ? .ai : nil, assignee: folder == .mine ? "me" : nil, team: team.isEmpty ? nil : team,
            unread: folder == .unread, channel: channel.isEmpty ? nil : channel, search: query.isEmpty ? nil : query, limit: limit, offset: offset
        )
    }

    /// Runs for as long as the screen is on with this filter key.
    func start(_ server: String, _ session: Session) async {
        pollTask?.cancel()
        requestId += 1
        let key = filterKey
        if key != shownKey {
            let sameScope = shownKey?.hasPrefix("\(scopeKey)|") == true
            shownKey = key
            error = nil
            if let page = pages[key] {
                // Seen before: its rows are back at once and refresh behind.
                items = page.items
                nextOffset = page.nextOffset
                hasMore = page.hasMore
                loaded = true
            } else if sameScope, loaded {
                // Only the search text changed: the rows stay until the answer replaces them.
                nextOffset = 0
                hasMore = false
            } else {
                items = []
                loaded = false
                hasMore = false
                nextOffset = 0
                // The last launch's first page fills the screen while this one loads.
                if isDefaultView, let snapshot = SnapshotStore.load(server: server, token: session.token) {
                    items = snapshot.conversations
                    if summary == nil { summary = snapshot.summary }
                }
            }
        }
        // Teams and availability are not needed to draw the list, so they load beside it.
        if !contextLoaded { Task { await self.loadContext(server, session) } }
        // Debounce typing: a search key change waits before hitting the server.
        if !query.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
        guard !Task.isCancelled else { return }
        await load(server, session, reset: true)
        guard !Task.isCancelled else { return }
        pollTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(8))
                guard !Task.isCancelled, let self else { return }
                if self.foreground { await self.load(server, session) }
            }
        }
        await pollTask?.value
    }

    private func loadContext(_ server: String, _ session: Session) async {
        do {
            async let teamsRows = PortalAPI.teams(server, session)
            async let membersRows = PortalAPI.members(server, session)
            let (nextTeams, members) = try await (teamsRows, membersRows)
            teams = nextTeams
            if let me = members.first(where: { $0.id == session.userId }) { availability = me.availability }
            contextLoaded = true
        } catch let failure as APIError where failure.isUnauthorized {
            onExpired?()
        } catch {}
    }

    var onExpired: (() -> Void)?
    /// The thread on screen, which never rings for its own messages.
    var openConversation: () -> String? = { nil }

    func load(_ server: String, _ session: Session, append: Bool = false, reset: Bool = false) async {
        if fetching && !reset { return }
        requestId += 1
        let id = requestId
        let key = filterKey
        fetching = true
        if append { loadingMore = true }
        defer {
            if id == requestId {
                fetching = false
                loaded = true
                loadingMore = false
            }
        }
        do {
            let offset = append ? nextOffset : 0
            let target = max(ConversationsStore.pageSize, nextOffset)
            // Refresh every loaded row so changed assignments and resolved cases disappear.
            let limit = append ? ConversationsStore.pageSize : min(target, 200)
            var rows = try await PortalAPI.listConversations(server, session, filters(limit: limit, offset: offset))
            var exhausted = rows.count < limit
            if !append, !exhausted, target > limit {
                while rows.count < target {
                    let nextLimit = min(200, target - rows.count)
                    let next = try await PortalAPI.listConversations(server, session, filters(limit: nextLimit, offset: rows.count))
                    rows.append(contentsOf: next)
                    exhausted = next.count < nextLimit
                    if exhausted { break }
                }
            }
            // An answer for a filter the person has since left is not shown.
            guard id == requestId, key == filterKey else { return }
            nextOffset = offset + rows.count
            items = InboxRules.mergePages(append ? items : [], rows)
            hasMore = !exhausted
            error = nil
            if query.isEmpty { remember(key, Page(items: items, nextOffset: nextOffset, hasMore: hasMore)) }
            // Only the unfiltered open list is a faithful picture of what needs a person.
            if isDefaultView {
                LocalAlerts.shared.observe(items, session: session, openConversationId: openConversation())
            }
            if let next = try? await PortalAPI.inboxSummary(server, session), id == requestId { summary = next }
            if isDefaultView, !append, id == requestId {
                let rows = items, counts = summary
                Task.detached(priority: .utility) { SnapshotStore.save(server: server, session: session, conversations: rows, summary: counts) }
                Task(priority: .utility) { await self.prefetchThreads(server, session) }
            }
        } catch is CancellationError {
        } catch let failure as APIError {
            guard id == requestId else { return }
            if failure.isUnauthorized { onExpired?() } else if !failure.isGated { error = failure.message }
        } catch {
            guard id == requestId else { return }
            self.error = Strings.current.list.loadFailed
        }
    }

    /// Every resolved conversation of the portal moves to the archive.
    func archiveResolved(_ server: String, _ session: Session) async -> Bool {
        await bulk(server, session, touching: [.resolved, .archived]) { _ = try await PortalAPI.archiveResolved(server, session) }
    }

    /// Every conversation the archive lists is deleted for good, the copies kept on this phone included.
    func deleteArchived(_ server: String, _ session: Session) async -> Bool {
        await bulk(server, session, touching: [.archived]) {
            let ids = try await PortalAPI.archivedConversationIds(server, session)
            guard !ids.isEmpty else { return }
            _ = try await PortalAPI.deleteArchived(server, session, ids: ids)
            ThreadCache.remove(ids)
        }
    }

    private func bulk(_ server: String, _ session: Session, touching inboxes: [Inbox], _ action: () async throws -> Void) async -> Bool {
        guard !bulkBusy else { return false }
        bulkBusy = true
        bulkError = nil
        defer { bulkBusy = false }
        do {
            try await action()
            forget(inboxes)
            await load(server, session, reset: true)
            return true
        } catch let failure as APIError {
            if failure.isUnauthorized { onExpired?() }
            bulkError = failure.message
            return false
        } catch {
            bulkError = Strings.current.errors.generic
            return false
        }
    }

    private var prefetching = false

    /// Fetch the newest open threads that moved since they were cached, so they
    /// open at once and read offline even before anyone taps them.
    private func prefetchThreads(_ server: String, _ session: Session) async {
        guard !prefetching else { return }
        prefetching = true
        defer { prefetching = false }
        let wanted = items.prefix(ThreadCache.prefetchLimit).filter { ThreadCache.updatedAt($0.id) != $0.updatedAt }
        for item in wanted {
            guard !Task.isCancelled, let detail = try? await PortalAPI.conversation(server, session, id: item.id) else { continue }
            ThreadCache.save(detail)
        }
    }

    func toggleAvailability(_ server: String, _ session: Session) async {
        guard !availabilityBusy else { return }
        availabilityBusy = true
        defer { availabilityBusy = false }
        do {
            let result = try await PortalAPI.setAvailability(server, session, availability == .online ? .away : .online)
            availability = result.availability
        } catch {
            self.error = error.localizedDescription
        }
    }
}
