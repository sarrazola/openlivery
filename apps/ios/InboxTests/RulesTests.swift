import XCTest
@testable import Inbox

final class RulesTests: XCTestCase {
    func testHostedServerAcceptsNameOrMatchingAddress() {
        let template = "https://{workspace}.example.com"
        XCTAssertEqual(HostedServer.resolve("Acme", template: template), "https://acme.example.com")
        XCTAssertEqual(HostedServer.resolve("https://acme.example.com", template: template), "https://acme.example.com")
        XCTAssertNil(HostedServer.resolve("https://acme.other.com", template: template))
        XCTAssertNil(HostedServer.resolve("https://acme.example.com/path", template: template))
        XCTAssertNil(HostedServer.resolve("bad name", template: template))
    }

    func testServerNormalization() {
        XCTAssertEqual(APIClient.normalizeServerURL("example.com/"), "https://example.com")
        XCTAssertEqual(APIClient.normalizeServerURL("10.0.0.4:8000"), "http://10.0.0.4:8000")
        XCTAssertEqual(APIClient.normalizeServerURL("https://chat.example.com/api"), "https://chat.example.com")
        XCTAssertEqual(APIClient.normalizeServerURL("   "), "")
    }

    func testPhoneFromWhatsAppAddress() {
        XCTAssertEqual(Conversations.phone(from: "573001234567@s.whatsapp.net"), "+573001234567")
        XCTAssertNil(Conversations.phone(from: "120363@g.us"))
        XCTAssertNil(Conversations.phone(from: "12345@s.whatsapp.net"))
        XCTAssertEqual(Conversations.initial("+573001234567"), "5")
        XCTAssertEqual(Conversations.initial("  ana"), "A")
        XCTAssertEqual(Conversations.initial(""), "?")
    }

    func testPhoneIsCopiedInInternationalFormWhateverItsGrouping() {
        XCTAssertEqual(DialCodes.international("+57 315 883 2190"), "+573158832190")
        XCTAssertEqual(DialCodes.international("573158832190"), "+573158832190")
        XCTAssertEqual(DialCodes.international(" +57-315-883-2190 "), "+573158832190")
        XCTAssertEqual(DialCodes.international("+1 (415) 555 0100"), "+14155550100")
        XCTAssertNil(DialCodes.international(nil))
        XCTAssertNil(DialCodes.international(""))
        XCTAssertNil(DialCodes.international(" – "))
    }

    func testNotificationTargetRequiresMatchingClient() {
        XCTAssertEqual(NotificationTarget.conversationId(in: ["conversation_id": "c1"], clientId: "k1"), "c1")
        XCTAssertEqual(NotificationTarget.conversationId(in: ["conversation_id": "c1", "client_id": "k1"], clientId: "k1"), "c1")
        XCTAssertNil(NotificationTarget.conversationId(in: ["conversation_id": "c1", "client_id": "k2"], clientId: "k1"))
        XCTAssertNil(NotificationTarget.conversationId(in: ["conversation_id": ""], clientId: "k1"))
    }

    func testRichTextStripsMarkers() {
        let text = String(RichText.attributed("hello **bold** and *it* and `code`").characters)
        XCTAssertEqual(text, "hello bold and it and code")
    }

    func testCannedInterpolationLeavesUnknownKeys() {
        let vars = InboxRules.CannedVariables(contactName: "Ana", contactPhone: "+57300", contactEmail: "", agentName: "Juan")
        XCTAssertEqual(InboxRules.interpolate("Hi {contact_name}, {unknown}", vars), "Hi Ana, {unknown}")
        XCTAssertEqual(InboxRules.interpolate("{agent_name} / {my_name} / {contact_phone} / {contact_email}", vars), "Juan / Juan / +57300 / {contact_email}")
    }

    func testDeleteIsArmedOnlyByItsWord() {
        XCTAssertTrue(InboxRules.confirms("delete", word: "delete"))
        XCTAssertTrue(InboxRules.confirms("  Eliminar\n", word: "ELIMINAR"))
        XCTAssertFalse(InboxRules.confirms("", word: "delete"))
        XCTAssertFalse(InboxRules.confirms("delet", word: "delete"))
        XCTAssertFalse(InboxRules.confirms("delete all", word: "delete"))
    }

    func testSummaryLinesDropListMarkersAndBlanks() {
        XCTAssertEqual(InboxRules.summaryLines("- Wants a refund\n\n  * Order 1042\n• Waiting on the courier\nPlain line"),
                       ["Wants a refund", "Order 1042", "Waiting on the courier", "Plain line"])
        XCTAssertEqual(InboxRules.summaryLines(nil), [])
        XCTAssertEqual(InboxRules.summaryLines("  \n"), [])
    }

    func testArchiveReplacesTheStatusFilter() {
        XCTAssertEqual(PortalAPI.conversationQuery(.init(status: .resolved, limit: 40, offset: 0)), "?status=resolved&limit=40&offset=0")
        XCTAssertEqual(PortalAPI.conversationQuery(.init(status: .open, archived: true, limit: 40, offset: 0)), "?archived=1&limit=40&offset=0")
    }

    func testCustomFieldPayloadSendsTheWholeSetOrNothing() {
        let fields = [
            ContactField(key: "favorite_color", label: "Color", kind: "text", description: "", builtin: false),
            ContactField(key: "order_number", label: "Order", kind: "number", description: "", builtin: false),
        ]
        XCTAssertEqual(ContactField.payload(fields, values: ["favorite_color": "  blue ", "stale": "x"]), ["favorite_color": "blue", "order_number": ""])
        XCTAssertNil(ContactField.payload([], values: ["favorite_color": "blue"]))
        // Untouched values are not sent again, so they cannot overwrite a newer one.
        XCTAssertNil(ContactField.payload(fields, values: ["favorite_color": "blue"], stored: ["favorite_color": "blue"]))
        XCTAssertEqual(ContactField.payload(fields, values: ["favorite_color": "red"], stored: ["favorite_color": "blue"]), ["favorite_color": "red", "order_number": ""])
    }

    func testCustomFieldKeysTravelAsWritten() throws {
        let json = #"{"id":"c1","name":"Ana","notes":"","attributes":{"favorite_color":"blue"},"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z","conversation_count":2,"open_count":0,"blocked_at":"2026-01-02T00:00:00Z","hard_blocked":true}"#
        let contact = try APIClient.decoder.decode(Contact.self, from: Data(json.utf8))
        XCTAssertEqual(contact.attributes, ["favorite_color": "blue"])
        XCTAssertTrue(contact.isBlocked)
        XCTAssertEqual(contact.hardBlocked, true)

        let body = try APIClient.encoder.encode(ContactUpdate(attributes: ["favorite_color": "red"]))
        XCTAssertEqual(String(data: body, encoding: .utf8), #"{"attributes":{"favorite_color":"red"}}"#)
    }

    func testDurationFormatting() {
        let s = WorkspaceStrings.en
        XCTAssertEqual(Reports.duration(nil, s), "No data")
        XCTAssertEqual(Reports.duration(45, s), "45 s")
        XCTAssertEqual(Reports.duration(150, s), "3 min")
        XCTAssertEqual(Reports.duration(3900, s), "1 h 5 min")
    }

    func testRichTextLeavesBulletsAndSpacedAsterisksAlone() {
        XCTAssertEqual(String(RichText.attributed("* **Price**: 10 USD").characters), "\u{2022} Price: 10 USD")
        XCTAssertEqual(String(RichText.attributed("2 * 3 = 6 and 4 * 5 = 20").characters), "2 * 3 = 6 and 4 * 5 = 20")
        XCTAssertEqual(String(RichText.attributed("order_id_123 is *ready*").characters), "order_id_123 is ready")
    }
}
