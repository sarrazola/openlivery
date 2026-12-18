import XCTest
@testable import Inbox

final class ChannelRulesTests: XCTestCase {
    private let now = ISODate.parse("2026-03-01T12:00:00Z")!

    /// A conversation as the server sends it, with only the fields under test spelled out.
    private func detail(channel: String, mode: String = "human", status: String = "open", extra: String = "") throws -> ConversationDetail {
        let json = """
        {"id":"c1","client_id":"k1","agent_id":"a1","title":"Ana","mode":"\(mode)","status":"\(status)","channel":"\(channel)",
         "preview":"","unread":false,"unread_count":0,"reply_window_open":true,
         "created_at":"2026-03-01T10:00:00Z","updated_at":"2026-03-01T10:00:00Z","messages":[]\(extra.isEmpty ? "" : ",\(extra)")}
        """
        return try APIClient.decoder.decode(ConversationDetail.self, from: Data(json.utf8))
    }

    func testTelegramRepliesFollowTheServerWithoutADeadline() throws {
        var c = try detail(channel: "telegram")
        XCTAssertTrue(InboxRules.isSocialChannel("telegram"))
        XCTAssertFalse(InboxRules.isReplyWindowClosed(c, now: now))
        XCTAssertTrue(InboxRules.canReply(c, now: now))
        XCTAssertFalse(InboxRules.humanWindowOnly(c, now: now))

        c.replyBlockReason = "channel_disconnected"
        XCTAssertTrue(InboxRules.isReplyWindowClosed(c, now: now))

        c.replyBlockReason = nil
        c.replyWindowOpen = false
        XCTAssertTrue(InboxRules.isReplyWindowClosed(c, now: now))
    }

    func testSocialWindowsExpireAndTheHumanOneOutlivesTheAutomated() throws {
        var c = try detail(channel: "instagram")
        c.replyWindowUntil = "2026-03-01T11:00:00Z"
        XCTAssertTrue(InboxRules.isReplyWindowClosed(c, now: now))

        // The automated window closed, which is the reason given, but a person may still write.
        c.replyBlockReason = "reply_window_closed"
        c.humanReplyWindowOpen = true
        c.humanReplyWindowUntil = "2026-03-05T11:00:00Z"
        XCTAssertFalse(InboxRules.isReplyWindowClosed(c, now: now))
        XCTAssertTrue(InboxRules.humanWindowOnly(c, now: now))

        c.humanReplyWindowUntil = "not a date"
        XCTAssertTrue(InboxRules.isReplyWindowClosed(c, now: now))
    }

    func testPhoneCallsAreNotAnsweredInWriting() throws {
        let c = try detail(channel: "phone")
        XCTAssertFalse(InboxRules.acceptsWrittenReplies("phone"))
        XCTAssertTrue(InboxRules.acceptsWrittenReplies("telegram"))
        XCTAssertFalse(InboxRules.isReplyWindowClosed(c, now: now))
        XCTAssertFalse(InboxRules.canReply(c, now: now))
        XCTAssertFalse(InboxRules.inboxChannels.contains("phone"))
        XCTAssertTrue(InboxRules.inboxChannels.contains("telegram"))
    }

    func testChannelNamesSymbolsAndAccountLine() {
        XCTAssertEqual(Conversations.channelLabel("telegram"), "Telegram")
        XCTAssertEqual(Conversations.channelLabel("phone"), Strings.current.channels.phone)
        XCTAssertEqual(Conversations.channelSymbol("telegram"), "paperplane")
        XCTAssertEqual(Conversations.channelSymbol("phone"), "phone")
        XCTAssertEqual(Conversations.channelLine("telegram", account: "@shop_bot"), "Telegram · @shop_bot")
        XCTAssertEqual(Conversations.channelLine("telegram", account: nil), "Telegram")
        XCTAssertEqual(Conversations.channelLine("telegram", account: "  "), "Telegram")
    }

    func testCallFactsSourceAndButtonsDecodeAndSurviveTheListShape() throws {
        let extra = """
        "account_label":"···4567","phone_pause_until":"2026-03-01T12:30:00Z",
        "acquisition":{"source_type":"ad","headline":"Spring sale","source_url":"https://example.com/ad","ctwa_clid":"x","extra":7},
        "phone_call":{"caller":"+573001234567","started_at":"2026-03-01T10:00:00Z","ended_at":"2026-03-01T10:02:05Z","duration_seconds":125,"cost_usd":0.0421,"summary":"Asked for opening hours."}
        """
        var c = try detail(channel: "phone", extra: extra)
        XCTAssertEqual(c.phoneCall?.caller, "+573001234567")
        XCTAssertEqual(c.phoneCall.flatMap(\.durationSeconds).map(InboxRules.callDuration), "2:05")
        XCTAssertEqual(c.phoneCall.flatMap(\.costUsd).map(InboxRules.callCost), "$0.042")
        XCTAssertEqual(c.acquisition, Acquisition(sourceType: "ad", sourceUrl: "https://example.com/ad", headline: "Spring sale"))

        let row = c.summary
        XCTAssertEqual(row.accountLabel, "···4567")
        XCTAssertEqual(row.acquisition?.headline, "Spring sale")
        XCTAssertEqual(ConversationDetail(opening: row).phonePauseUntil, "2026-03-01T12:30:00Z")

        let message = #"{"id":"m1","role":"assistant","kind":"message","content":"Hi","sender_type":"human","created_at":"2026-03-01T10:00:00Z","attachments":[],"buttons":[{"type":"QUICK_REPLY","text":"Yes"},{"type":"COPY_CODE","text":"SPRING10"},{"type":"URL"}]}"#
        c.messages = [try APIClient.decoder.decode(Message.self, from: Data(message.utf8))]
        let buttons = try XCTUnwrap(c.messages.first?.buttons)
        XCTAssertEqual(buttons.map { InboxRules.buttonLabel($0, copyCode: "Copy offer code") }, ["Yes", "Copy offer code", ""])
        XCTAssertEqual(buttons.map(InboxRules.buttonSymbol), ["arrowshape.turn.up.left", "doc.on.doc", "arrow.up.right.square"])

        // What the thread cache writes must read back the same.
        let stored = try APIClient.decoder.decode(ConversationDetail.self, from: APIClient.encoder.encode(c))
        XCTAssertEqual(stored, c)
    }

    func testConversationsSavedBeforeTheseFieldsStillDecode() throws {
        let c = try detail(channel: "whatsapp")
        XCTAssertNil(c.phoneCall)
        XCTAssertNil(c.acquisition)
        XCTAssertNil(c.accountLabel)
        XCTAssertNil(InboxRules.acquisitionSource(c.acquisition))
        XCTAssertNil(InboxRules.phonePauseDeadline(c))
    }

    func testAcquisitionReadsAsAnAdUnlessItWasAPost() {
        XCTAssertEqual(InboxRules.acquisitionSource(Acquisition(sourceType: "post")), .post)
        XCTAssertEqual(InboxRules.acquisitionSource(Acquisition(sourceType: "ad")), .ad)
        XCTAssertEqual(InboxRules.acquisitionSource(Acquisition(sourceType: "story")), .ad)
        XCTAssertNil(InboxRules.acquisitionSource(Acquisition(sourceType: "", headline: "x")))
        XCTAssertEqual(InboxRules.acquisitionDetail(Acquisition(sourceUrl: "https://example.com", headline: "")), "https://example.com")
        XCTAssertNil(InboxRules.acquisitionDetail(Acquisition(sourceType: "ad")))
    }

    func testPhonePauseShowsOnlyWhileAPersonHoldsAnOpenConversation() throws {
        let pause = #""phone_pause_until":"2026-03-01T12:30:00Z""#
        XCTAssertEqual(InboxRules.phonePauseDeadline(try detail(channel: "whatsapp", extra: pause)), ISODate.parse("2026-03-01T12:30:00Z"))
        XCTAssertNil(InboxRules.phonePauseDeadline(try detail(channel: "whatsapp", mode: "ai", extra: pause)))
        XCTAssertNil(InboxRules.phonePauseDeadline(try detail(channel: "whatsapp", status: "resolved", extra: pause)))
    }

    func testCallDurationReadsAsMinutesAndSeconds() {
        XCTAssertEqual(InboxRules.callDuration(0), "0:00")
        XCTAssertEqual(InboxRules.callDuration(59.6), "1:00")
        XCTAssertEqual(InboxRules.callDuration(3725), "62:05")
    }
}
