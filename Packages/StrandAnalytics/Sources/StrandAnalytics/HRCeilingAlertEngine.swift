import Foundation

public enum HRCeilingReminderMode: String, CaseIterable, Sendable {
    case standard
    case everyTwoSeconds
    /// ME/CFS pacing mode: requires sustained breach dwell (default 90s) before the first
    /// warning, then repeats unbounded every 15s until heart rate returns to the safe range.
    case pacing
}

/// Pure state machine behind the configurable wrist warning for a heart-rate ceiling breach.
///
/// The caller supplies the already-smoothed live heart rate and resolved ceiling. This type owns no clock,
/// persistence, UI, or haptic transport, so identical timestamped traces always produce identical cues.
public struct HRCeilingAlertEngine {

    public static let recoveryDwellSec = 15
    public static let repeatAfterSec = 60
    public static let frequentRepeatAfterSec = 2
    public static let pacingBreachDwellSec = 90
    public static let pacingRepeatAfterSec = 15
    public static let maxWarningsPerEpisode = 3
    public static let recoveryHysteresisBPM = 3.0
    public static let maxSampleGapSec = 5

    public enum Cue: Equatable, Sendable {
        case warning
        case recovered
    }

    private var breachSince: Int?
    private var recoverySince: Int?
    private var lastWarningAt: Int?
    private var lastSampleAt: Int?
    private(set) public var warningCount = 0

    public init() {}

    /// The engine's whole memory, so a caller that cannot hold the struct between samples (the Android core call)
    /// can carry it as plain values and rebuild an identical engine.
    public struct State: Equatable, Sendable {
        public var breachSince: Int?
        public var recoverySince: Int?
        public var lastWarningAt: Int?
        public var lastSampleAt: Int?
        public var warningCount: Int

        public init(breachSince: Int? = nil, recoverySince: Int? = nil, lastWarningAt: Int? = nil, lastSampleAt: Int? = nil, warningCount: Int = 0) {
            self.breachSince = breachSince
            self.recoverySince = recoverySince
            self.lastWarningAt = lastWarningAt
            self.lastSampleAt = lastSampleAt
            self.warningCount = warningCount
        }
    }

    public init(state: State) {
        breachSince = state.breachSince
        recoverySince = state.recoverySince
        lastWarningAt = state.lastWarningAt
        lastSampleAt = state.lastSampleAt
        warningCount = state.warningCount
    }

    public var state: State {
        State(breachSince: breachSince, recoverySince: recoverySince, lastWarningAt: lastWarningAt, lastSampleAt: lastSampleAt, warningCount: warningCount)
    }

    /// Seconds continuously spent above ceiling before the first warning in `.pacing` mode (0 when not breaching).
    public func breachElapsedSec(now: Int) -> Int {
        guard let since = breachSince else { return 0 }
        return max(0, now - since)
    }

    /// Whether the current continuous episode has already produced a warning and therefore owns the
    /// high-heart-rate haptic vocabulary over a concurrent Live Session cue.
    public var episodeActive: Bool { warningCount > 0 }

    /// Advance the state with a fresh smoothed reading. `nil` or a disabled gate pauses safely and clears
    /// incomplete recovery timers; disabling also ends any previous episode without a recovery buzz.
    public mutating func update(now: Int, bpm: Int?, ceilingBPM: Double, enabled: Bool,
                                reminderMode: HRCeilingReminderMode = .standard,
                                breachDwellSec: Int = HRCeilingAlertEngine.pacingBreachDwellSec,
                                pacingRepeatSec: Int = HRCeilingAlertEngine.pacingRepeatAfterSec) -> Cue? {
        guard enabled, ceilingBPM >= 40, ceilingBPM <= 220 else {
            reset()
            return nil
        }
        guard let bpm, bpm >= 30, bpm <= 220 else {
            breachSince = nil
            recoverySince = nil
            // Anchor both sample continuity and an active reminder episode at the observed gap.
            // Otherwise a reconnect could immediately mature time that elapsed without data.
            lastSampleAt = now
            if episodeActive { lastWarningAt = now }
            return nil
        }

        if let lastSampleAt, now - lastSampleAt > Self.maxSampleGapSec {
            breachSince = nil
            recoverySince = nil
            // Do not let a long data gap mature a reminder while no heart rate was observed.
            if episodeActive { lastWarningAt = now }
        }
        lastSampleAt = now

        let value = Double(bpm)
        if !episodeActive {
            recoverySince = nil
            guard value >= ceilingBPM else {
                breachSince = nil
                return nil
            }
            if reminderMode == .pacing {
                let requiredDwell = max(0, breachDwellSec)
                if breachSince == nil { breachSince = now }
                guard let since = breachSince, now - since >= requiredDwell else { return nil }
            }
            warningCount = 1
            lastWarningAt = now
            return .warning
        }

        let recoveryCeiling = ceilingBPM - Self.recoveryHysteresisBPM
        if value <= recoveryCeiling {
            if recoverySince == nil { recoverySince = now }
            if let since = recoverySince, now - since >= Self.recoveryDwellSec {
                reset()
                return .recovered
            }
            return nil
        }

        recoverySince = nil
        let mayRepeat = reminderMode == .everyTwoSeconds
            || reminderMode == .pacing
            || warningCount < Self.maxWarningsPerEpisode
        let repeatInterval: Int
        switch reminderMode {
        case .everyTwoSeconds: repeatInterval = Self.frequentRepeatAfterSec
        case .pacing: repeatInterval = max(1, pacingRepeatSec)
        case .standard: repeatInterval = Self.repeatAfterSec
        }
        guard value >= ceilingBPM,
              mayRepeat,
              let lastWarningAt,
              now - lastWarningAt >= repeatInterval else { return nil }
        warningCount += 1
        self.lastWarningAt = now
        return .warning
    }

    public mutating func reset() {
        breachSince = nil
        recoverySince = nil
        lastWarningAt = nil
        lastSampleAt = nil
        warningCount = 0
    }

    /// Resolve “above Zone N” through the supplied profile zone set. Zone N is the highest allowed zone,
    /// so its alert boundary is the inclusive lower edge of Zone N+1. Returns nil for invalid selections.
    public static func profileZoneCeiling(zoneSet: HRZoneSet, allowedZone: Int) -> Double? {
        guard (1...4).contains(allowedZone), zoneSet.zones.count == 5 else { return nil }
        return zoneSet.zones[allowedZone].lower
    }
}
