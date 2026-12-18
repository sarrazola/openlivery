import Foundation

/// The portal endpoints the app calls, one function per route.
enum PortalAPI {
    private static var client: APIClient { APIClient.shared }
    private static func enc(_ value: String) -> String { APIClient.encodePathComponent(value) }
    private static func portal(_ session: Session, _ path: String) -> String { APIClient.portalPath(session, path) }

    struct ConversationFilters {
        var status: ConversationStatus?
        /// The archive is its own inbox: it replaces the status filter.
        var archived = false
        var mode: ConversationMode?
        var assignee: String?
        var team: String?
        var unread = false
        var channel: String?
        var search: String?
        var limit: Int?
        var offset: Int?
    }

    /// Only advertised filters are sent; the server owns unread and assignment semantics.
    static func conversationQuery(_ options: ConversationFilters) -> String {
        var items: [URLQueryItem] = []
        if options.archived { items.append(URLQueryItem(name: "archived", value: "1")) }
        else if let status = options.status { items.append(URLQueryItem(name: "status", value: status.rawValue)) }
        if let mode = options.mode { items.append(URLQueryItem(name: "mode", value: mode.rawValue)) }
        if let assignee = options.assignee, !assignee.isEmpty { items.append(URLQueryItem(name: "assignee", value: assignee)) }
        if let team = options.team, !team.isEmpty { items.append(URLQueryItem(name: "team", value: team)) }
        if let channel = options.channel, !channel.isEmpty { items.append(URLQueryItem(name: "channel", value: channel)) }
        if let search = options.search?.trimmingCharacters(in: .whitespacesAndNewlines), !search.isEmpty { items.append(URLQueryItem(name: "search", value: search)) }
        if options.unread { items.append(URLQueryItem(name: "unread", value: "true")) }
        if let limit = options.limit { items.append(URLQueryItem(name: "limit", value: String(min(200, max(1, limit))))) }
        if let offset = options.offset { items.append(URLQueryItem(name: "offset", value: String(max(0, offset)))) }
        guard !items.isEmpty else { return "" }
        var components = URLComponents()
        components.queryItems = items
        return components.percentEncodedQuery.map { "?\($0)" } ?? ""
    }

    static func signIn(_ server: String, email: String, password: String) async throws -> Session {
        struct Body: Encodable { let email: String; let password: String }
        return try await client.request(server, "/mobile/sign-in", method: "POST", body: Body(email: email, password: password))
    }

    /// Sign in by e-mail alone through the hosted service's directory, which
    /// answers with every account the credentials open and the server of each.
    static func hostedSignIn(_ url: URL, email: String, password: String) async throws -> [HostedAccount] {
        struct Body: Encodable { let email: String; let password: String }
        let response: HostedSignInResponse = try await client.request(url: url, method: "POST", body: Body(email: email, password: password))
        return response.accounts
    }

    /// Re-checks a stored token on launch and refreshes branding the agency may have changed.
    static func resumeSession(_ server: String, token: String) async throws -> Session {
        try await client.request(server, "/mobile/session", token: token)
    }

    static func listConversations(_ server: String, _ session: Session, _ options: ConversationFilters) async throws -> [Conversation] {
        try await client.request(server, portal(session, "/conversations\(conversationQuery(options))"), token: session.token)
    }

    static func inboxSummary(_ server: String, _ session: Session) async throws -> InboxSummary {
        try await client.request(server, portal(session, "/conversations/summary"), token: session.token)
    }

    static func conversation(_ server: String, _ session: Session, id: String) async throws -> ConversationDetail {
        try await client.request(server, portal(session, "/conversations/\(enc(id))"), token: session.token)
    }

    private static func change(_ server: String, _ session: Session, id: String, action: String, method: String, body: any Encodable) async throws -> ConversationDetail {
        try await client.request(server, portal(session, "/conversations/\(enc(id))/\(action)"), method: method, body: body, token: session.token)
    }

    static func setMode(_ server: String, _ session: Session, id: String, mode: ConversationMode) async throws -> ConversationDetail {
        struct Body: Encodable { let mode: ConversationMode }
        return try await change(server, session, id: id, action: "mode", method: "PATCH", body: Body(mode: mode))
    }

    /// Resolved cases are final. New customer messages create another case.
    static func resolve(_ server: String, _ session: Session, id: String) async throws -> ConversationDetail {
        struct Body: Encodable { let status: String }
        return try await change(server, session, id: id, action: "status", method: "PATCH", body: Body(status: "resolved"))
    }

    static func assign(_ server: String, _ session: Session, id: String, assigneeId: String) async throws -> ConversationDetail {
        struct Body: Encodable { let assigneeId: String }
        return try await change(server, session, id: id, action: "assignment", method: "POST", body: Body(assigneeId: assigneeId))
    }

    /// Archiving takes a resolved case out of the inbox; restoring puts it back.
    static func setArchived(_ server: String, _ session: Session, id: String, archived: Bool) async throws -> ConversationDetail {
        struct Body: Encodable { let archived: Bool }
        return try await change(server, session, id: id, action: "archive", method: "PATCH", body: Body(archived: archived))
    }

    /// Final, and only accepted for an archived conversation.
    static func deleteConversation(_ server: String, _ session: Session, id: String) async throws {
        try await client.requestVoid(server, portal(session, "/conversations/\(enc(id))"), method: "DELETE", token: session.token)
    }

    static func archiveResolved(_ server: String, _ session: Session) async throws -> BulkResult {
        try await client.request(server, portal(session, "/conversations/archive-resolved"), method: "POST", token: session.token)
    }

    /// Deletes the given archived conversations. The route also takes no ids and
    /// then empties the archive, including rows the list never shows (a blocked
    /// contact's), so this always names what is deleted.
    static func deleteArchived(_ server: String, _ session: Session, ids: [String]) async throws -> BulkResult {
        struct Body: Encodable { let ids: [String] }
        return try await client.request(server, portal(session, "/conversations/delete-archived"), method: "POST", body: Body(ids: ids), token: session.token)
    }

    /// Every archived conversation the archive lists, whatever filter the screen has on.
    static func archivedConversationIds(_ server: String, _ session: Session) async throws -> [String] {
        let page = 200
        var ids: [String] = []
        while true {
            let rows = try await listConversations(server, session, ConversationFilters(archived: true, limit: page, offset: ids.count))
            ids += rows.map(\.id)
            if rows.count < page { return ids }
        }
    }

    /// The stored summary, if anyone asked for one. Reading it runs no model.
    static func conversationSummary(_ server: String, _ session: Session, id: String) async throws -> ConversationSummary {
        try await client.request(server, portal(session, "/conversations/\(enc(id))/summary"), token: session.token)
    }

    /// Writes the summary with a model call, so it is only sent when a person asks.
    static func summarize(_ server: String, _ session: Session, id: String, language: String) async throws -> ConversationSummary {
        struct Body: Encodable { let language: String }
        return try await client.request(server, portal(session, "/conversations/\(enc(id))/summary"), method: "POST", body: Body(language: language), token: session.token)
    }

    static func setTeam(_ server: String, _ session: Session, id: String, teamId: String?) async throws -> ConversationDetail {
        struct Body: Encodable {
            let teamId: String?
            func encode(to encoder: Encoder) throws {
                var container = encoder.container(keyedBy: Keys.self)
                try container.encode(teamId, forKey: .teamId)
            }
            enum Keys: String, CodingKey { case teamId = "team_id" }
        }
        return try await change(server, session, id: id, action: "team", method: "PATCH", body: Body(teamId: teamId))
    }

    static func markRead(_ server: String, _ session: Session, id: String) async throws {
        try await client.requestVoid(server, portal(session, "/conversations/\(enc(id))/read"), method: "POST", token: session.token)
    }

    static func reply(_ server: String, _ session: Session, id: String, content: String, quotedMessageId: String?) async throws -> ConversationDetail {
        struct Body: Encodable {
            let content: String
            let quotedMessageId: String?
            func encode(to encoder: Encoder) throws {
                var container = encoder.container(keyedBy: Keys.self)
                try container.encode(content, forKey: .content)
                try container.encode(quotedMessageId, forKey: .quotedMessageId)
            }
            enum Keys: String, CodingKey { case content, quotedMessageId = "quoted_message_id" }
        }
        return try await change(server, session, id: id, action: "reply", method: "POST", body: Body(content: content, quotedMessageId: quotedMessageId))
    }

    static func react(_ server: String, _ session: Session, id: String, messageId: String, emoji: String) async throws -> ConversationDetail {
        struct Body: Encodable { let emoji: String }
        return try await change(server, session, id: id, action: "messages/\(enc(messageId))/reaction", method: "POST", body: Body(emoji: emoji))
    }

    static func replyWithTemplate(_ server: String, _ session: Session, id: String, template: TemplateSend) async throws -> ConversationDetail {
        try await change(server, session, id: id, action: "reply-template", method: "POST", body: template)
    }

    static func replyWithFile(_ server: String, _ session: Session, id: String, file: OutgoingFile, caption: String) async throws -> ConversationDetail {
        try await client.upload(server, portal(session, "/conversations/\(enc(id))/reply-media"), token: session.token, file: file, caption: caption)
    }

    /// Where an attachment can be fetched from, with the session's credentials.
    static func attachmentURL(_ server: String, _ session: Session, conversationId: String, attachmentId: String) -> URL? {
        URL(string: "\(server)/api\(portal(session, "/conversations/\(enc(conversationId))/attachments/\(enc(attachmentId))"))")
    }

    static func members(_ server: String, _ session: Session) async throws -> [PortalMember] {
        try await client.request(server, portal(session, "/members"), token: session.token)
    }

    static func teams(_ server: String, _ session: Session) async throws -> [Team] {
        try await client.request(server, portal(session, "/teams"), token: session.token)
    }

    static func createTeam(_ server: String, _ session: Session, _ team: TeamUpdate) async throws -> Team {
        try await client.request(server, portal(session, "/teams"), method: "POST", body: team, token: session.token)
    }

    static func updateTeam(_ server: String, _ session: Session, id: String, _ team: TeamUpdate) async throws -> Team {
        try await client.request(server, portal(session, "/teams/\(enc(id))"), method: "PATCH", body: team, token: session.token)
    }

    static func deleteTeam(_ server: String, _ session: Session, id: String) async throws {
        try await client.requestVoid(server, portal(session, "/teams/\(enc(id))"), method: "DELETE", token: session.token)
    }

    struct ReportFilters {
        var from: String
        var to: String
        var tzOffset: Int
        var channel: String?
        var assigneeId: String?
        var teamId: String?
    }

    static func report(_ server: String, _ session: Session, _ filters: ReportFilters) async throws -> PortalReport {
        var items = [URLQueryItem(name: "from", value: filters.from), URLQueryItem(name: "to", value: filters.to), URLQueryItem(name: "tz_offset", value: String(filters.tzOffset))]
        if let channel = filters.channel, !channel.isEmpty { items.append(URLQueryItem(name: "channel", value: channel)) }
        if let assignee = filters.assigneeId, !assignee.isEmpty { items.append(URLQueryItem(name: "assignee_id", value: assignee)) }
        if let team = filters.teamId, !team.isEmpty { items.append(URLQueryItem(name: "team_id", value: team)) }
        var components = URLComponents()
        components.queryItems = items
        return try await client.request(server, portal(session, "/reports?\(components.percentEncodedQuery ?? "")"), token: session.token)
    }

    /// The conversations that started in a range of local days, narrowed the way the reports list is.
    struct ReportConversationFilters: Equatable {
        var from: String
        var to: String
        /// An IANA zone name: this route groups days by zone, not by offset.
        var timeZone: String
        var status = ""
        var mode = ""
        var channel = ""
        var assigneeId = ""
        var teamId = ""
        var search = ""
        var limit = 50
        var offset = 0
    }

    /// Newest first, the order the list opens in; empty filters are left out.
    static func reportConversationsQuery(_ filters: ReportConversationFilters) -> String {
        var items = [URLQueryItem(name: "from", value: filters.from), URLQueryItem(name: "to", value: filters.to), URLQueryItem(name: "tz", value: filters.timeZone)]
        let optional = [("status", filters.status), ("mode", filters.mode), ("channel", filters.channel), ("assignee_id", filters.assigneeId),
                        ("team_id", filters.teamId), ("q", filters.search.trimmingCharacters(in: .whitespacesAndNewlines))]
        for (name, value) in optional where !value.isEmpty { items.append(URLQueryItem(name: name, value: value)) }
        items += [URLQueryItem(name: "sort", value: "created_at"), URLQueryItem(name: "order", value: "desc"),
                  URLQueryItem(name: "limit", value: String(min(200, max(1, filters.limit)))), URLQueryItem(name: "offset", value: String(max(0, filters.offset)))]
        var components = URLComponents()
        components.queryItems = items
        return "?\(components.percentEncodedQuery ?? "")"
    }

    static func reportConversations(_ server: String, _ session: Session, _ filters: ReportConversationFilters) async throws -> ConversationReportPage {
        try await client.request(server, portal(session, "/reports/conversations\(reportConversationsQuery(filters))"), token: session.token)
    }

    static func setAvailability(_ server: String, _ session: Session, _ availability: Availability) async throws -> PortalMember {
        struct Body: Encodable { let availability: Availability }
        return try await client.request(server, portal(session, "/me"), method: "PATCH", body: Body(availability: availability), token: session.token)
    }

    static func channels(_ server: String, _ session: Session) async throws -> [PortalChannel] {
        try await client.request(server, portal(session, "/channels"), token: session.token)
    }

    static func templates(_ server: String, _ session: Session) async throws -> [Template] {
        try await client.request(server, portal(session, "/templates"), token: session.token)
    }

    static func cannedReplies(_ server: String, _ session: Session) async throws -> [CannedReply] {
        try await client.request(server, portal(session, "/canned-responses"), token: session.token)
    }

    /// One page of the directory, narrowed by a search, by one tag, or by both.
    static func contactsQuery(search: String?, tag: String?, limit: Int, offset: Int) -> String {
        var items: [URLQueryItem] = []
        if let search = search?.trimmingCharacters(in: .whitespacesAndNewlines), !search.isEmpty { items.append(URLQueryItem(name: "search", value: search)) }
        if let tag, !tag.isEmpty { items.append(URLQueryItem(name: "tag", value: tag)) }
        items += [URLQueryItem(name: "limit", value: String(min(200, max(1, limit)))), URLQueryItem(name: "offset", value: String(max(0, offset)))]
        var components = URLComponents()
        components.queryItems = items
        return "?\(components.percentEncodedQuery ?? "")"
    }

    static func contacts(_ server: String, _ session: Session, search: String?, tag: String? = nil, limit: Int, offset: Int) async throws -> [Contact] {
        try await client.request(server, portal(session, "/contacts\(contactsQuery(search: search, tag: tag, limit: limit, offset: offset))"), token: session.token)
    }

    static func contact(_ server: String, _ session: Session, id: String) async throws -> Contact {
        try await client.request(server, portal(session, "/contacts/\(enc(id))"), token: session.token)
    }

    static func createContact(_ server: String, _ session: Session, _ contact: ContactCreate) async throws -> Contact {
        try await client.request(server, portal(session, "/contacts"), method: "POST", body: contact, token: session.token)
    }

    static func updateContact(_ server: String, _ session: Session, id: String, _ contact: ContactUpdate) async throws -> Contact {
        try await client.request(server, portal(session, "/contacts/\(enc(id))"), method: "PATCH", body: contact, token: session.token)
    }

    /// Folds the contact into `primaryId` and deletes it; the primary comes back.
    static func mergeContact(_ server: String, _ session: Session, id: String, primaryId: String) async throws -> Contact {
        struct Body: Encodable { let primaryContactId: String }
        return try await client.request(server, portal(session, "/contacts/\(enc(id))/merge"), method: "POST", body: Body(primaryContactId: primaryId), token: session.token)
    }

    /// Final: the contact's conversations and their messages go with it.
    static func deleteContact(_ server: String, _ session: Session, id: String) async throws {
        try await client.requestVoid(server, portal(session, "/contacts/\(enc(id))"), method: "DELETE", token: session.token)
    }

    static func blockOptions(_ server: String, _ session: Session, contactId: String) async throws -> ContactBlockOptions {
        try await client.request(server, portal(session, "/contacts/\(enc(contactId))/block"), token: session.token)
    }

    /// `hard` also blocks the person on WhatsApp; unblocking lifts both.
    static func setBlocked(_ server: String, _ session: Session, contactId: String, blocked: Bool, hard: Bool = false) async throws -> Contact {
        struct Body: Encodable { let blocked: Bool; let hard: Bool }
        return try await client.request(server, portal(session, "/contacts/\(enc(contactId))/block"), method: "POST", body: Body(blocked: blocked, hard: hard), token: session.token)
    }

    static func contactFields(_ server: String, _ session: Session) async throws -> [ContactField] {
        try await client.request(server, portal(session, "/contact-fields"), token: session.token)
    }

    /// A contact's cases, newest first; `range` keeps those opened between two days, both included.
    static func contactConversations(_ server: String, _ session: Session, id: String, range: HistoryRange.Days? = nil) async throws -> [Conversation] {
        var components = URLComponents()
        if let range { components.queryItems = [URLQueryItem(name: "since", value: range.since), URLQueryItem(name: "until", value: range.until)] }
        let query = components.percentEncodedQuery.map { "?\($0)" } ?? ""
        return try await client.request(server, portal(session, "/contacts/\(enc(id))/conversations\(query)"), token: session.token)
    }

    static func startConversation(_ server: String, _ session: Session, contactId: String, _ payload: ConversationStart) async throws -> ConversationDetail {
        try await client.request(server, portal(session, "/contacts/\(enc(contactId))/conversations"), method: "POST", body: payload, token: session.token)
    }

    /// Tell the server where to reach this install.
    static func registerDevice(_ server: String, _ session: Session, _ device: DeviceRegistration) async throws -> DeviceOut {
        try await client.request(server, "/mobile/devices", method: "POST", body: device, token: session.token)
    }

    /// Stop notifying this install, on sign-out.
    static func forgetDevice(_ server: String, _ session: Session, token: String) async throws {
        try await client.requestVoid(server, "/mobile/devices/\(enc(token))", method: "DELETE", token: session.token)
    }

    static func assetURL(_ server: String, _ path: String?) -> URL? {
        guard let path, !path.isEmpty else { return nil }
        return URL(string: path.hasPrefix("http") ? path : "\(server)\(path)")
    }
}

extension PortalAPI {
    static func tags(_ server: String, _ session: Session) async throws -> [ContactTag] {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/tags"), token: session.token)
    }

    static func createTag(_ server: String, _ session: Session, _ tag: ContactTagCreate) async throws -> ContactTag {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/tags"), method: "POST", body: tag, token: session.token)
    }

    static func updateTag(_ server: String, _ session: Session, id: String, _ tag: ContactTagUpdate) async throws -> ContactTag {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/tags/\(APIClient.encodePathComponent(id))"), method: "PATCH", body: tag, token: session.token)
    }

    static func deleteTag(_ server: String, _ session: Session, id: String) async throws {
        try await APIClient.shared.requestVoid(server, APIClient.portalPath(session, "/tags/\(APIClient.encodePathComponent(id))"), method: "DELETE", token: session.token)
    }

    static func createCannedReply(_ server: String, _ session: Session, _ reply: CannedReplyCreate) async throws -> CannedReply {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/canned-responses"), method: "POST", body: reply, token: session.token)
    }

    static func updateCannedReply(_ server: String, _ session: Session, id: String, _ reply: CannedReplyUpdate) async throws -> CannedReply {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/canned-responses/\(APIClient.encodePathComponent(id))"), method: "PATCH", body: reply, token: session.token)
    }

    static func deleteCannedReply(_ server: String, _ session: Session, id: String) async throws {
        try await APIClient.shared.requestVoid(server, APIClient.portalPath(session, "/canned-responses/\(APIClient.encodePathComponent(id))"), method: "DELETE", token: session.token)
    }

    static func createTemplate(_ server: String, _ session: Session, _ template: TemplateCreate) async throws -> Template {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/templates"), method: "POST", body: template, token: session.token)
    }

    static func deleteTemplate(_ server: String, _ session: Session, name: String) async throws {
        try await APIClient.shared.requestVoid(server, APIClient.portalPath(session, "/templates/\(APIClient.encodePathComponent(name))"), method: "DELETE", token: session.token)
    }
}

extension PortalAPI {
    /// Replace the contact's tags with the given set.
    static func setContactTags(_ server: String, _ session: Session, id: String, tagIds: [String]) async throws -> Contact {
        try await APIClient.shared.request(server, APIClient.portalPath(session, "/contacts/\(APIClient.encodePathComponent(id))/tags"), method: "PUT", body: ContactTagsSet(tagIds: tagIds), token: session.token)
    }

    /// Store the sample file a media header is reviewed with; the handle goes into the template.
    static func uploadTemplateSample(_ server: String, _ session: Session, file: OutgoingFile) async throws -> TemplateSampleOut {
        try await APIClient.shared.upload(server, APIClient.portalPath(session, "/templates/samples"), token: session.token, file: file, caption: "")
    }
}
