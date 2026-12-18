import XCTest
@testable import Inbox

final class ReportAndContactRulesTests: XCTestCase {
    private var calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(secondsFromGMT: 0)!
        return calendar
    }()

    private func day(_ year: Int, _ month: Int, _ day: Int) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: 12))!
    }

    func testReportListQuerySendsOnlyTheFiltersInUse() {
        var filters = Reports.conversationFilters(PortalAPI.ReportFilters(from: "2026-03-01", to: "2026-03-07", tzOffset: 300), zone: TimeZone(identifier: "America/Bogota")!)
        XCTAssertEqual(PortalAPI.reportConversationsQuery(filters), "?from=2026-03-01&to=2026-03-07&tz=America/Bogota&sort=created_at&order=desc&limit=50&offset=0")

        filters.status = "open"
        filters.mode = "human"
        filters.channel = "telegram"
        filters.assigneeId = "u1"
        filters.teamId = "t1"
        filters.search = "  ana maria "
        filters.limit = 500
        filters.offset = 50
        XCTAssertEqual(
            PortalAPI.reportConversationsQuery(filters),
            "?from=2026-03-01&to=2026-03-07&tz=America/Bogota&status=open&mode=human&channel=telegram&assignee_id=u1&team_id=t1&q=ana%20maria&sort=created_at&order=desc&limit=200&offset=50"
        )
    }

    func testReportRowsDecodeWithTheirSource() throws {
        let json = """
        {"items":[{"id":"c1","created_at":"2026-03-01T10:00:00Z","status":"resolved","mode":"ai","channel":"phone","client_id":"k1",
          "contact_name":"Ana","contact_phone":"+573001234567","first_reply_s":4.5,"resolution_s":null,"inbound":3,"ai_replies":2,"human_replies":0,
          "acquisition":{"source_type":"post","headline":"Spring sale"}}],
         "total":41,"summary":{"conversations":41}}
        """
        let page = try APIClient.decoder.decode(ConversationReportPage.self, from: Data(json.utf8))
        XCTAssertEqual(page.total, 41)
        let row = try XCTUnwrap(page.items.first)
        XCTAssertEqual(row.firstReplyS, 4.5)
        XCTAssertNil(row.resolutionS)
        XCTAssertEqual(InboxRules.acquisitionSource(row.acquisition), .post)
    }

    func testCompactDurationUsesOneUnit() {
        let s = WorkspaceStrings.en
        XCTAssertEqual(Reports.compactDuration(nil, s), "-")
        XCTAssertEqual(Reports.compactDuration(45, s), "45 s")
        XCTAssertEqual(Reports.compactDuration(150, s), "3 min")
        XCTAssertEqual(Reports.compactDuration(5400, s), "1.5 h")
    }

    func testShownOfCountsFromOneOnlyWhenThereAreRows() {
        XCTAssertEqual(Reports.shownOf(WorkspaceStrings.en.shownOf, shown: 50, total: 213), "1–50 of 213")
        XCTAssertEqual(Reports.shownOf(WorkspaceStrings.es.shownOf, shown: 0, total: 0), "0–0 de 0")
    }

    func testMembersAreListedByNameOrEmail() {
        XCTAssertEqual(Reports.memberName(PortalMember(id: "u1", name: "Ana", email: "ana@example.com", availability: .online)), "Ana")
        XCTAssertEqual(Reports.memberName(PortalMember(id: "u2", name: "", email: "leo@example.com", availability: .away)), "leo@example.com")
    }

    func testContactListQueryCarriesTheTag() {
        XCTAssertEqual(PortalAPI.contactsQuery(search: nil, tag: nil, limit: 40, offset: 0), "?limit=40&offset=0")
        XCTAssertEqual(PortalAPI.contactsQuery(search: " ana ", tag: "t1", limit: 40, offset: 40), "?search=ana&tag=t1&limit=40&offset=40")
        XCTAssertEqual(PortalAPI.contactsQuery(search: "", tag: "", limit: 900, offset: -3), "?limit=200&offset=0")
    }

    func testHistoryPresetsCoverWholeLocalDays() {
        let today = day(2026, 3, 15)
        XCTAssertEqual(HistoryRange.days(.last7, today: today, calendar: calendar), HistoryRange.Days(since: "2026-03-09", until: "2026-03-15"))
        XCTAssertEqual(HistoryRange.days(.last30, today: today, calendar: calendar), HistoryRange.Days(since: "2026-02-14", until: "2026-03-15"))
        XCTAssertEqual(HistoryRange.days(.thisMonth, today: today, calendar: calendar), HistoryRange.Days(since: "2026-03-01", until: "2026-03-15"))
        XCTAssertEqual(HistoryRange.days(.lastMonth, today: today, calendar: calendar), HistoryRange.Days(since: "2026-02-01", until: "2026-02-28"))
        // The month before January is in the year before.
        XCTAssertEqual(HistoryRange.days(.lastMonth, today: day(2026, 1, 10), calendar: calendar), HistoryRange.Days(since: "2025-12-01", until: "2025-12-31"))
    }

    func testCustomHistoryRangeReadsOldestFirst() {
        XCTAssertEqual(HistoryRange.days(from: day(2026, 3, 9), to: day(2026, 3, 2), calendar: calendar), HistoryRange.Days(since: "2026-03-02", until: "2026-03-09"))
        XCTAssertEqual(HistoryRange.days(from: day(2026, 3, 2), to: day(2026, 3, 2), calendar: calendar), HistoryRange.Days(since: "2026-03-02", until: "2026-03-02"))
    }
}
