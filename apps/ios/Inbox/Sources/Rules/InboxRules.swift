import Foundation

/// Rules shared by inbox lists and thread actions.
///
/// The server enforces all of them. They are mirrored here so the composer can
/// close itself between polling ticks, instead of offering a reply the server
/// is about to refuse.
enum InboxRules {
    /// The channels whose reply window the server decides conversation by conversation.
    static func isSocialChannel(_ channel: String) -> Bool { channel == "instagram" || channel == "messenger" || channel == "telegram" }
    static func isWhatsApp(_ channel: String) -> Bool { channel == "whatsapp" || channel == "whatsapp_cloud" }
    /// The channels the inbox list and a team can be narrowed to. Phone calls
    /// show in the list but the server does not filter by them.
    static let inboxChannels = ["whatsapp", "whatsapp_cloud", "instagram", "messenger", "telegram", "widget"]
    /// A phone call is spoken: a written reply would be stored and reach nobody.
    static func acceptsWrittenReplies(_ channel: String) -> Bool { channel != "phone" }

    /// Open as the server said, until the deadline it gave. A channel with no
    /// deadline (Telegram) stays open for as long as the server says so.
    private static func windowIsOpen(_ open: Bool?, _ until: String?, now: Date) -> Bool {
        guard open == true else { return false }
        guard let until, !until.isEmpty else { return true }
        guard let deadline = ISODate.parse(until) else { return false }
        return deadline > now
    }

    static func isReplyWindowClosed(_ c: ConversationDetail, now: Date = Date()) -> Bool {
        if isSocialChannel(c.channel) {
            // A closed automated window is not a block while the human one is open.
            if let reason = c.replyBlockReason, !reason.isEmpty, reason != "reply_window_closed" { return true }
            return !windowIsOpen(c.humanReplyWindowOpen, c.humanReplyWindowUntil, now: now)
                && !windowIsOpen(c.replyWindowOpen, c.replyWindowUntil, now: now)
        }
        guard c.channel == "whatsapp_cloud" else { return false }
        if c.replyWindowOpen == false { return true }
        guard let until = ISODate.parse(c.replyWindowUntil) else { return false }
        return until <= now
    }

    static func canReply(_ c: ConversationDetail, now: Date = Date()) -> Bool {
        c.status != .resolved && c.mode == .human && acceptsWrittenReplies(c.channel) && !isReplyWindowClosed(c, now: now)
    }

    static func capabilities(_ c: ConversationDetail) -> ChannelCapabilities {
        if isSocialChannel(c.channel) { return c.channelCapabilities ?? ChannelCapabilities() }
        return (c.channelCapabilities ?? ChannelCapabilities()).merged(over: .everything)
    }

    static func acceptsAttachment(channel: String, capabilities: ChannelCapabilities, mime: String) -> Bool {
        let kind: Bool?
        var isFile = false
        if mime.hasPrefix("image/") { kind = capabilities.image }
        else if mime.hasPrefix("audio/") { kind = capabilities.audio }
        else if mime.hasPrefix("video/") { kind = capabilities.video }
        else { kind = capabilities.file; isFile = true }
        return kind == true && !(channel == "instagram" && isFile && mime != "application/pdf")
    }

    /// The approved human window is open but the automated one is not.
    static func humanWindowOnly(_ c: ConversationDetail, now: Date = Date()) -> Bool {
        isSocialChannel(c.channel) && !isReplyWindowClosed(c, now: now)
            && !windowIsOpen(c.replyWindowOpen, c.replyWindowUntil, now: now)
    }

    /// The deadline of the pause a reply from the phone started, while a person still holds the conversation.
    static func phonePauseDeadline(_ c: ConversationDetail) -> Date? {
        guard c.mode == .human, c.status != .resolved else { return nil }
        return ISODate.parse(c.phonePauseUntil)
    }

    /// `ad` unless the channel said it was a post; nil when the conversation did not start from either.
    enum AcquisitionSource { case ad, post }

    static func acquisitionSource(_ acquisition: Acquisition?) -> AcquisitionSource? {
        guard let type = acquisition?.sourceType, !type.isEmpty else { return nil }
        return type == "post" ? .post : .ad
    }

    /// What the ad said, or where it lives when it carried no headline.
    static func acquisitionDetail(_ acquisition: Acquisition?) -> String? {
        [acquisition?.headline, acquisition?.sourceUrl].compactMap { $0 }.first { !$0.isEmpty }
    }

    /// A copy-code button carries the code as its text, which is not what the customer read on it.
    static func buttonLabel(_ button: MessageButton, copyCode: String) -> String {
        button.type == "COPY_CODE" ? copyCode : button.text
    }

    static func buttonSymbol(_ button: MessageButton) -> String? {
        switch button.type {
        case "QUICK_REPLY": return "arrowshape.turn.up.left"
        case "URL": return "arrow.up.right.square"
        case "PHONE_NUMBER": return "phone"
        case "COPY_CODE": return "doc.on.doc"
        default: return nil
        }
    }

    /// `m:ss`, the way a call log reads.
    static func callDuration(_ seconds: Double) -> String {
        let total = max(0, Int(seconds.rounded()))
        return String(format: "%d:%02d", total / 60, total % 60)
    }

    static func callCost(_ usd: Double) -> String { String(format: "$%.3f", locale: Locale(identifier: "en_US_POSIX"), usd) }

    struct Delivery { let label: String; let symbol: String }

    static func delivery(_ status: String?) -> Delivery? {
        guard let status, !status.isEmpty else { return nil }
        switch status {
        case "read", "delivered": return Delivery(label: status, symbol: "checkmark.circle")
        case "sent": return Delivery(label: "sent", symbol: "checkmark")
        case "failed": return Delivery(label: "failed", symbol: "exclamationmark.circle")
        case "pending": return Delivery(label: "pending", symbol: "clock")
        default: return Delivery(label: "unknown", symbol: "questionmark.circle")
        }
    }

    static func canQuote(_ c: ConversationDetail, _ message: Message, now: Date = Date()) -> Bool {
        canReply(c, now: now) && c.channelCapabilities?.quotes != false && isWhatsApp(c.channel)
            && !message.isActivity && message.role != "system"
    }

    static func canReact(_ c: ConversationDetail, _ message: Message) -> Bool {
        // Reactions are separate from free-form messages and do not use the 24h window.
        c.status != .resolved && c.mode == .human && c.channelCapabilities?.reactions != false && isWhatsApp(c.channel)
            && !message.isActivity && message.role == "user"
    }

    /// The same placeholders the web fills: the contact's details and the operator's name.
    /// `my_name` stays as an alias so replies saved before the rename keep resolving.
    struct CannedVariables { var contactName: String; var contactPhone: String; var contactEmail: String; var agentName: String }

    static func interpolate(_ content: String, _ variables: CannedVariables) -> String {
        let values = [
            "contact_name": variables.contactName, "contact_phone": variables.contactPhone,
            "contact_email": variables.contactEmail, "agent_name": variables.agentName, "my_name": variables.agentName,
        ]
        var result = content
        // Unknown or empty values stay visible so the operator notices and edits before sending.
        for (key, value) in values where !value.isEmpty { result = result.replacingOccurrences(of: "{\(key)}", with: value) }
        return result
    }

    /// A delete is armed by typing its word; case and stray spaces do not count.
    static func confirms(_ typed: String, word: String) -> Bool {
        typed.trimmingCharacters(in: .whitespacesAndNewlines).caseInsensitiveCompare(word) == .orderedSame
    }

    /// A summary arrives as short lines, some carrying a list marker of their own.
    static func summaryLines(_ summary: String?) -> [String] {
        (summary ?? "").split(separator: "\n").map { line in
            line.replacingOccurrences(of: "^\\s*[-*•]\\s*", with: "", options: .regularExpression).trimmingCharacters(in: .whitespaces)
        }.filter { !$0.isEmpty }
    }

    /// A row's time follows the customer's message, never an operator action.
    static func timestamp(_ c: Conversation) -> String {
        [c.lastInboundAt, c.createdAt, c.updatedAt].compactMap { $0 }.first { !$0.isEmpty } ?? ""
    }

    /// Offset pagination can overlap when inbound messages move existing rows.
    static func mergePages(_ previous: [Conversation], _ incoming: [Conversation]) -> [Conversation] {
        var order: [String] = []
        var byId: [String: Conversation] = [:]
        for row in previous + incoming {
            if byId[row.id] == nil { order.append(row.id) }
            byId[row.id] = row
        }
        return order.compactMap { byId[$0] }
    }
}
