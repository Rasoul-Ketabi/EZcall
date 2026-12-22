import Foundation

enum WakeDecision {
    case ignore, end, present

    static func fresh(_ at: Int64, now: Int64) -> Bool {
        let (age, overflow) = now.subtractingReportingOverflow(at)
        return !overflow && (-15_000...30_000).contains(age)
    }

    static func retryUnansweredProbe(ringing: Bool, declining: Bool, busy: Bool) -> Bool {
        !busy && (ringing || declining)
    }

    static func decide(verified: Bool, live: Bool, finished: Bool, mustReport: Bool) -> Self {
        if !mustReport && (!verified || live || finished) { return .ignore }
        if !verified || finished { return .end }
        return .present
    }
}

/// Keep only digests, including when switching between two concurrent calls.
struct RecentAudioKeys {
    private var digests: [Data] = []

    func contains(_ digest: Data) -> Bool { digests.contains(digest) }

    mutating func record(_ digest: Data) {
        digests.append(digest)
        if digests.count > 256 { digests.removeFirst() }
    }
}
