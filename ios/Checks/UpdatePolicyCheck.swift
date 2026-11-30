import Foundation

@main
struct UpdatePolicyCheck {
    static func main() throws {
        let shippedPolicy = try Data(contentsOf: URL(fileURLWithPath: "docs/ios-update.json"))
        precondition(IOSUpdatePolicy.decodeMinimumSupportedBuild(from: shippedPolicy) != nil)
        precondition(IOSUpdatePolicy.requiresUpdate(installedBuild: 47, minimumSupportedBuild: 48))
        precondition(!IOSUpdatePolicy.requiresUpdate(installedBuild: 48, minimumSupportedBuild: 48))
        precondition(!IOSUpdatePolicy.requiresUpdate(installedBuild: 49, minimumSupportedBuild: 48))
        precondition(!IOSUpdatePolicy.requiresUpdate(installedBuild: 47, minimumSupportedBuild: 0))
        precondition(!IOSUpdatePolicy.requiresUpdate(installedBuild: nil, minimumSupportedBuild: 48))
        let update = Data(#"{"minimumSupportedBuild":48}"#.utf8)
        precondition(IOSUpdatePolicy.decodeMinimumSupportedBuild(from: update) == 48)
        for invalid in [#"{}"#, #"{"minimumSupportedBuild":-1}"#, #"{"minimumSupportedBuild":"48"}"#] {
            precondition(IOSUpdatePolicy.decodeMinimumSupportedBuild(from: Data(invalid.utf8)) == nil)
        }
    }
}
