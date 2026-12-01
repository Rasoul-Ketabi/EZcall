import Foundation

struct IOSUpdatePolicy: Decodable {
    static let testFlightURL = URL(string: "https://testflight.apple.com/join/gRnJCZ5E")!
    private static let policyURL = URL(string: "https://ehsatn.github.io/EZcall/ios-update.json")!
    static let installedBuild = (Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String).flatMap { Int($0) }

    let minimumSupportedBuild: Int

    static func requiresUpdate(installedBuild: Int?, minimumSupportedBuild: Int) -> Bool {
        guard let installedBuild, installedBuild > 0 else { return false }
        return installedBuild < minimumSupportedBuild
    }

    static func decodeMinimumSupportedBuild(from data: Data) -> Int? {
        guard let policy = try? JSONDecoder().decode(Self.self, from: data),
              policy.minimumSupportedBuild >= 0 else { return nil }
        return policy.minimumSupportedBuild
    }

    static func fetchMinimumSupportedBuild() async -> Int? {
        #if DEBUG && targetEnvironment(simulator)
        if ProcessInfo.processInfo.arguments.contains("--ui-testing-offline") { return nil }
        #endif
        let request = URLRequest(url: policyURL, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 5)
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              let response = response as? HTTPURLResponse, response.statusCode == 200,
              response.url == policyURL else { return nil }
        return decodeMinimumSupportedBuild(from: data)
    }
}
