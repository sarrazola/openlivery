import SwiftUI

/// The conversation's summary, for the team only.
///
/// Reading the stored one is free. Writing one is a model call, so it happens
/// only when the person asked for it: by opening this from "Summarize" when
/// nothing is stored yet, or by tapping Update on one that new messages have
/// overtaken. A stored summary is shown as it is, never rewritten on its own.
struct ConversationSummaryView: View {
    let conversationId: String
    let server: String
    let session: Session
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent
    @State private var data: ConversationSummary?
    @State private var reading = true
    @State private var writing = false
    @State private var error: String?

    private var meta: String? {
        let c = ChatStrings.current
        guard let data, let at = data.summaryAt else { return nil }
        let counted = c.summaryMeta
            .replacingOccurrences(of: "{count}", with: String(data.messageCount))
            .replacingOccurrences(of: "{when}", with: "\(When.shortDate(at)) \(When.time(at))")
        return [data.summaryBy, counted].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var body: some View {
        let c = ChatStrings.current
        let lines = InboxRules.summaryLines(data?.summary)
        VStack(alignment: .leading, spacing: 10) {
            if reading || writing {
                HStack(spacing: 10) {
                    ProgressView().tint(accent.color)
                    if writing { Text(c.summaryWriting).foregroundStyle(accent.palette.muted) }
                }
                .frame(maxWidth: .infinity).padding(24)
                .accessibilityElement(children: .combine)
            }
            if let error {
                ErrorNotice(message: error, retryLabel: c.retry, retry: { Task { if data == nil { await read() } else { await write() } } })
            }
            if !writing, !lines.isEmpty {
                if let meta { Text(meta).font(.caption).foregroundStyle(accent.palette.muted) }
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    HStack(alignment: .top, spacing: 8) {
                        Text("•").foregroundStyle(accent.color)
                        Text(line).foregroundStyle(accent.palette.ink).textSelection(.enabled)
                    }
                }
                if data?.stale == true {
                    Text(c.summaryStale).font(.footnote.weight(.semibold)).foregroundStyle(accent.palette.ink).padding(.top, 10)
                    ActionRow(label: c.summaryUpdate, symbol: "arrow.clockwise") { Task { await write() } }
                }
                Text(c.summaryPrivate).font(.caption).foregroundStyle(accent.palette.muted).padding(.top, 10)
            }
        }
        .task { await read() }
    }

    private func report(_ error: Error, fallback: String) {
        if let failure = error as? APIError, failure.isUnauthorized { model.expireSession() }
        self.error = (error as? APIError)?.message ?? fallback
    }

    private func read() async {
        reading = true
        error = nil
        do {
            let stored = try await PortalAPI.conversationSummary(server, session, id: conversationId)
            data = stored
            reading = false
            // Nothing stored yet: opening this was the request to write one.
            if (stored.summary ?? "").isEmpty { await write() }
        } catch is CancellationError {
            reading = false
        } catch {
            reading = false
            report(error, fallback: ChatStrings.current.summaryFailed)
        }
    }

    private func write() async {
        guard !writing else { return }
        writing = true
        error = nil
        defer { writing = false }
        do {
            data = try await PortalAPI.summarize(server, session, id: conversationId, language: AppLocale.languageCode)
        } catch is CancellationError {
        } catch {
            report(error, fallback: ChatStrings.current.summaryFailed)
        }
    }
}
