import Foundation

enum DialLink {
    static func number(from url: URL) -> String? {
        value(from: url, scheme: "tel").flatMap(number(from:))
    }

    static func messageRecipient(from url: URL) -> String? {
        guard let value = value(from: url, scheme: "im") else { return nil }
        if let number = number(from: value) { return number }
        let email = #"\A[A-Za-z0-9_+%-]+(?:\.[A-Za-z0-9_+%-]+)*@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+\z"#
        return value.range(of: email, options: .regularExpression) == nil ? nil : value
    }

    private static func value(from url: URL, scheme: String) -> String? {
        guard url.scheme?.lowercased() == scheme, url.absoluteString.utf8.count <= 256 else { return nil }
        return url.absoluteString.dropFirst(scheme.count + 1).removingPercentEncoding
    }

    static func number(from value: String) -> String? {
        var result = ""
        for character in value {
            if character == "+", result.isEmpty {
                result.append(character)
            } else if character.unicodeScalars.count == 1,
                      character.unicodeScalars.allSatisfy(CharacterSet.decimalDigits.contains),
                      let digit = character.wholeNumberValue {
                result.append(String(digit))
            } else if !" -().".contains(character) {
                return nil
            }
        }
        let count = result.first == "+" ? result.count - 1 : result.count
        return (1...32).contains(count) ? result : nil
    }

    static func addressKey(_ address: String) -> String {
        number(from: address) ?? address.lowercased()
    }

    static func threadAddress(for address: String, among threads: [String]) -> String {
        if threads.contains(address) { return address }
        let key = addressKey(address)
        return threads.first { addressKey($0) == key } ?? address
    }
}
