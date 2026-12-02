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
        print("DialLink checks passed (\(cases.count) cases).")
    }
}
