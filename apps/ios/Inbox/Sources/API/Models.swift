import Foundation

/// What the portal API returns. Keys arrive in snake_case and are decoded with
/// `.convertFromSnakeCase`, so property names here are the camelCase spelling.

struct Branding: Codable, Equatable {
    var agencyName: String
    var clientName: String
    var portalTitle: String
    var brandColor: String
    var agencyLogoUrl: String?
    var clientLogoUrl: String?
}

/// How the server this app is pointed at expects to be able to notify it.
///
/// The app deliberately does not decide this. One build has to work against a
/// self-hosted server that sends nothing and a hosted one that does, and a phone
/// that subscribes to a push service nobody asked for costs whoever owns that
/// service money. So the server says, and `enabled: false` means do not
/// initialise anything at all.
struct PushConfig: Codable, Equatable {
    var enabled: Bool
    var provider: String
}

struct PrivacyDestination: Codable, Equatable {
    var kind: String
    var name: String
    var host: String
    var capabilities: [String]
}

struct PrivacyDisclosure: Codable, Equatable {
    var version: String
    var destinations: [PrivacyDestination]
}

struct Session: Codable, Equatable {
    var token: String
    var portalSlug: String
    var clientId: String
    var userId: String?
    var userName: String
    var role: String?
    var permissions: [String]?
    var branding: Branding
    var push: PushConfig
    var apiVersion: Int
    var privacy: PrivacyDisclosure?
}

struct Attachment: Codable, Equatable, Identifiable {
    var id: String
    var kind: String
    var mime: String
    var filename: String?
    var sizeBytes: Int
}

enum ConversationMode: String, Codable { case ai, human }
enum ConversationStatus: String, Codable { case open, resolved }
enum Availability: String, Codable { case online, away }

/// Social channels advertise what they accept; WhatsApp and the widget accept everything.
struct ChannelCapabilities: Codable, Hashable {
    var text: Bool?
    var image: Bool?
    var audio: Bool?
    var video: Bool?
    var file: Bool?
    var quotes: Bool?
    var reactions: Bool?
    var templates: Bool?

    static let everything = ChannelCapabilities(text: true, image: true, audio: true, video: true, file: true)

    /// Defaults fill the gaps a channel leaves unstated.
    func merged(over defaults: ChannelCapabilities) -> ChannelCapabilities {
        ChannelCapabilities(
            text: text ?? defaults.text, image: image ?? defaults.image, audio: audio ?? defaults.audio,
            video: video ?? defaults.video, file: file ?? defaults.file, quotes: quotes ?? defaults.quotes,
            reactions: reactions ?? defaults.reactions, templates: templates ?? defaults.templates
        )
    }
}

struct Message: Codable, Equatable, Identifiable {
    var id: String
    var role: String
    var kind: String
    var activity: [String: JSONValue]?
    var content: String
    var senderType: String
    var senderName: String?
    var externalMessageId: String?
    var deliveryStatus: String?
    var deliveryError: String?
    var reaction: String?
    var incomingReaction: String?
    var quotedMessageId: String?
    /// The buttons a template message carried, shown under the bubble and never tappable.
    var buttons: [MessageButton]?
    var createdAt: String
    var attachments: [Attachment]

    var isActivity: Bool { kind == "activity" }
    var isOutgoing: Bool { role == "assistant" }
    var isAI: Bool { isOutgoing && senderType == "ai" }
}

/// One button of a sent template, as the customer saw it.
struct MessageButton: Codable, Hashable {
    var type: String
    var text: String

    init(type: String, text: String) { self.type = type; self.text = text }

    /// Stored as loose JSON, so a missing key must not cost the whole thread.
    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        type = (try? container.decodeIfPresent(String.self, forKey: .type)) ?? ""
        text = (try? container.decodeIfPresent(String.self, forKey: .text)) ?? ""
    }
}

/// The ad or post a conversation started from, as the channel reported it.
struct Acquisition: Codable, Hashable {
    var sourceType: String?
    var sourceUrl: String?
    var headline: String?

    init(sourceType: String? = nil, sourceUrl: String? = nil, headline: String? = nil) {
        self.sourceType = sourceType; self.sourceUrl = sourceUrl; self.headline = headline
    }

    /// A free-form object on the server: only the keys shown are read, each one leniently.
    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        sourceType = try? container.decodeIfPresent(String.self, forKey: .sourceType)
        sourceUrl = try? container.decodeIfPresent(String.self, forKey: .sourceUrl)
        headline = try? container.decodeIfPresent(String.self, forKey: .headline)
    }
}

/// The facts of a phone call; its transcript is the conversation's messages.
struct PhoneCall: Codable, Equatable {
    var caller: String?
    var startedAt: String?
    var endedAt: String?
    var durationSeconds: Double?
    var costUsd: Double?
    var summary: String?
}

struct Conversation: Codable, Hashable, Identifiable {
    var id: String
    var clientId: String
    var agentId: String
    var title: String
    var mode: ConversationMode
    var status: ConversationStatus
    var channel: String
    var externalChatId: String?
    var contactName: String?
    var contactId: String?
    var contactEmail: String?
    var preview: String
    var unread: Bool
    var unreadCount: Int
    var assigneeId: String?
    var assigneeName: String?
    var teamId: String?
    var teamName: String?
    var replyWindowUntil: String?
    var replyWindowOpen: Bool
    var humanReplyWindowOpen: Bool?
    var humanReplyWindowUntil: String?
    var replyBlockReason: String?
    var socialChannelId: String?
    var channelCapabilities: ChannelCapabilities?
    var lastInboundAt: String?
    var resolvedAt: String?
    /// Set while the conversation sits in the archive, out of both inboxes.
    var archivedAt: String?
    var firstReplyAt: String?
    var takenOverAt: String?
    var waitingSince: String?
    /// Set while a reply sent from the phone keeps the AI paused.
    var phonePauseUntil: String?
    /// Which of the client's accounts on this channel, when it has several.
    var accountLabel: String?
    var acquisition: Acquisition?
    var createdAt: String
    var updatedAt: String
}

struct ConversationDetail: Codable, Equatable, Identifiable {
    var id: String
    var clientId: String
    var agentId: String
    var title: String
    var mode: ConversationMode
    var status: ConversationStatus
    var channel: String
    var externalChatId: String?
    var contactName: String?
    var contactId: String?
    var contactEmail: String?
    var preview: String
    var unread: Bool
    var unreadCount: Int
    var assigneeId: String?
    var assigneeName: String?
    var teamId: String?
    var teamName: String?
    var replyWindowUntil: String?
    var replyWindowOpen: Bool
    var humanReplyWindowOpen: Bool?
    var humanReplyWindowUntil: String?
    var replyBlockReason: String?
    var socialChannelId: String?
    var channelCapabilities: ChannelCapabilities?
    var lastInboundAt: String?
    var resolvedAt: String?
    var archivedAt: String?
    var firstReplyAt: String?
    var takenOverAt: String?
    var waitingSince: String?
    var phonePauseUntil: String?
    var accountLabel: String?
    var acquisition: Acquisition?
    var phoneCall: PhoneCall?
    var createdAt: String
    var updatedAt: String
    var messages: [Message]

    /// The list row shape, for everything that reasons about a conversation without its messages.
    var summary: Conversation {
        Conversation(
            id: id, clientId: clientId, agentId: agentId, title: title, mode: mode, status: status, channel: channel,
            externalChatId: externalChatId, contactName: contactName, contactId: contactId, contactEmail: contactEmail, preview: preview, unread: unread,
            unreadCount: unreadCount, assigneeId: assigneeId, assigneeName: assigneeName, teamId: teamId, teamName: teamName,
            replyWindowUntil: replyWindowUntil, replyWindowOpen: replyWindowOpen, humanReplyWindowOpen: humanReplyWindowOpen,
            humanReplyWindowUntil: humanReplyWindowUntil, replyBlockReason: replyBlockReason, socialChannelId: socialChannelId,
            channelCapabilities: channelCapabilities, lastInboundAt: lastInboundAt, resolvedAt: resolvedAt, archivedAt: archivedAt, firstReplyAt: firstReplyAt,
            takenOverAt: takenOverAt, waitingSince: waitingSince, phonePauseUntil: phonePauseUntil, accountLabel: accountLabel,
            acquisition: acquisition, createdAt: createdAt, updatedAt: updatedAt
        )
    }

    /// A row opened from the list, before its messages have loaded.
    init(opening conversation: Conversation) {
        id = conversation.id; clientId = conversation.clientId; agentId = conversation.agentId; title = conversation.title
        mode = conversation.mode; status = conversation.status; channel = conversation.channel; externalChatId = conversation.externalChatId
        contactName = conversation.contactName; contactId = conversation.contactId; contactEmail = conversation.contactEmail; preview = conversation.preview; unread = conversation.unread
        unreadCount = conversation.unreadCount; assigneeId = conversation.assigneeId; assigneeName = conversation.assigneeName
        teamId = conversation.teamId; teamName = conversation.teamName; replyWindowUntil = conversation.replyWindowUntil
        replyWindowOpen = conversation.replyWindowOpen; humanReplyWindowOpen = conversation.humanReplyWindowOpen
        humanReplyWindowUntil = conversation.humanReplyWindowUntil; replyBlockReason = conversation.replyBlockReason
        socialChannelId = conversation.socialChannelId; channelCapabilities = conversation.channelCapabilities
        lastInboundAt = conversation.lastInboundAt; resolvedAt = conversation.resolvedAt; archivedAt = conversation.archivedAt
        firstReplyAt = conversation.firstReplyAt
        takenOverAt = conversation.takenOverAt; waitingSince = conversation.waitingSince; phonePauseUntil = conversation.phonePauseUntil
        accountLabel = conversation.accountLabel; acquisition = conversation.acquisition; createdAt = conversation.createdAt
        updatedAt = conversation.updatedAt; messages = []
    }
}

struct InboxSummary: Codable, Equatable {
    var open: Int
    var resolved: Int
    var human: Int
    var ai: Int
    var unread: Int
    var mine: Int
    var unassigned: Int
    /// Absent from snapshots saved before the archive existed.
    var archived: Int?
}

/// The stored summary of a conversation; `stale` once messages arrived after it.
struct ConversationSummary: Codable, Equatable {
    var summary: String?
    var summaryAt: String?
    var summaryBy: String?
    var messageCount: Int
    var currentMessageCount: Int
    var stale: Bool
}

struct BulkResult: Codable { var count: Int }

struct PortalMember: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var email: String
    var availability: Availability
}

struct Team: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var description: String
    var strategy: String
    var channels: [String]
    var isDefault: Bool
    var members: [PortalMember]
    var openCount: Int
    var unassignedCount: Int
}

struct TeamUpdate: Codable {
    var name: String
    var description: String
    var strategy: String
    var channels: [String]
    var isDefault: Bool
    var memberIds: [String]
}

struct ReportDay: Codable, Equatable { var date: String; var started: Int; var resolved: Int }
struct ReportChannel: Codable, Equatable { var channel: String; var started: Int }
struct ReportAgent: Codable, Equatable { var name: String; var availability: String; var replies: Int; var assigned: Int; var openNow: Int }

struct PortalReport: Codable, Equatable {
    var started: Int
    var resolved: Int
    var openNow: Int
    var inboundMessages: Int
    var humanReplies: Int
    var aiReplies: Int
    var activeContacts: Int
    var agentsOnline: Int
    var avgFirstReplySeconds: Double?
    var avgResolutionSeconds: Double?
    var byDay: [ReportDay]
    var byChannel: [ReportChannel]
    var byAgent: [ReportAgent]
}

/// One conversation in the reports list: its state, who handled it, timing and counts. No message content.
struct ConversationReportRow: Codable, Equatable, Identifiable {
    var id: String
    var createdAt: String
    var status: String
    var archivedAt: String?
    var mode: String
    var channel: String
    var contactName: String?
    var contactPhone: String?
    var assigneeName: String?
    var teamName: String?
    var firstReplyS: Double?
    var resolutionS: Double?
    var inbound: Int
    var aiReplies: Int
    var humanReplies: Int
    var lastMessageAt: String?
    var acquisition: Acquisition?
}

/// One page of the reports list, with how many conversations match in all.
struct ConversationReportPage: Codable, Equatable {
    var items: [ConversationReportRow]
    var total: Int
}

struct PortalChannel: Codable, Equatable, Identifiable {
    var channel: String
    var status: String
    var phoneNumber: String?
    var displayName: String?
    var supportsTemplates: Bool
    var id: String?
    var provider: String?
    var externalAccountId: String?
    var username: String?
    var capabilities: ChannelCapabilities?

    var listId: String { id ?? channel }
}

struct TemplateHeader: Codable, Equatable {
    var format: String
    var text: String = ""
    var parameters: [String] = []
}

struct TemplateButton: Codable, Equatable {
    var type: String
    var text: String = ""
    var url: String = ""
    var phoneNumber: String = ""
    var example: String = ""
    /// Takes a value at send time: a URL suffix or the code to copy.
    var dynamic: Bool = false
}

struct Template: Codable, Equatable, Identifiable {
    var id: String?
    var name: String
    var language: String
    var category: String
    var status: String
    var parameterFormat: String = "POSITIONAL"
    var header: TemplateHeader?
    var body: String
    var footer: String
    var buttons: [TemplateButton] = []
    /// Body variables in order, by name or number; `variables` is their count.
    var parameters: [String] = []
    var variables: Int
    var rejectedReason: String?

    var listId: String { "\(name):\(language)" }
}

struct TemplateLocation: Codable { var latitude: Double; var longitude: Double; var name: String; var address: String }

struct TemplateSend: Codable {
    var name: String
    var language: String
    /// Body values in the order of the template's parameters.
    var variables: [String]
    /// The header's variable, or the https link of its media.
    var headerValue: String = ""
    var location: TemplateLocation? = nil
    /// One slot per button; only the dynamic ones are read.
    var buttonValues: [String] = []
}

struct CannedReply: Codable, Equatable, Identifiable { var id: String; var shortcut: String; var content: String; var updatedAt: String }

struct Contact: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var phone: String?
    var email: String?
    var notes: String
    /// Custom field values by the field's key.
    var attributes: [String: String]?
    var tags: [ContactTag]?
    var createdAt: String
    var updatedAt: String
    var conversationCount: Int
    var openCount: Int
    var lastActivityAt: String?
    var blockedAt: String?
    /// Blocked on WhatsApp itself as well, not only inside the inbox.
    var hardBlocked: Bool?

    var isBlocked: Bool { blockedAt != nil }
}

struct ContactCreate: Codable { var name: String?; var phone: String; var email: String?; var notes: String?; var attributes: [String: String]? }

/// A field a contact can hold. Built-ins (name, phone, email) have their own columns.
struct ContactField: Codable, Equatable, Identifiable {
    var key: String
    var label: String
    var kind: String
    var description: String
    var builtin: Bool

    var id: String { key }

    /// What a save sends: every custom field, trimmed, the empty ones included
    /// so they clear. Nil without definitions, so a save that could not show
    /// the values never replaces them.
    static func payload(_ fields: [ContactField], values: [String: String]) -> [String: String]? {
        guard !fields.isEmpty else { return nil }
        return Dictionary(fields.map { ($0.key, (values[$0.key] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)) }, uniquingKeysWith: { first, _ in first })
    }

    /// The same set, but only when the person changed a custom value. A save
    /// replaces the whole set on the server, so an edit of the name alone must
    /// not carry values read earlier over what the agent or a teammate stored since.
    static func payload(_ fields: [ContactField], values: [String: String], stored: [String: String]) -> [String: String]? {
        guard let next = payload(fields, values: values) else { return nil }
        let changed = fields.contains { field in
            (next[field.key] ?? "") != (stored[field.key] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return changed ? next : nil
    }
}

/// Whether WhatsApp's own block can be placed right now, and why not.
struct ContactBlockOptions: Codable, Equatable {
    var hardAvailable: Bool
    var hardUnavailableReason: String?
}

/// A PATCH body: an absent field keeps its value, `email: nil` is sent as null to clear it.
struct ContactUpdate: Encodable {
    var name: String?
    var phone: String?
    var email: String??
    var notes: String?
    /// The whole set of custom values at once; an empty value drops its key.
    var attributes: [String: String]?

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: Keys.self)
        if let name { try container.encode(name, forKey: .name) }
        if let phone { try container.encode(phone, forKey: .phone) }
        if let email { try container.encode(email, forKey: .email) }
        if let notes { try container.encode(notes, forKey: .notes) }
        if let attributes { try container.encode(attributes, forKey: .attributes) }
    }

    enum Keys: String, CodingKey { case name, phone, email, notes, attributes }
}

/// `channelId` names which of the business's lines sends; without it the
/// server picks the oldest enabled line of that kind.
enum ConversationStart: Encodable {
    case whatsapp(text: String, channelId: String?)
    case whatsappCloud(template: TemplateSend, channelId: String?)

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: Keys.self)
        switch self {
        case .whatsapp(let text, let channelId):
            try container.encode("whatsapp", forKey: .channel)
            try container.encodeIfPresent(channelId, forKey: .channelId)
            try container.encode(text, forKey: .text)
        case .whatsappCloud(let template, let channelId):
            try container.encode("whatsapp_cloud", forKey: .channel)
            try container.encodeIfPresent(channelId, forKey: .channelId)
            try container.encode(template, forKey: .template)
        }
    }

    enum Keys: String, CodingKey { case channel, channelId, text, template }
}

struct DeviceRegistration: Codable { var token: String; var provider: String; var platform: String }
struct DeviceOut: Codable { var registered: Bool; var provider: String }

/// Arbitrary JSON, for the variables an activity row carries.
enum JSONValue: Codable, Equatable {
    case string(String)
    case number(Double)
    case bool(Bool)
    case null
    case array([JSONValue])
    case object([String: JSONValue])

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() { self = .null }
        else if let value = try? container.decode(Bool.self) { self = .bool(value) }
        else if let value = try? container.decode(Double.self) { self = .number(value) }
        else if let value = try? container.decode(String.self) { self = .string(value) }
        else if let value = try? container.decode([JSONValue].self) { self = .array(value) }
        else if let value = try? container.decode([String: JSONValue].self) { self = .object(value) }
        else { throw DecodingError.dataCorruptedError(in: container, debugDescription: "Unsupported JSON value") }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch self {
        case .string(let value): try container.encode(value)
        case .number(let value): try container.encode(value)
        case .bool(let value): try container.encode(value)
        case .null: try container.encodeNil()
        case .array(let value): try container.encode(value)
        case .object(let value): try container.encode(value)
        }
    }

    var stringValue: String? {
        if case .string(let value) = self { return value }
        return nil
    }

    /// How a variable reads inside an activity sentence.
    var displayString: String {
        switch self {
        case .string(let value): return value
        case .number(let value): return value == value.rounded() ? String(Int(value)) : String(value)
        case .bool(let value): return value ? "true" : "false"
        case .null: return ""
        case .array, .object: return ""
        }
    }
}

/// Timestamps arrive as ISO 8601 strings, with or without fractional seconds.
enum ISODate {
    private static let fractional: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return formatter
    }()
    private static let plain: ISO8601DateFormatter = {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime]
        return formatter
    }()
    /// A naive timestamp with no zone designator, as some servers write.
    private static let naive: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ss.SSSSSS"
        return formatter
    }()
    private static let naiveSeconds: DateFormatter = {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd'T'HH:mm:ss"
        return formatter
    }()

    static func parse(_ value: String?) -> Date? {
        guard let value, !value.isEmpty else { return nil }
        if let date = fractional.date(from: value) ?? plain.date(from: value) { return date }
        let trimmed = value.split(separator: ".").first.map(String.init) ?? value
        return naive.date(from: value) ?? naiveSeconds.date(from: trimmed)
    }
}

struct ContactTag: Codable, Equatable, Identifiable {
    var id: String
    var name: String
    var color: String
    var contactCount: Int
    var routeTeamId: String?
    var routeTeamName: String?
    var routeAssigneeId: String?
    var routeAssigneeName: String?
}

struct ContactTagCreate: Codable { var name: String; var color: String? }
struct ContactTagUpdate: Codable { var name: String?; var color: String? }

struct CannedReplyCreate: Codable { var shortcut: String; var content: String }
struct CannedReplyUpdate: Codable { var shortcut: String?; var content: String? }

struct ContactTagsSet: Codable { var tagIds: [String] }

struct TemplateHeaderIn: Codable {
    var format: String
    var text: String = ""
    /// The sample handle from the upload endpoint, for media headers.
    var handle: String = ""
}

struct TemplateButtonIn: Codable {
    var type: String
    var text: String = ""
    var url: String = ""
    var phoneNumber: String = ""
    /// The URL suffix example or the copy code example.
    var example: String = ""
}

struct TemplateCreate: Codable {
    var name: String
    var language: String
    var category: String
    var header: TemplateHeaderIn?
    var body: String
    var footer: String
    var buttons: [TemplateButtonIn]
    /// One example per variable, by its name (or number).
    var examples: [String: String]
}

struct TemplateSampleOut: Codable { var handle: String }

/// One place a hosted sign-in opened: the server the app talks to from now on, and its session.
struct HostedAccount: Codable, Equatable, Identifiable {
    var server: String
    var session: Session
    var id: String { "\(server)|\(session.clientId)|\(session.userId ?? "")" }
}

struct HostedSignInResponse: Codable { var accounts: [HostedAccount] }
