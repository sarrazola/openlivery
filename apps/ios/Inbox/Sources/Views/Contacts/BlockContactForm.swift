import SwiftUI

/// Blocks a contact, from the directory and from a thread.
///
/// A soft block stays inside the inbox: messages are kept, nobody answers and
/// the person notices nothing. A hard block also puts them on WhatsApp's own
/// block list, which WhatsApp accepts only for someone who wrote to an API
/// number in the last 24 hours, so the server is asked first and the hard
/// block is offered only when it can go through.
struct BlockContactForm: View {
    let contactId: String
    let name: String
    /// The contact is already soft-blocked: only the hard block is on offer.
    var upgrade = false
    let server: String
    let session: Session
    /// Shared with the sheet that hosts the form, so it stays up while the request runs.
    @Binding var busy: Bool
    let onBlocked: (Contact) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.accent) private var accent
    @State private var options: ContactBlockOptions?
    @State private var hard: Bool
    @State private var error: String?

    init(contactId: String, name: String, upgrade: Bool = false, server: String, session: Session, busy: Binding<Bool>, onBlocked: @escaping (Contact) -> Void) {
        self.contactId = contactId
        self.name = name
        self.upgrade = upgrade
        self.server = server
        self.session = session
        _busy = busy
        self.onBlocked = onBlocked
        _hard = State(initialValue: upgrade)
    }

    private var hardAvailable: Bool { options?.hardAvailable ?? false }
    private var wantsHard: Bool { hard && hardAvailable }

    private var unavailableReason: String? {
        let s = ContactsStrings.current
        guard let options, !options.hardAvailable else { return nil }
        switch options.hardUnavailableReason {
        case "no_whatsapp_api": return s.blockHardNoWhatsapp
        case "window_closed": return s.blockHardWindow
        default: return nil
        }
    }

    var body: some View {
        let s = ContactsStrings.current
        VStack(alignment: .leading, spacing: 8) {
            Text((upgrade ? s.blockUpgradeTitle : s.blockTitle).replacingOccurrences(of: "{name}", with: name))
                .font(.title3.weight(.semibold)).foregroundStyle(accent.palette.ink).padding(.bottom, 6)
            if !upgrade {
                ChoiceRow(label: s.blockSoft, subtitle: s.blockSoftCopy, selected: !wantsHard, disabled: busy) { hard = false }
            }
            ChoiceRow(label: s.blockHard, subtitle: [s.blockHardCopy, unavailableReason].compactMap { $0 }.joined(separator: "\n\n"),
                      selected: wantsHard, disabled: busy || !hardAvailable) { hard = true }
                .opacity(hardAvailable ? 1 : 0.55)
            Text(s.blockUnblockCopy).font(.footnote).foregroundStyle(accent.palette.muted).padding(.top, 6)
            if let error { Text(error).foregroundStyle(accent.palette.danger) }
            PrimaryButton(label: s.block, busy: busy, disabled: options == nil || (upgrade && !hardAvailable), brandHex: Theme.dangerHex) {
                Task { await block() }
            }
            .padding(.top, 14)
        }
        .task {
            do {
                options = try await PortalAPI.blockOptions(server, session, contactId: contactId)
            } catch is CancellationError {
            } catch let failure as APIError where failure.isUnauthorized {
                model.expireSession()
            } catch {
                // Without an answer the soft block still works; the hard one stays off.
                options = ContactBlockOptions(hardAvailable: false, hardUnavailableReason: nil)
            }
        }
    }

    private func block() async {
        guard !busy else { return }
        busy = true
        error = nil
        do {
            let updated = try await PortalAPI.setBlocked(server, session, contactId: contactId, blocked: true, hard: wantsHard)
            busy = false
            onBlocked(updated)
        } catch {
            busy = false
            if let failure = error as? APIError, failure.isUnauthorized { model.expireSession() }
            self.error = (error as? APIError)?.message ?? ContactsStrings.current.blockFailed
        }
    }
}
