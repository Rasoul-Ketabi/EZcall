import Foundation

struct SMSLocal: Codable {
    var overrides: [String: Bool] = [:]
    var pending: Set<String> = []
    var deleted: Set<String> = []
    var muted: Set<String> = []
    var blocked: Set<String> = []
    var mirrorRead = false
    var pinned: Set<String>? = nil

    mutating func togglePin(_ address: String) {
        var addresses = pinned ?? []
        if addresses.remove(address) == nil { addresses.insert(address) }
        pinned = addresses.isEmpty ? nil : addresses
    }

    func unread(_ sms: RelaySMS) -> Bool {
        if let read = overrides[sms.id] { return !read }
        return sms.direction == "in" && sms.read == false
    }

    mutating func delete(_ ids: Set<String>) {
        deleted.formUnion(ids)
        pending.subtract(ids)
        for id in ids { overrides.removeValue(forKey: id) }
    }
}

struct SMSReadRequest: Encodable {
    struct Item: Encodable { let id: String; let row: Int64 }
    let type = "sms_read"
    let id: String
    let read: Bool
    let items: [Item]
}

struct SMSReadResult: Decodable { let id: String; let applied: [String] }
struct SMSUnreadBatch: Decodable { let rows: [Int64] }

struct SMSPosition: Comparable {
    let date: Int64
    let row: Int64

    init?(_ value: String) {
        let parts = value.split(separator: ":", omittingEmptySubsequences: false)
        guard value.utf8.count <= 39, parts.count == 2, let date = Int64(parts[0]), date >= 0,
              let row = Int64(parts[1]), row >= 0 else { return nil }
        self.date = date
        self.row = row
    }

    init(date: Int64, row: Int64) { self.date = date; self.row = row }

    static func < (left: Self, right: Self) -> Bool {
        (left.date, left.row) < (right.date, right.row)
    }
}

func smsDestination(_ value: String) -> String? {
    let source = value.trimmingCharacters(in: .whitespacesAndNewlines)
    var destination = ""
    for character in source {
        if let digit = character.wholeNumberValue, (0...9).contains(digit) {
            destination.append(String(digit))
        } else if character == "+", destination.isEmpty {
            destination.append(character)
        } else if !character.isWhitespace && !"-().".contains(character) {
            return nil
        }
    }
    let count = destination.count - (destination.hasPrefix("+") ? 1 : 0)
    return (7...15).contains(count) ? destination : nil
}

enum SMSCode {
    static func extract(_ text: String) -> String? {
        guard text.range(of: "code|passcode|otp|verification|کد|رمز|تحقق", options: [.regularExpression, .caseInsensitive]) != nil,
              let regex = try? NSRegularExpression(pattern: #"(?<![\p{L}\p{Nd}])([\p{Nd}]{4,8})(?![\p{L}\p{Nd}])"#)
        else { return nil }
        let matches = regex.matches(in: text, range: NSRange(text.startIndex..., in: text))
        let codes = Set(matches.compactMap { match -> String? in
            guard let range = Range(match.range(at: 1), in: text) else { return nil }
            return text[range].compactMap { $0.wholeNumberValue }.map(String.init).joined()
        })
        return codes.count == 1 ? codes.first : nil
    }
}
