import Foundation

@main
struct DialLinkCheck {
    static func main() {
        let cases: [(String, String?)] = [
            ("tel:+1%20(202)-555.0100", "+12025550100"),
            ("TEL:%DB%B1%DB%B2%DB%B3", "123"),
            ("tel:%2b12025550100", "+12025550100"),
            ("tel:911", "911"),
            ("https://example.com/123", nil),
            ("tel://alice/123", nil),
            ("tel:12+34", nil),
            ("tel:+", nil),
            ("tel:123;ext=45", nil),
            ("tel:123%23", nil),
            ("tel:123?transfer=1", nil),
            ("tel:123%2523", nil),
            ("tel:" + String(repeating: "1", count: 33), nil)
        ]
        for (link, expected) in cases {
            precondition(URL(string: link).flatMap(DialLink.number(from:)) == expected, link)
        }
        let messages: [(String, String?)] = [
            ("im:+1-202-555.0100", "+12025550100"),
            ("IM:%2B12025550100", "+12025550100"),
            ("im:123%23", nil),
            ("im:123?body=hello", nil),
            ("im:123#fragment", nil),
            ("im:123,456", nil),
            ("im://123", nil),
            ("im:alice%2Btest%40example.com", "alice+test@example.com"),
            ("im:alice@example.com?body=hello", nil),
            ("im:alice@example.com%0A", nil),
            ("sms:123", nil),
            ("tel:123", nil),
            ("app.xcall.relay.widget://messages", nil)
        ]
        for (link, expected) in messages {
            precondition(URL(string: link).flatMap(DialLink.messageRecipient(from:)) == expected, link)
        }
        let foreign = "+442079460000"
        let selected = "+12079460000"
        precondition(DialLink.threadAddress(for: selected, among: [foreign]) == selected)
        precondition(DialLink.threadAddress(for: selected, among: [foreign, "+1 (207) 946-0000"]) == "+1 (207) 946-0000")
        precondition(DialLink.threadAddress(for: selected, among: ["+1 (207) 946-0000", selected]) == selected)
        precondition(DialLink.addressKey(selected) != DialLink.addressKey("12079460000"))
        print("Dial and message link checks passed (\(cases.count + messages.count) cases).")
    }
}
