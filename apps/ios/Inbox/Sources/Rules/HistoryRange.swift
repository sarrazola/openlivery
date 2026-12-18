import Foundation

/// The ranges of days a contact's conversation history can be narrowed to.
///
/// Days are the phone's own calendar days, both ends included, sent as
/// `yyyy-MM-dd` the way the server reads them.
enum HistoryRange {
    enum Preset: CaseIterable { case last7, last30, thisMonth, lastMonth }

    struct Days: Equatable {
        var since: String
        var until: String
    }

    private static func iso(_ date: Date, _ calendar: Calendar) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", parts.year ?? 0, parts.month ?? 0, parts.day ?? 0)
    }

    static func days(_ preset: Preset, today: Date = Date(), calendar: Calendar = .current) -> Days {
        let monthStart = calendar.date(from: calendar.dateComponents([.year, .month], from: today)) ?? today
        switch preset {
        case .last7: return days(from: calendar.date(byAdding: .day, value: -6, to: today) ?? today, to: today, calendar: calendar)
        case .last30: return days(from: calendar.date(byAdding: .day, value: -29, to: today) ?? today, to: today, calendar: calendar)
        case .thisMonth: return days(from: monthStart, to: today, calendar: calendar)
        case .lastMonth:
            let start = calendar.date(byAdding: .month, value: -1, to: monthStart) ?? monthStart
            let end = calendar.date(byAdding: .day, value: -1, to: monthStart) ?? monthStart
            return days(from: start, to: end, calendar: calendar)
        }
    }

    /// Any two days, oldest first whichever way they were picked.
    static func days(from: Date, to: Date, calendar: Calendar = .current) -> Days {
        let (first, last) = from <= to ? (from, to) : (to, from)
        return Days(since: iso(first, calendar), until: iso(last, calendar))
    }

    /// `3 Mar – 9 Mar`, for the control that shows a range is on.
    static func label(_ days: Days) -> String {
        "\(Reports.dayLabel(days.since)) – \(Reports.dayLabel(days.until))"
    }
}
