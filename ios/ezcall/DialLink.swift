import Foundation

enum DialLink {
    static func number(from url: URL) -> String? {
        guard url.scheme?.lowercased() == "tel", url.absoluteString.utf8.count <= 256,
              let value = url.absoluteString.dropFirst(4).removingPercentEncoding else { return nil }
        return number(from: value)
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
}
