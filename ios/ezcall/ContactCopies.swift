import Contacts
import SwiftUI

@MainActor
final class ContactCopies: ObservableObject {
    static let shared = ContactCopies()

    enum Status: Equatable, Sendable { case idle, working, copied(Int), permission, failure, cleanupPermission, cleanupFailure }

    @Published private(set) var enabled = UserDefaults.standard.bool(forKey: "contactCopiesEnabled")
    @Published private(set) var status = Status.idle
    private let store = ContactCopyStore()
    private var work: Task<Void, Never>?

    func enable() async -> Bool {
        if CNContactStore.authorizationStatus(for: .contacts) == .notDetermined {
            _ = try? await CNContactStore().requestAccess(for: .contacts)
        }
        guard CNContactStore.authorizationStatus(for: .contacts) == .authorized else {
            status = .permission
            return false
        }
        setEnabled(true)
        status = .idle
        return true
    }

    func pause() {
        guard enabled else { return }
        work?.cancel()
        if status == .working { status = .idle }
    }

    func stop() {
        setEnabled(false)
        resumeCleanup()
    }

    func resumeCleanup() {
        if !enabled { reconcile(nil) }
    }

    func refresh(from contacts: [RelayContact]) {
        if enabled { reconcile(contacts) }
    }

    private func setEnabled(_ value: Bool) {
        enabled = value
        UserDefaults.standard.set(value, forKey: "contactCopiesEnabled")
    }

    private func reconcile(_ contacts: [RelayContact]?) {
        work?.cancel()
        if contacts != nil { status = .working }
        work = Task {
            let update = await store.reconcile(contacts)
            if !Task.isCancelled { status = update }
        }
    }
}

private actor ContactCopyStore {
    private static let author = "app.xcall.easycall-contacts"
    private static let markerPrefix = "x-easycall-managed:"
    private let store = CNContactStore()
    private var file: URL { URL.applicationSupportDirectory.appending(path: "EasyCallContactCopies.json") }

    private struct Entry: Codable {
        let marker: String
        var identifier: String?
    }

    private struct Ledger: Codable {
        var group: String?
        var container: String?
        var historyToken: Data?
        var entries: [String: Entry] = [:]
        var suppressed: Set<String> = []
    }

    private enum Failure: Error { case changed, unverifiableHistory, access }

    func reconcile(_ source: [RelayContact]?) -> ContactCopies.Status {
        do {
            try Task.checkCancellation()
            var ledger = try load()
            let access = ContactRules.copyAccess(enabled: source != nil, verifiedSnapshot: source != nil,
                fullAccess: CNContactStore.authorizationStatus(for: .contacts) == .authorized,
                hasManaged: !ledger.entries.isEmpty || !ledger.suppressed.isEmpty)
            switch access {
            case .wait: return .idle
            case .permission: return source == nil ? .cleanupPermission : .permission
            case .clean, .apply: break
            }

            // Advance the token only after recording which raw rows were changed outside EasyCall.
            guard let before = store.currentHistoryToken else { throw Failure.unverifiableHistory }
            var changed = Set<String>()
            if !ledger.entries.isEmpty {
                guard let token = ledger.historyToken,
                      let history = EZContactHistory.read(store: store, since: token, excludingAuthor: Self.author)
                else { throw Failure.unverifiableHistory }
                changed = history.changedIdentifiers
            }

            let group = try findGroup(ledger.group)
            let members = try group.map { try read(CNContact.predicateForContactsInGroup(withIdentifier: $0.identifier)) } ?? []
            let marked = Dictionary(grouping: members.flatMap { contact in
                contact.urlAddresses.map { ($0.value as String, contact) }
                    .filter { $0.0.hasPrefix(Self.markerPrefix) }
            }, by: { $0.0 })
            var owned: [String: CNContact] = [:]
            for (key, entry) in ledger.entries {
                let hits = marked[entry.marker, default: []]
                if let sole = hits.first, hits.count == 1,
                   ContactRules.isManagedCopy(inGroup: true, marker: sole.0, expectedMarker: entry.marker,
                       identifier: sole.1.identifier, expectedID: entry.identifier,
                       externallyChanged: changed.contains(sole.1.identifier)) {
                    owned[key] = sole.1
                    ledger.entries[key]?.identifier = sole.1.identifier
                } else {
                    if entry.identifier != nil || !hits.isEmpty { ledger.suppressed.insert(key) }
                    ledger.entries.removeValue(forKey: key)
                }
            }

            if let source {
                let ownIDs = Set(owned.values.map(\.identifier))
                var occupied = ContactRules.NumberIndex()
                for personal in try read() where !ownIDs.contains(personal.identifier) {
                    for number in personal.phoneNumbers {
                        if let key = ContactRules.numberKey(number.value.stringValue) { occupied.add(key) }
                    }
                }
                let targets = source.sorted { $0.favoriteKey < $1.favoriteKey }.compactMap { contact -> RelayContact? in
                    guard ContactRules.canCopy(id: contact.id, simulated: contact.simulated),
                          !ledger.suppressed.contains(contact.favoriteKey) else { return nil }
                    let numbers = contact.numbers.filter { number in
                        guard let key = ContactRules.numberKey(number), !occupied.includes(key) else { return false }
                        occupied.add(key)
                        return true
                    }
                    guard !numbers.isEmpty else { return nil }
                    var target = RelayContact(id: contact.id, name: contact.name, numbers: numbers)
                    target.contactKey = contact.contactKey
                    return target
                }
                let desiredKeys = Set(targets.map(\.favoriteKey))
                try apply(targets, removing: owned.filter { !desiredKeys.contains($0.key) },
                          owned: owned, group: group, ledger: &ledger, before: before)
                return .copied(targets.count)
            }

            try apply([], removing: owned, owned: [:], group: group, ledger: &ledger, before: before)
            ledger.suppressed = []
            try save(ledger)
            return .idle
        } catch {
            return source == nil ? .cleanupFailure : .failure
        }
    }

    private func apply(_ targets: [RelayContact], removing: [String: CNContact], owned: [String: CNContact],
                       group previousGroup: CNGroup?, ledger: inout Ledger, before: Data) throws {
        try checkStore(before)
        var group = previousGroup
        var baseline = before
        if !targets.isEmpty && group == nil {
            let local = try store.containers(matching: nil).first { $0.type == .local }
            let container = local?.identifier ?? store.defaultContainerIdentifier()
            let created = CNMutableGroup()
            created.name = "EasyCall"
            let request = CNSaveRequest()
            request.transactionAuthor = Self.author
            request.add(created, toContainerWithIdentifier: container)
            try store.execute(request)
            group = created
            ledger.group = created.identifier
            ledger.container = container
            guard let token = store.currentHistoryToken else { throw Failure.unverifiableHistory }
            baseline = token
        }

        let request = CNSaveRequest()
        request.transactionAuthor = Self.author
        var changes = !removing.isEmpty
        for contact in removing.values {
            guard let mutable = contact.mutableCopy() as? CNMutableContact else { throw Failure.changed }
            request.delete(mutable)
        }
        for target in targets {
            let key = target.favoriteKey
            if let existing = owned[key] {
                guard existing.givenName != target.name ||
                    existing.phoneNumbers.map({ $0.value.stringValue }).sorted() != target.numbers.sorted() else { continue }
                guard let mutable = existing.mutableCopy() as? CNMutableContact else { throw Failure.changed }
                fill(mutable, from: target)
                request.update(mutable)
                changes = true
            } else if let group, let container = ledger.container {
                let marker = Self.markerPrefix + UUID().uuidString
                let copy = CNMutableContact()
                fill(copy, from: target)
                copy.urlAddresses = [CNLabeledValue(label: "EasyCall", value: marker as NSString)]
                ledger.entries[key] = Entry(marker: marker, identifier: nil)
                request.add(copy, toContainerWithIdentifier: container)
                request.addMember(copy, to: group)
                changes = true
            }
        }

        // Journal new membership markers before writing to Contacts so an interrupted copy can be cleaned.
        ledger.historyToken = baseline
        try save(ledger)
        if changes {
            try checkStore(baseline)
            try store.execute(request)
        }
        for key in removing.keys { ledger.entries.removeValue(forKey: key) }
        if !removing.isEmpty { try save(ledger) }
    }

    private func checkStore(_ token: Data) throws {
        try Task.checkCancellation()
        guard CNContactStore.authorizationStatus(for: .contacts) == .authorized else { throw Failure.access }
        guard store.currentHistoryToken == token else { throw Failure.changed }
    }

    private func fill(_ copy: CNMutableContact, from source: RelayContact) {
        copy.givenName = source.name
        copy.phoneNumbers = source.numbers.map {
            CNLabeledValue(label: CNLabelOther, value: CNPhoneNumber(stringValue: $0))
        }
    }

    private func findGroup(_ id: String?) throws -> CNGroup? {
        guard let id else { return nil }
        return try store.groups(matching: CNGroup.predicateForGroups(withIdentifiers: [id])).first
    }

    private func read(_ predicate: NSPredicate? = nil) throws -> [CNContact] {
        var keys = [CNContactIdentifierKey, CNContactPhoneNumbersKey]
        if predicate != nil { keys += [CNContactGivenNameKey, CNContactUrlAddressesKey] }
        let request = CNContactFetchRequest(keysToFetch: keys.map { $0 as NSString })
        request.predicate = predicate
        request.unifyResults = false
        var contacts: [CNContact] = []
        try store.enumerateContacts(with: request) { contact, _ in contacts.append(contact) }
        return contacts
    }

    private func load() throws -> Ledger {
        guard FileManager.default.fileExists(atPath: file.path) else { return Ledger() }
        return try JSONDecoder().decode(Ledger.self, from: Data(contentsOf: file))
    }

    private func save(_ ledger: Ledger) throws {
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(ledger).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
}
