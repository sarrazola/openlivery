import SwiftUI

/// A native contact directory sharing the portal's contact and case records.
struct ContactsView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent
    @State private var store = ContactsStore()
    @State private var panel: Panel?

    enum Panel: Identifiable, Equatable {
        case contact, new, edit, start, tags, merge, delete, block, blockUpgrade
        var id: Self { self }
        /// Opened from the contact's card, so leaving goes back to it.
        var isNested: Bool { self != .contact && self != .new }
    }

    var body: some View {
        let s = ContactsStrings.current
        guard let session = model.session else { return AnyView(EmptyView()) }
        let server = model.server
        return AnyView(
            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(s.title).font(.system(size: 28, weight: .bold)).foregroundStyle(accent.palette.ink)
                        Text(s.subtitle).font(.footnote).foregroundStyle(accent.palette.muted)
                    }
                    Spacer()
                    Button { store.detailError = nil; panel = .new } label: {
                        Image(systemName: "person.badge.plus").font(.system(size: 20)).foregroundStyle(accent.color).frame(width: 44, height: 44)
                            .background(accent.tint(), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                    .accessibilityLabel(s.newContact)
                }
                .padding(18)
                SearchField(text: $store.search, placeholder: s.search).padding(.horizontal, 20).padding(.bottom, 12)
                if !store.tags.isEmpty {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 8) {
                            Pill(label: s.allTags, selected: store.tag.isEmpty) { store.tag = "" }
                            ForEach(store.tags) { tag in
                                // The chosen tag turns itself off, the way the web's chips do.
                                TagChip(tag: tag, selected: store.tag == tag.id) { store.tag = store.tag == tag.id ? "" : tag.id }
                            }
                        }
                        .padding(.horizontal, 20)
                    }
                    .padding(.bottom, 12)
                }
                if let error = store.error {
                    ErrorNotice(message: error, retryLabel: s.retry, retry: { Task { await store.load(server, session) } }).padding(.horizontal, 16).padding(.bottom, 8)
                }
                List {
                    if store.items.isEmpty, store.loading {
                        ContactsSkeleton(label: Strings.current.inbox.loading)
                            .listRowInsets(EdgeInsets())
                            .listRowSeparator(.hidden).listRowBackground(accent.palette.surface)
                    } else if store.items.isEmpty {
                        VStack(spacing: 14) {
                            Image(systemName: "person.2").font(.system(size: 46)).foregroundStyle(accent.palette.subtle)
                            Text(store.isFiltered ? s.noMatches : s.empty).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink).multilineTextAlignment(.center)
                            if !store.isFiltered { Text(s.emptyHint).font(.subheadline).foregroundStyle(accent.palette.muted).multilineTextAlignment(.center) }
                        }
                        .frame(maxWidth: .infinity).padding(30)
                        .listRowSeparator(.hidden).listRowBackground(accent.palette.surface)
                    }
                    ForEach(store.items) { item in
                        Button { panel = .contact; Task { await store.open(item, server, session) } } label: {
                            HStack(spacing: 12) {
                                Avatar(name: store.name(item), fontSize: 20)
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(store.name(item)).font(.body.weight(.semibold)).foregroundStyle(accent.palette.ink).lineLimit(1)
                                    let line = [DialCodes.format(item.phone), item.email ?? ""].filter { !$0.isEmpty }.joined(separator: " · ")
                                    if !line.isEmpty { Text(line).font(.caption).foregroundStyle(accent.palette.muted).lineLimit(1) }
                                    HStack(spacing: 8) {
                                        Text("\(item.conversationCount) \(item.conversationCount == 1 ? s.conversation : s.conversations)\(item.openCount > 0 ? " · \(item.openCount) \(item.openCount == 1 ? s.openCase : s.openCases)" : "")")
                                            .font(.caption).foregroundStyle(accent.palette.muted)
                                        if item.isBlocked { BlockedBadge(hard: item.hardBlocked == true) }
                                    }
                                }
                                Spacer()
                                Image(systemName: "chevron.right").font(.footnote).foregroundStyle(accent.palette.subtle)
                            }
                            .padding(.vertical, 12)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .listRowBackground(accent.palette.surface)
                        .onAppear { if item.id == store.items.last?.id { Task { await store.loadMore(server, session) } } }
                    }
                    if store.loadingMore {
                        HStack { Spacer(); ProgressView().tint(accent.color); Spacer() }.listRowSeparator(.hidden).listRowBackground(accent.palette.surface)
                    }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                .scrollDismissesKeyboard(.immediately)
                .refreshable {
                    await store.loadTags(server, session)
                    await store.load(server, session)
                }
            }
            .background(accent.palette.surface)
            .toolbar(.hidden, for: .navigationBar)
            .task { await store.loadFields(server, session) }
            .task { await store.loadTags(server, session) }
            // Tags are created, renamed and counted from the card, so its closing refreshes the chips.
            .onChange(of: panel) { _, open in
                guard open == nil else { return }
                Task {
                    await store.loadTags(server, session)
                    // A list narrowed by a tag may have just lost or gained the contact.
                    if !store.tag.isEmpty { await store.load(server, session) }
                }
            }
            .task(id: store.listKey) {
                store.onExpired = { model.expireSession() }
                if !store.query.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
                guard !Task.isCancelled else { return }
                await store.load(server, session)
            }
            .sheet(item: $panel) { which in
                ContactPanel(panel: which, store: store, server: server, session: session, onClose: { panel = nil }, onPanel: { panel = $0 }) { conversation in
                    panel = nil
                    model.openConversation(conversation)
                }
                .presentationDetents([.large])
                .interactiveDismissDisabled(store.busy)
            }
        )
    }
}

/// The modal that shows, creates, edits a contact or starts a conversation.
struct ContactPanel: View {
    let panel: ContactsView.Panel
    @Bindable var store: ContactsStore
    let server: String
    let session: Session
    let onClose: () -> Void
    let onPanel: (ContactsView.Panel) -> Void
    let onOpen: (Conversation) -> Void
    @Environment(\.accent) private var accent
    /// The custom history range being picked, before it is applied.
    @State private var customRange = false
    @State private var draftFrom = Calendar.current.date(byAdding: .day, value: -29, to: Date()) ?? Date()
    @State private var draftTo = Date()

    var body: some View {
        let s = ContactsStrings.current
        NavigationStack {
            Group {
                switch panel {
                case .new, .edit:
                    ContactEditor(contact: panel == .edit ? store.selected : nil, fields: store.fields, busy: store.busy) { patch in
                        Task { await store.save(patch, creating: panel == .new, server, session) { onPanel(.contact) } }
                    }
                case .contact:
                    contactDetail
                case .start:
                    if let contact = store.selected {
                        StartConversationView(contact: contact, channels: store.channels, history: store.history, server: server, session: session, onOpen: onOpen)
                    }
                case .tags:
                    if let contact = store.selected {
                        ContactTagsPicker(contact: contact, server: server, session: session) { updated in
                            store.selected = updated
                            onPanel(.contact)
                        }
                    }
                case .merge:
                    if let contact = store.selected {
                        ContactMergePicker(contact: contact, store: store, server: server, session: session) { onPanel(.contact) }
                    }
                case .delete:
                    if let contact = store.selected {
                        ScrollView {
                            TypedConfirmationForm(
                                title: s.deleteTitle.replacingOccurrences(of: "{name}", with: store.name(contact)),
                                warning: s.deleteWarning.replacingOccurrences(of: "{count}", with: String(contact.conversationCount)),
                                prompt: s.deleteTypeName.replacingOccurrences(of: "{word}", with: s.deleteWord), word: s.deleteWord,
                                confirmLabel: s.deleteConfirm, busy: store.busy, error: store.detailError
                            ) {
                                Task { await store.delete(server, session) { onClose() } }
                            }
                            .padding(22)
                        }
                        .scrollDismissesKeyboard(.interactively)
                    }
                case .block, .blockUpgrade:
                    if let contact = store.selected {
                        ScrollView {
                            BlockContactForm(contactId: contact.id, name: store.name(contact), upgrade: panel == .blockUpgrade, server: server, session: session, busy: $store.busy) { updated in
                                store.selected = updated
                                onPanel(.contact)
                                Task { await store.load(server, session) }
                            }
                            .padding(22)
                        }
                    }
                }
            }
            .background(accent.palette.surface)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(panel.isNested ? s.back : s.close) {
                        if panel.isNested { store.detailError = nil; onPanel(.contact) } else { onClose() }
                    }
                    .disabled(store.busy)
                }
                if panel == .contact, session.has("contacts.manage"), let selected = store.selected {
                    ToolbarItem(placement: .topBarTrailing) { manageMenu(selected) }
                }
            }
        }
        .tint(accent.color)
    }

    private var title: String {
        let s = ContactsStrings.current
        switch panel {
        case .new: return s.newContact
        case .edit: return s.edit
        case .start: return s.start
        case .tags: return s.editTags
        case .merge: return s.merge
        case .delete: return s.delete
        case .block, .blockUpgrade: return s.block
        case .contact: return store.selected.map(store.name) ?? ""
        }
    }

    /// What only people who manage contacts may do: merge, block and delete.
    private func manageMenu(_ selected: Contact) -> some View {
        let s = ContactsStrings.current
        return Menu {
            Button { store.detailError = nil; onPanel(.merge) } label: { Label(s.merge, systemImage: "arrow.triangle.merge") }
            Divider()
            if selected.isBlocked {
                Button { Task { await store.unblock(server, session) } } label: { Label(s.unblock, systemImage: "hand.raised.slash") }
                if selected.hardBlocked != true {
                    Button(role: .destructive) { store.detailError = nil; onPanel(.blockUpgrade) } label: { Label(s.blockOnWhatsapp, systemImage: "hand.raised") }
                }
            } else {
                Button(role: .destructive) { store.detailError = nil; onPanel(.block) } label: { Label(s.block, systemImage: "hand.raised") }
            }
            Divider()
            Button(role: .destructive) { store.detailError = nil; onPanel(.delete) } label: { Label(s.delete, systemImage: "trash") }
        } label: {
            Image(systemName: "ellipsis.circle")
        }
        .disabled(store.busy || store.detailLoading)
        .accessibilityLabel(s.moreActions)
    }

    @ViewBuilder
    private var contactDetail: some View {
        let s = ContactsStrings.current
        ScrollView {
            if let selected = store.selected {
                VStack(alignment: .leading, spacing: 0) {
                    if let error = store.detailError {
                        ErrorNotice(message: error, retryLabel: s.retry, retry: { Task { await store.open(selected, server, session) } }).padding(.bottom, 12)
                    }
                    VStack(spacing: 8) {
                        Avatar(name: store.name(selected), size: 80, radius: 28, fontSize: 34)
                        Text(store.name(selected)).font(.system(size: 28, weight: .bold)).foregroundStyle(accent.palette.ink).multilineTextAlignment(.center)
                        if selected.isBlocked { BlockedBadge(hard: selected.hardBlocked == true) }
                        if let phone = selected.phone, !phone.isEmpty {
                            HStack(spacing: 2) {
                                Text(DialCodes.format(phone)).foregroundStyle(accent.palette.muted).textSelection(.enabled)
                                // Copied as it is dialed, not as it is grouped for reading.
                                if let dialable = DialCodes.international(phone) { CopyButton(value: dialable, label: s.copyPhone) }
                            }
                        }
                        if let email = selected.email?.trimmingCharacters(in: .whitespacesAndNewlines), !email.isEmpty {
                            HStack(spacing: 2) {
                                Text(email).foregroundStyle(accent.palette.muted).textSelection(.enabled)
                                CopyButton(value: email, label: s.copyEmail)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 16)
                    HStack(spacing: 10) {
                        actionTile(s.edit, "square.and.pencil", disabled: store.detailLoading || store.busy) { store.detailError = nil; onPanel(.edit) }
                        actionTile(s.start, "ellipsis.bubble", disabled: store.detailLoading || (selected.phone ?? "").isEmpty || store.channels.isEmpty) { store.detailError = nil; onPanel(.start) }
                    }
                    .padding(.vertical, 18)
                    if (selected.phone ?? "").isEmpty { Text(s.noPhone).font(.footnote).foregroundStyle(accent.palette.muted) }
                    if !store.detailLoading, !(selected.phone ?? "").isEmpty, store.channels.isEmpty { Text(s.noLine).font(.footnote).foregroundStyle(accent.palette.muted) }
                    HStack {
                        Text(s.tags).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink)
                        Spacer()
                        Button(s.editTags) { store.detailError = nil; onPanel(.tags) }.font(.subheadline.weight(.semibold)).foregroundStyle(accent.color).disabled(store.detailLoading || store.busy)
                    }
                    .padding(.top, 24).padding(.bottom, 12)
                    if let tags = selected.tags, !tags.isEmpty {
                        FlowLayout(spacing: 8) {
                            ForEach(tags) { tag in
                                HStack(spacing: 6) {
                                    Circle().fill(Color(hex: tag.color)).frame(width: 8, height: 8)
                                    Text(tag.name).font(.caption.weight(.semibold)).foregroundStyle(accent.palette.ink)
                                }
                                .padding(.horizontal, 10).padding(.vertical, 6)
                                .background(accent.palette.canvas, in: Capsule())
                            }
                        }
                    } else {
                        Text(s.noTags).foregroundStyle(accent.palette.muted)
                    }
                    if !store.fields.isEmpty {
                        Text(s.fieldsHeading).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink).padding(.top, 24).padding(.bottom, 12)
                        let filled = store.fields.filter { !(selected.attributes?[$0.key] ?? "").isEmpty }
                        if filled.isEmpty {
                            Text(s.fieldsEmpty).foregroundStyle(accent.palette.muted)
                        } else {
                            ForEach(filled) { field in
                                HStack(alignment: .top, spacing: 12) {
                                    Text(field.label).foregroundStyle(accent.palette.muted)
                                    Spacer(minLength: 12)
                                    Text(selected.attributes?[field.key] ?? "").foregroundStyle(accent.palette.ink).multilineTextAlignment(.trailing).textSelection(.enabled)
                                }
                                .padding(.vertical, 5)
                            }
                        }
                    }
                    Text(s.notes).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink).padding(.top, 24).padding(.bottom, 12)
                    Text(selected.notes.isEmpty ? s.noNotes : selected.notes).foregroundStyle(selected.notes.isEmpty ? accent.palette.muted : accent.palette.ink).textSelection(.enabled)
                    HStack(spacing: 8) {
                        Text(s.history).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink)
                            .lineLimit(1).minimumScaleFactor(0.75)
                        Spacer()
                        if !store.history.isEmpty || store.historyRange != nil { historyRangeMenu }
                    }
                    .padding(.top, 24).padding(.bottom, 12)
                    if customRange {
                        HStack(spacing: 10) {
                            DatePicker(s.historyFrom, selection: $draftFrom, in: ...Date(), displayedComponents: .date).labelsHidden()
                            Text("–").foregroundStyle(accent.palette.muted)
                            DatePicker(s.historyTo, selection: $draftTo, in: draftFrom...Date(), displayedComponents: .date).labelsHidden()
                            Spacer(minLength: 0)
                            Button(s.historyApply) {
                                customRange = false
                                Task { await store.setHistoryRange(HistoryRange.days(from: draftFrom, to: draftTo), server, session) }
                            }
                            .font(.subheadline.weight(.semibold)).foregroundStyle(accent.color)
                        }
                        .tint(accent.color)
                        .padding(.bottom, 12)
                    }
                    if store.detailLoading || store.historyLoading {
                        ProgressView().tint(accent.color)
                    } else if store.shownHistory.isEmpty {
                        Text(store.historyRange == nil ? s.noHistory : s.noHistoryInRange).foregroundStyle(accent.palette.muted)
                    } else {
                        ForEach(store.shownHistory) { conversation in
                            Button { onOpen(conversation) } label: {
                                VStack(alignment: .leading, spacing: 10) {
                                    HStack {
                                        Text(conversation.status == .resolved ? s.resolved : conversation.mode == .ai ? s.ai : s.human)
                                            .font(.caption2.weight(.semibold)).foregroundStyle(conversation.status == .resolved ? accent.palette.muted : accent.color)
                                            .padding(.horizontal, 9).padding(.vertical, 5).background(accent.tint(0.08), in: RoundedRectangle(cornerRadius: 7))
                                        Spacer()
                                        Text(When.shortDate(conversation.createdAt)).font(.caption).foregroundStyle(accent.palette.muted)
                                    }
                                    Text(conversation.preview.isEmpty ? s.noMessages : conversation.preview).foregroundStyle(accent.palette.ink).lineLimit(2).multilineTextAlignment(.leading)
                                    HStack {
                                        Text(Conversations.channelLabel(conversation.channel)).font(.caption).foregroundStyle(accent.palette.muted)
                                        Spacer()
                                        Image(systemName: "arrow.right").foregroundStyle(accent.color)
                                    }
                                }
                                .padding(15)
                                .background(accent.palette.raised, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                                .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(accent.palette.line, lineWidth: 0.5))
                            }
                            .buttonStyle(.plain)
                            .padding(.bottom, 12)
                        }
                    }
                }
                .padding(22)
            }
        }
    }

    /// Narrows the history to the cases opened in a range of days; the label shows the range while one is on.
    private var historyRangeMenu: some View {
        let s = ContactsStrings.current
        let presets: [(HistoryRange.Preset, String)] = [(.last7, s.historyLast7), (.last30, s.historyLast30), (.thisMonth, s.historyThisMonth), (.lastMonth, s.historyLastMonth)]
        return Menu {
            ForEach(presets, id: \.0) { preset, label in
                Button(label) {
                    customRange = false
                    Task { await store.setHistoryRange(HistoryRange.days(preset), server, session) }
                }
            }
            Button(s.historyCustom) { customRange = true }
            if store.historyRange != nil {
                Divider()
                Button(role: .destructive) {
                    customRange = false
                    Task { await store.setHistoryRange(nil, server, session) }
                } label: { Label(s.historyClear, systemImage: "xmark") }
            }
        } label: {
            HStack(spacing: 5) {
                Image(systemName: "calendar").font(.system(size: 13))
                Text(store.historyRange.map(HistoryRange.label) ?? s.historyDates).font(.subheadline.weight(.semibold)).lineLimit(1)
            }
            .foregroundStyle(accent.color)
            .padding(.horizontal, 11).frame(minHeight: 32)
            .background(store.historyRange == nil ? accent.palette.canvas : accent.tint(), in: Capsule())
        }
        .disabled(store.detailLoading)
    }

    private func actionTile(_ label: String, _ symbol: String, disabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 7) {
                Image(systemName: symbol).font(.system(size: 20))
                Text(label).font(.footnote.weight(.semibold)).multilineTextAlignment(.center)
            }
            .foregroundStyle(accent.color)
            .frame(maxWidth: .infinity, minHeight: 60)
            .padding(12)
            .background(accent.tint(), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(disabled)
        .opacity(disabled ? 0.4 : 1)
    }
}

/// A tag as a filter chip: its color, its name and how many contacts carry it.
struct TagChip: View {
    let tag: ContactTag
    let selected: Bool
    let action: () -> Void
    @Environment(\.accent) private var accent

    var body: some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Circle().fill(Color(hex: tag.color)).frame(width: 8, height: 8)
                Text(tag.name).font(.subheadline.weight(.semibold)).lineLimit(1)
                Text(String(tag.contactCount)).font(.caption2.weight(.bold))
            }
            .foregroundStyle(selected ? accent.color : accent.palette.muted)
            .padding(.horizontal, 12)
            .frame(minHeight: 38)
            .background(selected ? accent.tint() : accent.palette.canvas, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// Create or edit a contact's name, phone, email, custom fields and notes.
struct ContactEditor: View {
    let contact: Contact?
    let fields: [ContactField]
    let busy: Bool
    let onSave: (ContactUpdate) -> Void
    @Environment(\.accent) private var accent
    @State private var name: String
    @State private var phone: String
    @State private var email: String
    @State private var notes: String
    @State private var attributes: [String: String]
    @State private var error: String?

    init(contact: Contact?, fields: [ContactField], busy: Bool, onSave: @escaping (ContactUpdate) -> Void) {
        self.contact = contact
        self.fields = fields
        self.busy = busy
        self.onSave = onSave
        _name = State(initialValue: contact?.name ?? "")
        _phone = State(initialValue: (contact?.phone ?? "").filter(\.isNumber))
        _email = State(initialValue: contact?.email ?? "")
        _notes = State(initialValue: contact?.notes ?? "")
        _attributes = State(initialValue: contact?.attributes ?? [:])
    }

    var body: some View {
        let s = ContactsStrings.current
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                FieldLabel(text: s.name).padding(.top, 12)
                FormTextField(text: $name, disabled: busy, contentType: .name, autocapitalize: .words, accessibilityLabel: s.name)
                FieldLabel(text: s.phone).padding(.top, 12)
                PhoneField(phone: $phone, disabled: busy, accessibilityLabel: s.phone)
                FieldLabel(text: s.email).padding(.top, 12)
                FormTextField(text: $email, keyboard: .emailAddress, disabled: busy, contentType: .emailAddress, autocapitalize: .never, accessibilityLabel: s.email)
                ForEach(fields) { field in
                    FieldLabel(text: field.label).padding(.top, 12)
                    FormTextField(text: Binding(get: { attributes[field.key] ?? "" }, set: { attributes[field.key] = $0 }),
                                  placeholder: field.description, keyboard: field.keyboard, disabled: busy, autocapitalize: field.kind == "text" ? .sentences : .never, accessibilityLabel: field.label)
                }
                FieldLabel(text: s.notes).padding(.top, 12)
                FormTextField(text: $notes, multiline: true, disabled: busy, accessibilityLabel: s.notes)
                Text(s.notesHint).font(.footnote).foregroundStyle(accent.palette.muted)
                if let error { Text(error).foregroundStyle(accent.palette.danger) }
                PrimaryButton(label: s.save, busy: busy) { submit() }.padding(.top, 20)
            }
            .padding(22)
        }
        .scrollDismissesKeyboard(.interactively)
    }

    private func submit() {
        let s = ContactsStrings.current
        let digits = phone.filter(\.isNumber)
        let trimmedPhone = phone.trimmingCharacters(in: .whitespaces)
        // Existing web contacts can have no phone; editing notes must still work.
        if contact == nil || !(contact?.phone ?? "").isEmpty || !trimmedPhone.isEmpty, digits.count < 7 || digits.count > 15 {
            error = s.invalidPhone
            return
        }
        let trimmedEmail = email.trimmingCharacters(in: .whitespaces)
        if !trimmedEmail.isEmpty, trimmedEmail.range(of: "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$", options: .regularExpression) == nil {
            error = s.invalidEmail
            return
        }
        error = nil
        onSave(ContactUpdate(
            name: name.trimmingCharacters(in: .whitespaces),
            phone: trimmedPhone.isEmpty ? nil : trimmedPhone,
            email: .some(trimmedEmail.isEmpty ? nil : trimmedEmail),
            notes: notes.trimmingCharacters(in: .whitespacesAndNewlines),
            attributes: ContactField.payload(fields, values: attributes, stored: contact?.attributes ?? [:])
        ))
    }
}

extension ContactField {
    /// The keyboard that suits the kind of value the field holds.
    var keyboard: UIKeyboardType {
        switch kind {
        case "number": return .numbersAndPunctuation
        case "email": return .emailAddress
        case "phone": return .phonePad
        default: return .default
        }
    }
}

/// Says a contact is blocked, and whether WhatsApp blocks them too.
struct BlockedBadge: View {
    let hard: Bool
    @Environment(\.accent) private var accent

    var body: some View {
        let s = ContactsStrings.current
        HStack(spacing: 4) {
            Image(systemName: "nosign").font(.system(size: 10, weight: .semibold))
            Text(hard ? s.hardBlockedBadge : s.blockedBadge).font(.caption2.weight(.semibold))
        }
        .foregroundStyle(accent.palette.danger)
        .padding(.horizontal, 7).padding(.vertical, 3)
        .background(Theme.tint(Theme.dangerHex), in: Capsule())
    }
}

/// Choose the contact that stays; the open one is folded into it and deleted.
struct ContactMergePicker: View {
    let contact: Contact
    @Bindable var store: ContactsStore
    let server: String
    let session: Session
    let onMerged: () -> Void
    @Environment(\.accent) private var accent
    @State private var search = ""
    @State private var candidates: [Contact] = []
    @State private var primary: Contact?
    @State private var loading = true

    private static let shown = 8
    private var query: String { search.trimmingCharacters(in: .whitespaces) }

    var body: some View {
        let s = ContactsStrings.current
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                Text(s.mergeTitle.replacingOccurrences(of: "{name}", with: store.name(contact))).font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink)
                Text(s.mergeDescription).font(.subheadline).foregroundStyle(accent.palette.muted)
                FieldLabel(text: s.mergePrimaryLabel).padding(.top, 12)
                SearchField(text: $search, placeholder: s.search)
                if candidates.isEmpty {
                    if loading { ProgressView().tint(accent.color).frame(maxWidth: .infinity).padding(16) }
                    else { Text(query.isEmpty ? s.mergeNoCandidates : s.noMatches).foregroundStyle(accent.palette.muted).padding(.vertical, 8) }
                }
                ForEach(candidates) { row in
                    ChoiceRow(label: store.name(row), subtitle: [DialCodes.format(row.phone), row.email ?? ""].filter { !$0.isEmpty }.joined(separator: " · "),
                              selected: primary?.id == row.id, disabled: store.busy) { primary = row }
                }
                if let primary {
                    ErrorNotice(message: s.mergeWarning.replacingOccurrences(of: "{merged}", with: store.name(contact)).replacingOccurrences(of: "{primary}", with: store.name(primary)))
                        .padding(.top, 6)
                }
                if let error = store.detailError { Text(error).foregroundStyle(accent.palette.danger) }
                PrimaryButton(label: s.mergeConfirm, busy: store.busy, disabled: primary == nil) {
                    guard let primary else { return }
                    Task { await store.merge(into: primary, server, session, done: onMerged) }
                }
                .padding(.top, 14)
            }
            .padding(22)
        }
        .scrollDismissesKeyboard(.interactively)
        .task(id: query) {
            // The search runs on the server, over every contact and not only the page on screen.
            if !query.isEmpty { try? await Task.sleep(for: .milliseconds(300)) }
            guard !Task.isCancelled else { return }
            loading = true
            let rows = await store.candidates(query, server, session, limit: ContactMergePicker.shown + 1)
            guard !Task.isCancelled else { return }
            if let rows { candidates = Array(rows.filter { $0.id != contact.id }.prefix(ContactMergePicker.shown)) }
            loading = false
        }
    }
}

/// Reaching out first: a free message on the bridge, an approved template on WhatsApp Business.
struct StartConversationView: View {
    let contact: Contact
    let channels: [PortalChannel]
    let history: [Conversation]
    let server: String
    let session: Session
    let onOpen: (Conversation) -> Void
    @Environment(\.accent) private var accent
    /// The chosen line, not just its kind: a business can have two numbers of the same kind.
    @State private var lineId: String
    @State private var message = ""
    @State private var templates: [Template] = []
    @State private var draft: TemplateSendDraft?
    @State private var loading = false
    @State private var busy = false
    @State private var error: String?
    @State private var attempt = 0
    @State private var currentHistory: [Conversation]

    init(contact: Contact, channels: [PortalChannel], history: [Conversation], server: String, session: Session, onOpen: @escaping (Conversation) -> Void) {
        self.contact = contact
        self.channels = channels
        self.history = history
        self.server = server
        self.session = session
        self.onOpen = onOpen
        _lineId = State(initialValue: channels.first?.listId ?? "")
        _currentHistory = State(initialValue: history)
    }

    private var line: PortalChannel? { channels.first { $0.listId == lineId } }
    private var channel: String { line?.channel ?? "" }
    private var approved: Bool { channel == "whatsapp_cloud" }
    private var supported: Bool { line?.supportsTemplates ?? false }
    private var existing: Conversation? { currentHistory.first { $0.status == .open && $0.channel == channel } }
    private var contactValues: TemplateContactValues {
        TemplateContactValues(contactName: contact.name, contactPhone: (contact.phone ?? "").filter(\.isNumber), contactEmail: contact.email ?? "", agentName: session.userName)
    }

    private var valid: Bool {
        guard existing == nil, !busy else { return false }
        if approved { return draft?.isComplete ?? false }
        return !message.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        let s = ContactsStrings.current
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                FieldLabel(text: s.chooseLine).padding(.top, 12)
                ForEach(channels, id: \.listId) { line in
                    ChoiceRow(label: line.channel == "whatsapp_cloud" ? "WhatsApp Business" : "WhatsApp",
                              subtitle: [line.displayName, line.phoneNumber].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · "),
                              selected: lineId == line.listId, disabled: busy) { lineId = line.listId }
                }
                if let existing {
                    Text(s.existing).font(.footnote).foregroundStyle(accent.palette.muted)
                    ActionRow(label: s.open, symbol: "bubble.left") { onOpen(existing) }
                } else {
                    Text(approved ? s.templateHint : s.startHint).font(.footnote).foregroundStyle(accent.palette.muted)
                    if approved {
                        FieldLabel(text: s.templates).padding(.top, 12)
                        if loading { ProgressView().tint(accent.color) }
                        else if templates.isEmpty { Text(s.noTemplates).foregroundStyle(accent.palette.muted) }
                        else {
                            ForEach(templates, id: \.listId) { row in
                                ChoiceRow(label: "\(row.name) · \(row.language)", subtitle: row.body, selected: draft?.template.listId == row.listId, disabled: busy) {
                                    draft = TemplateSendDraft(template: row, contact: contactValues)
                                }
                            }
                        }
                        if let draft { TemplateSendForm(draft: draft, disabled: busy).padding(.top, 8) }
                    } else {
                        FieldLabel(text: s.message).padding(.top, 12)
                        FormTextField(text: $message, multiline: true, disabled: busy, accessibilityLabel: s.message)
                    }
                    if let error {
                        Text(error).foregroundStyle(accent.palette.danger)
                        if approved, templates.isEmpty { Button(s.retry) { attempt += 1 }.foregroundStyle(accent.color).disabled(loading || busy).padding(.vertical, 12) }
                    }
                    PrimaryButton(label: s.send, busy: busy, disabled: !valid) { Task { await send() } }.padding(.top, 20)
                }
            }
            .padding(22)
        }
        .scrollDismissesKeyboard(.interactively)
        .task(id: "\(channel)|\(attempt)") {
            error = nil
            draft = nil
            templates = []
            guard approved, supported else { loading = false; return }
            loading = true
            do { templates = try await PortalAPI.templates(server, session).filter { $0.status == "APPROVED" } }
            catch { self.error = (error as? APIError)?.message ?? s.loadFailed }
            loading = false
        }
    }

    private func send() async {
        let s = ContactsStrings.current
        guard valid, let phone = contact.phone, !phone.isEmpty else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            guard !approved || draft != nil else { return }
            let payload: ConversationStart = approved
                ? .whatsappCloud(template: draft!.payload, channelId: line?.id)
                : .whatsapp(text: message.trimmingCharacters(in: .whitespacesAndNewlines), channelId: line?.id)
            let conversation = try await PortalAPI.startConversation(server, session, contactId: contact.id, payload)
            onOpen(conversation.summary)
        } catch let failure as APIError {
            error = failure.message
            // Another operator may have started a case since this contact was opened.
            if failure.status == 409, let rows = try? await PortalAPI.contactConversations(server, session, id: contact.id) { currentHistory = rows }
        } catch {
            self.error = s.sendFailed
        }
    }
}

@MainActor
@Observable
final class ContactsStore {
    var items: [Contact] = []
    var search = ""
    var loading = true
    var loadingMore = false
    var hasMore = false
    var error: String?
    var selected: Contact?
    /// Every tag of the client, for the chips that narrow the list, and the one chosen.
    var tags: [ContactTag] = []
    var tag = ""
    var history: [Conversation] = []
    /// The history narrowed to a range of days. The whole one stays in `history`,
    /// which is what starting a conversation and deleting the contact go by.
    var historyRange: HistoryRange.Days?
    var rangedHistory: [Conversation]?
    var historyLoading = false
    var channels: [PortalChannel] = []
    var detailLoading = false
    var detailError: String?
    var busy = false
    /// The client's custom contact fields, to label and edit their values.
    var fields: [ContactField] = []
    var onExpired: (() -> Void)?

    private static let pageSize = 40
    private var generation = 0
    private var detailGeneration = 0
    private var historyGeneration = 0
    private var offset = 0

    var query: String { search.trimmingCharacters(in: .whitespaces) }
    /// What the list is narrowed by; a change in either part asks for page one again.
    var listKey: String { "\(query)|\(tag)" }
    var isFiltered: Bool { !query.isEmpty || !tag.isEmpty }
    var shownHistory: [Conversation] { rangedHistory ?? history }

    func name(_ contact: Contact) -> String {
        let trimmed = contact.name.trimmingCharacters(in: .whitespaces)
        if !trimmed.isEmpty { return trimmed }
        return contact.phone ?? contact.email ?? ContactsStrings.current.unnamed
    }

    private func message(_ error: Error, _ fallback: String) -> String {
        if let api = error as? APIError {
            if api.isUnauthorized { onExpired?() }
            return api.message
        }
        return fallback
    }

    func load(_ server: String, _ session: Session) async {
        generation += 1
        let current = generation
        loadingMore = false
        do {
            let rows = try await PortalAPI.contacts(server, session, search: query.isEmpty ? nil : query, tag: tag.isEmpty ? nil : tag, limit: ContactsStore.pageSize, offset: 0)
            guard current == generation else { return }
            items = rows
            offset = rows.count
            hasMore = rows.count == ContactsStore.pageSize
            error = nil
        } catch is CancellationError {
        } catch {
            guard current == generation else { return }
            self.error = message(error, ContactsStrings.current.loadFailed)
        }
        if current == generation { loading = false }
    }

    func loadMore(_ server: String, _ session: Session) async {
        guard hasMore, !loadingMore, !loading else { return }
        loadingMore = true
        let current = generation
        defer { if current == generation { loadingMore = false } }
        do {
            let rows = try await PortalAPI.contacts(server, session, search: query.isEmpty ? nil : query, tag: tag.isEmpty ? nil : tag, limit: ContactsStore.pageSize, offset: offset)
            guard current == generation else { return }
            var seen = Set(items.map(\.id))
            for row in rows where !seen.contains(row.id) { items.append(row); seen.insert(row.id) }
            offset += rows.count
            hasMore = rows.count == ContactsStore.pageSize
            error = nil
        } catch {
            guard current == generation else { return }
            self.error = message(error, ContactsStrings.current.loadFailed)
        }
    }

    /// The chips are an extra: the list works without them.
    func loadTags(_ server: String, _ session: Session) async {
        guard let rows = try? await PortalAPI.tags(server, session) else { return }
        tags = rows
        // A tag deleted meanwhile would leave the list narrowed by nothing visible.
        if !tag.isEmpty, !rows.contains(where: { $0.id == tag }) { tag = "" }
    }

    /// Keeps the cases opened in a range of days; nil shows the whole history again.
    func setHistoryRange(_ range: HistoryRange.Days?, _ server: String, _ session: Session) async {
        guard let contact = selected else { return }
        historyGeneration += 1
        let current = historyGeneration
        historyRange = range
        guard let range else {
            rangedHistory = nil
            historyLoading = false
            return
        }
        historyLoading = true
        detailError = nil
        defer { if current == historyGeneration { historyLoading = false } }
        do {
            let rows = try await PortalAPI.contactConversations(server, session, id: contact.id, range: range)
            guard current == historyGeneration else { return }
            rangedHistory = rows
        } catch {
            guard current == historyGeneration else { return }
            historyRange = nil
            rangedHistory = nil
            detailError = message(error, ContactsStrings.current.loadFailed)
        }
    }

    func open(_ contact: Contact, _ server: String, _ session: Session) async {
        selected = contact
        history = []
        // A range belongs to the card it was picked on.
        historyGeneration += 1
        historyRange = nil
        rangedHistory = nil
        historyLoading = false
        channels = []
        detailLoading = true
        detailError = nil
        detailGeneration += 1
        let current = detailGeneration
        defer { if current == detailGeneration { detailLoading = false } }
        // The definitions can change while this tab stays mounted; a save built on
        // stale ones is refused or drops a field added since.
        await loadFields(server, session)
        do {
            async let fresh = PortalAPI.contact(server, session, id: contact.id)
            async let rows = PortalAPI.contactConversations(server, session, id: contact.id)
            async let lines = PortalAPI.channels(server, session)
            let (contactRow, historyRows, channelRows) = try await (fresh, rows, lines)
            guard current == detailGeneration else { return }
            selected = contactRow
            history = historyRows
            channels = channelRows.filter { InboxRules.isWhatsApp($0.channel) }
        } catch {
            guard current == detailGeneration else { return }
            detailError = message(error, ContactsStrings.current.loadFailed)
        }
    }

    func save(_ patch: ContactUpdate, creating: Bool, _ server: String, _ session: Session, done: () -> Void) async {
        guard !busy else { return }
        busy = true
        detailError = nil
        defer { busy = false }
        do {
            let saved: Contact
            if creating {
                var email: String?
                if case .some(let value) = patch.email { email = value }
                saved = try await PortalAPI.createContact(server, session, ContactCreate(name: patch.name, phone: patch.phone ?? "", email: email, notes: patch.notes, attributes: patch.attributes))
            } else if let selected {
                saved = try await PortalAPI.updateContact(server, session, id: selected.id, patch)
            } else { return }
            self.selected = saved
            done()
            await load(server, session)
            await open(saved, server, session)
        } catch {
            if let api = error as? APIError, api.status == 409 { detailError = ContactsStrings.current.duplicatePhone }
            else { detailError = message(error, ContactsStrings.current.saveFailed) }
        }
    }

    /// The list and the card still work without the definitions.
    func loadFields(_ server: String, _ session: Session) async {
        guard let rows = try? await PortalAPI.contactFields(server, session) else { return }
        fields = rows.filter { !$0.builtin }
    }

    /// Who the open contact could be merged into; nil when the search failed.
    func candidates(_ search: String, _ server: String, _ session: Session, limit: Int) async -> [Contact]? {
        do { return try await PortalAPI.contacts(server, session, search: search.isEmpty ? nil : search, limit: limit, offset: 0) }
        catch {
            if let api = error as? APIError, api.isUnauthorized { onExpired?() }
            return nil
        }
    }

    /// Lifts the block, WhatsApp's included. The server resolves what was open meanwhile.
    func unblock(_ server: String, _ session: Session) async {
        guard let selected, !busy else { return }
        busy = true
        detailError = nil
        defer { busy = false }
        do {
            let updated = try await PortalAPI.setBlocked(server, session, contactId: selected.id, blocked: false)
            self.selected = updated
            await load(server, session)
            await open(updated, server, session)
        } catch {
            detailError = message(error, ContactsStrings.current.blockFailed)
        }
    }

    func merge(into primary: Contact, _ server: String, _ session: Session, done: () -> Void) async {
        guard let selected, !busy else { return }
        busy = true
        detailError = nil
        defer { busy = false }
        do {
            let kept = try await PortalAPI.mergeContact(server, session, id: selected.id, primaryId: primary.id)
            self.selected = kept
            done()
            await load(server, session)
            await open(kept, server, session)
        } catch {
            detailError = message(error, ContactsStrings.current.mergeFailed)
        }
    }

    /// Final: the contact's conversations go with it, the copies on this phone included.
    func delete(_ server: String, _ session: Session, done: () -> Void) async {
        guard let selected, !busy else { return }
        busy = true
        detailError = nil
        defer { busy = false }
        do {
            try await PortalAPI.deleteContact(server, session, id: selected.id)
            ThreadCache.remove(history.map(\.id))
            done()
            await load(server, session)
        } catch {
            detailError = message(error, ContactsStrings.current.deleteFailed)
        }
    }
}

/// Pick which of the workspace's tags this contact carries.
struct ContactTagsPicker: View {
    let contact: Contact
    let server: String
    let session: Session
    let onSaved: (Contact) -> Void
    @Environment(\.accent) private var accent
    @State private var tags: [ContactTag] = []
    @State private var chosen: Set<String>
    @State private var loading = true
    @State private var busy = false
    @State private var error: String?

    init(contact: Contact, server: String, session: Session, onSaved: @escaping (Contact) -> Void) {
        self.contact = contact
        self.server = server
        self.session = session
        self.onSaved = onSaved
        _chosen = State(initialValue: Set((contact.tags ?? []).map(\.id)))
    }

    var body: some View {
        let s = ContactsStrings.current
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                if loading {
                    ProgressView().tint(accent.color).frame(maxWidth: .infinity).padding(24)
                } else if tags.isEmpty {
                    Text(s.noTagsDefined).foregroundStyle(accent.palette.muted).padding(.top, 12)
                } else {
                    ForEach(tags) { tag in
                        Button { if chosen.contains(tag.id) { chosen.remove(tag.id) } else { chosen.insert(tag.id) } } label: {
                            HStack(spacing: 12) {
                                Image(systemName: chosen.contains(tag.id) ? "checkmark.square.fill" : "square").font(.system(size: 22)).foregroundStyle(accent.color)
                                Circle().fill(Color(hex: tag.color)).frame(width: 10, height: 10)
                                Text(tag.name).font(.body.weight(.semibold)).foregroundStyle(accent.palette.ink)
                                Spacer()
                            }
                            .padding(12)
                            .background(accent.palette.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(accent.palette.line, lineWidth: 1))
                        }
                        .buttonStyle(.plain)
                        .disabled(busy)
                    }
                }
                if let error { Text(error).foregroundStyle(accent.palette.danger) }
                if !tags.isEmpty { PrimaryButton(label: s.done, busy: busy) { Task { await save() } }.padding(.top, 20) }
            }
            .padding(22)
        }
        .task {
            do { tags = try await PortalAPI.tags(server, session) }
            catch { self.error = (error as? APIError)?.message ?? s.loadFailed }
            loading = false
        }
    }

    private func save() async {
        busy = true
        error = nil
        defer { busy = false }
        do {
            let updated = try await PortalAPI.setContactTags(server, session, id: contact.id, tagIds: tags.map(\.id).filter { chosen.contains($0) })
            onSaved(updated)
        } catch {
            self.error = (error as? APIError)?.message ?? ContactsStrings.current.saveFailed
        }
    }
}
