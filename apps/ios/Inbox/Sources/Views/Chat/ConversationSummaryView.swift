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
    @Bindable var store: SummaryStore
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent

    private var meta: String? {
        let c = ChatStrings.current
        guard let data = store.data, let at = data.summaryAt else { return nil }
        let counted = c.summaryMeta
            .replacingOccurrences(of: "{count}", with: String(data.messageCount))
            .replacingOccurrences(of: "{when}", with: "\(When.shortDate(at)) \(When.time(at))")
        return [data.summaryBy, counted].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    var body: some View {
        let c = ChatStrings.current
        let lines = InboxRules.summaryLines(store.data?.summary)
        VStack(alignment: .leading, spacing: 10) {
            if store.reading || store.writing {
                HStack(spacing: 10) {
                    ProgressView().tint(accent.color)
                    if store.writing { Text(c.summaryWriting).foregroundStyle(accent.palette.muted) }
                }
                .frame(maxWidth: .infinity).padding(24)
                .accessibilityElement(children: .combine)
            }
            if let error = store.error {
                ErrorNotice(message: error, retryLabel: c.retry, retry: {
                    if store.data == nil { Task { await store.open(server, session, id: conversationId) } } else { store.write(server, session, id: conversationId) }
                })
            }
            if !store.writing, !lines.isEmpty {
                if let meta { Text(meta).font(.caption).foregroundStyle(accent.palette.muted) }
                ForEach(Array(lines.enumerated()), id: \.offset) { _, line in
                    HStack(alignment: .top, spacing: 8) {
                        Text("•").foregroundStyle(accent.color)
                        Text(line).foregroundStyle(accent.palette.ink).textSelection(.enabled)
                    }
                }
                if store.data?.stale == true {
                    Text(c.summaryStale).font(.footnote.weight(.semibold)).foregroundStyle(accent.palette.ink).padding(.top, 10)
                    ActionRow(label: c.summaryUpdate, symbol: "arrow.clockwise") { store.write(server, session, id: conversationId) }
                }
                Text(c.summaryPrivate).font(.caption).foregroundStyle(accent.palette.muted).padding(.top, 10)
            }
        }
        .task {
            store.onExpired = { model.expireSession() }
            await store.open(server, session, id: conversationId)
        }
    }
}

/// The summary's state belongs to the thread, not to the sheet that shows it.
/// Writing one is a model call: closing the sheet while it runs must neither
/// cancel the request nor let a reopened sheet start a second one.
@MainActor
@Observable
final class SummaryStore {
    var data: ConversationSummary?
    var reading = false
    var writing = false
    var error: String?
    var onExpired: (() -> Void)?

    private func report(_ error: Error) {
        if let failure = error as? APIError, failure.isUnauthorized { onExpired?() }
        self.error = (error as? APIError)?.message ?? ChatStrings.current.summaryFailed
    }

    /// Reads the stored summary; with nothing stored, opening was the request to write one.
    func open(_ server: String, _ session: Session, id: String) async {
        guard !writing else { return }
        reading = true
        error = nil
        do {
            let stored = try await PortalAPI.conversationSummary(server, session, id: id)
            reading = false
            guard !writing else { return }
            data = stored
            if (stored.summary ?? "").isEmpty { write(server, session, id: id) }
        } catch is CancellationError {
            reading = false
        } catch {
            reading = false
            report(error)
        }
    }

    func write(_ server: String, _ session: Session, id: String) {
        guard !writing else { return }
        writing = true
        error = nil
        // Unstructured on purpose: the sheet's own task ends when it closes.
        Task {
            defer { writing = false }
            do { data = try await PortalAPI.summarize(server, session, id: id, language: AppLocale.languageCode) }
            catch is CancellationError {}
            catch { report(error) }
        }
    }
}
