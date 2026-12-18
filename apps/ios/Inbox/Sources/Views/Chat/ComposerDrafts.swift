import Foundation

/// Unsent text and files, kept per conversation.
///
/// The text is written to the device, so it is still there after the app
/// restarts; a staged file is only remembered while the app runs. Signing out
/// and a rejected session remove them, and the key carries the server, the
/// workspace and the person, so a draft written under one account is never
/// shown to the next.
@MainActor
final class ComposerDrafts {
    static let shared = ComposerDrafts()
    static let limit = 50

    struct Draft { var text: String; var file: OutgoingFile? }
    struct Saved: Codable, Equatable { var key: String; var text: String }

    nonisolated(unsafe) static var file: URL = SnapshotStore.directory.appending(path: "drafts.v1.json")
    // One lane, so a removal always lands after a write that was already on its way.
    private static let disk = DispatchQueue(label: "inbox.drafts", qos: .utility)

    private var drafts: [String: Draft] = [:]
    private var order: [String] = []
    private var restored = false
    private var pendingWrite: Task<Void, Never>?
    private(set) var epoch = 0

    func get(_ key: String) -> Draft? {
        restore()
        return drafts[key]
    }

    func set(_ key: String, _ draft: Draft) {
        restore()
        if draft.text.isEmpty && draft.file == nil {
            remove(key)
            return
        }
        if drafts[key] == nil { order.append(key) }
        drafts[key] = draft
        while order.count > ComposerDrafts.limit, let oldest = order.first {
            order.removeFirst()
            drafts.removeValue(forKey: oldest)
        }
        persist()
    }

    func remove(_ key: String) {
        restore()
        drafts.removeValue(forKey: key)
        order.removeAll { $0 == key }
        persist()
    }

    func clear() {
        drafts.removeAll()
        order.removeAll()
        restored = true
        epoch += 1
        pendingWrite?.cancel()
        let file = ComposerDrafts.file
        ComposerDrafts.disk.async { try? FileManager.default.removeItem(at: file) }
    }

    private func restore() {
        guard !restored else { return }
        restored = true
        for row in ComposerDrafts.read(ComposerDrafts.file) {
            drafts[row.key] = Draft(text: row.text, file: nil)
            order.append(row.key)
        }
    }

    /// Typing lands here on every keystroke; the file is written once it pauses.
    private func persist() {
        let rows = order.compactMap { key in drafts[key].flatMap { $0.text.isEmpty ? nil : Saved(key: key, text: $0.text) } }
        let file = ComposerDrafts.file
        let written = epoch
        pendingWrite?.cancel()
        pendingWrite = Task {
            try? await Task.sleep(for: .milliseconds(400))
            // A sign-out in the meantime owns the file now.
            guard !Task.isCancelled, written == epoch else { return }
            ComposerDrafts.disk.async { ComposerDrafts.write(rows, to: file) }
        }
    }

    /// What a file holds, newest last; a missing, corrupt or older file is no drafts.
    nonisolated static func read(_ file: URL) -> [Saved] {
        guard let data = try? Data(contentsOf: file), let rows = try? JSONDecoder().decode([Saved].self, from: data) else { return [] }
        return Array(rows.filter { !$0.text.isEmpty }.suffix(limit))
    }

    nonisolated static func write(_ rows: [Saved], to file: URL) {
        guard !rows.isEmpty else {
            try? FileManager.default.removeItem(at: file)
            return
        }
        do {
            try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(rows).write(to: file, options: [.atomic, .completeFileProtection])
            var url = file
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? url.setResourceValues(values)
        } catch {}
    }
}
