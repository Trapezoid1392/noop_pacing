import Foundation

/// ME/CFS and chronic fatigue heart-rate pacing zones modeled after Visible's 3-zone system.
public enum PacingZone: String, Codable, Equatable, Sendable {
    case rest
    case activity
    case exertion
}

/// Morning autonomic stability score (1–5) derived from morning HRV and Resting HR vs personal baseline.
public struct MorningStability: Codable, Equatable, Sendable {
    /// 1 (Crash / Strict Rest) through 5 (Optimal).
    public let score: Int
    /// Multiplier applied to the wearer's base daily PacePoints budget (0.45 ... 1.10).
    public let multiplier: Double
    /// True when at least one morning vital (HRV or RHR) was compared against a personal baseline.
    public let hasBiometrics: Bool
    /// Percentage delta of morning HRV vs baseline (positive = higher HRV = better), nil if unavailable.
    public let hrvDeltaPct: Double?
    /// BPM delta of morning RHR vs baseline (negative = lower RHR = better), nil if unavailable.
    public let rhrDeltaBpm: Double?

    public init(score: Int, multiplier: Double, hasBiometrics: Bool, hrvDeltaPct: Double?, rhrDeltaBpm: Double?) {
        self.score = score
        self.multiplier = multiplier
        self.hasBiometrics = hasBiometrics
        self.hrvDeltaPct = hrvDeltaPct
        self.rhrDeltaBpm = rhrDeltaBpm
    }
}

/// Configuration for PacePoints accumulation and budget scaling.
public struct PacingConfig: Codable, Equatable, Sendable {
    public let activityBpm: Int
    public let exertionBpm: Int
    public let baseDailyBudget: Double
    public let autoAdjustBudget: Bool
    public let restPtsPerHour: Double
    public let activityPtsPerHour: Double
    public let exertionPtsPerHour: Double
    /// Wake hour (0–23) and bedtime hour (0–24) for the ideal time-of-day pace guide line.
    public let wakeHour: Int
    public let bedHour: Int

    public init(
        activityBpm: Int = 80,
        exertionBpm: Int = 105,
        baseDailyBudget: Double = 15.0,
        autoAdjustBudget: Double = true,
        restPtsPerHour: Double = 0.0,
        activityPtsPerHour: Double = 1.0,
        exertionPtsPerHour: Double = 4.0,
        wakeHour: Int = 7,
        bedHour: Int = 22
    ) {
        let clampedExertion = min(max(exertionBpm, 50), 200)
        let clampedActivity = min(max(activityBpm, 40), clampedExertion - 5)
        self.activityBpm = clampedActivity
        self.exertionBpm = clampedExertion
        self.baseDailyBudget = max(1.0, baseDailyBudget)
        self.autoAdjustBudget = autoAdjustBudget
        self.restPtsPerHour = max(0.0, restPtsPerHour)
        self.activityPtsPerHour = max(0.0, activityPtsPerHour)
        self.exertionPtsPerHour = max(0.0, exertionPtsPerHour)
        self.wakeHour = min(max(wakeHour, 0), 22)
        self.bedHour = min(max(bedHour, self.wakeHour + 1), 24)
    }
}

/// A single timestamped HR sample (epoch seconds + BPM).
public struct PacingHrSample: Codable, Equatable, Sendable {
    public let ts: Int
    public let bpm: Double

    public init(ts: Int, bpm: Double) {
        self.ts = ts
        self.bpm = bpm
    }
}

/// One cumulative point along the day's PacePoints curve.
public struct PaceCurvePoint: Codable, Equatable, Sendable {
    public let ts: Int
    public let cumulativePoints: Double

    public init(ts: Int, cumulativePoints: Double) {
        self.ts = ts
        self.cumulativePoints = cumulativePoints
    }
}

/// Full evaluated pacing snapshot for one day.
public struct PacingDaySummary: Codable, Equatable, Sendable {
    public let pointsUsed: Double
    public let dailyBudget: Double
    public let pointsRemaining: Double
    public let percentUsed: Double
    public let idealPaceNow: Double
    public let restMinutes: Double
    public let activityMinutes: Double
    public let exertionMinutes: Double
    public let stability: MorningStability
    public let budgetIsManualOverride: Bool
    public let curve: [PaceCurvePoint]

    public init(
        pointsUsed: Double,
        dailyBudget: Double,
        pointsRemaining: Double,
        percentUsed: Double,
        idealPaceNow: Double,
        restMinutes: Double,
        activityMinutes: Double,
        exertionMinutes: Double,
        stability: MorningStability,
        budgetIsManualOverride: Bool,
        curve: [PaceCurvePoint]
    ) {
        self.pointsUsed = pointsUsed
        self.dailyBudget = dailyBudget
        self.pointsRemaining = pointsRemaining
        self.percentUsed = percentUsed
        self.idealPaceNow = idealPaceNow
        self.restMinutes = restMinutes
        self.activityMinutes = activityMinutes
        self.exertionMinutes = exertionMinutes
        self.stability = stability
        self.budgetIsManualOverride = budgetIsManualOverride
        self.curve = curve
    }
}

/// Pure, database-free Visible-style pacing calculator for ME/CFS energy management.
public enum PacingEngine {

    /// Maximum gap between two consecutive samples integrated as continuous duration (10 minutes).
    public static let maxSampleSpanSec = 600
    /// Default span attributed to an isolated sample or final bucket (5 minutes for 5-min buckets, capped by gap).
    public static let defaultBucketSpanSec = 300

    public static func classify(bpm: Double, config: PacingConfig) -> PacingZone {
        if bpm >= Double(config.exertionBpm) { return .exertion }
        if bpm >= Double(config.activityBpm) { return .activity }
        return .rest
    }

    public static func pointsPerHour(for zone: PacingZone, config: PacingConfig) -> Double {
        switch zone {
        case .rest: return config.restPtsPerHour
        case .activity: return config.activityPtsPerHour
        case .exertion: return config.exertionPtsPerHour
        }
    }

    /// Compute Morning Stability Score (1–5) from morning HRV and RHR compared to personal baselines.
    public static func stability(
        morningHrv: Double?,
        baselineHrv: Double?,
        morningRhr: Double?,
        baselineRhr: Double?
    ) -> MorningStability {
        var components: [Double] = []
        var hrvDeltaPct: Double? = nil
        var rhrDeltaBpm: Double? = nil

        if let hrv = morningHrv, let base = baselineHrv, base > 0 {
            let pct = ((hrv - base) / base) * 100.0
            hrvDeltaPct = pct
            // Normalize: +15% HRV ≈ +1.0, -25% HRV ≈ -1.67
            components.append(pct / 15.0)
        }
        if let rhr = morningRhr, let base = baselineRhr, base > 0 {
            let diff = rhr - base
            rhrDeltaBpm = diff
            // Lower RHR is better: -4 bpm ≈ +1.0, +6 bpm ≈ -1.5
            components.append(-diff / 4.0)
        }

        guard !components.isEmpty else {
            return MorningStability(score: 4, multiplier: 1.0, hasBiometrics: false, hrvDeltaPct: nil, rhrDeltaBpm: nil)
        }

        let composite = components.reduce(0.0, +) / Double(components.count)
        let score: Int
        let multiplier: Double
        switch composite {
        case 0.6...:
            score = 5
            multiplier = 1.10
        case -0.25..<0.6:
            score = 4
            multiplier = 1.00
        case -0.85..<(-0.25):
            score = 3
            multiplier = 0.85
        case -1.50..<(-0.85):
            score = 2
            multiplier = 0.65
        default:
            score = 1
            multiplier = 0.45
        }
        return MorningStability(
            score: score,
            multiplier: multiplier,
            hasBiometrics: true,
            hrvDeltaPct: hrvDeltaPct,
            rhrDeltaBpm: rhrDeltaBpm
        )
    }

    /// Evaluate today's PacePoints, zone durations, cumulative curve, and ideal pace guide.
    public static func evaluateDay(
        samples: [PacingHrSample],
        config: PacingConfig,
        dayStartTs: Int,
        nowTs: Int,
        morningHrv: Double?,
        baselineHrv: Double?,
        morningRhr: Double?,
        baselineRhr: Double?,
        manualBudgetOverride: Double? = nil
    ) -> PacingDaySummary {
        let stabilityResult = stability(
            morningHrv: morningHrv,
            baselineHrv: baselineHrv,
            morningRhr: morningRhr,
            baselineRhr: baselineRhr
        )

        let dailyBudget: Double
        let isManual: Bool
        if let overrideVal = manualBudgetOverride, overrideVal >= 1.0 {
            dailyBudget = round1(overrideVal)
            isManual = true
        } else if config.autoAdjustBudget {
            dailyBudget = round1(max(1.0, config.baseDailyBudget * stabilityResult.multiplier))
            isManual = false
        } else {
            dailyBudget = round1(config.baseDailyBudget)
            isManual = false
        }

        let sorted = samples
            .filter { $0.bpm >= 30.0 && $0.bpm <= 220.0 && $0.ts >= dayStartTs && $0.ts <= nowTs }
            .sorted { $0.ts < $1.ts }

        var totalPoints = 0.0
        var restSec = 0.0
        var activitySec = 0.0
        var exertionSec = 0.0
        var curve: [PaceCurvePoint] = []

        if !sorted.isEmpty {
            curve.append(PaceCurvePoint(ts: sorted[0].ts, cumulativePoints: 0.0))
            for i in 0..<sorted.count {
                let cur = sorted[i]
                let spanSec: Int
                if i + 1 < sorted.count {
                    let gap = sorted[i + 1].ts - cur.ts
                    spanSec = gap > 0 ? min(gap, maxSampleSpanSec) : 0
                } else {
                    let tail = nowTs - cur.ts
                    spanSec = tail > 0 ? min(tail, defaultBucketSpanSec) : 0
                }
                guard spanSec > 0 else { continue }
                let zone = classify(bpm: cur.bpm, config: config)
                let hours = Double(spanSec) / 3600.0
                totalPoints += pointsPerHour(for: zone, config: config) * hours
                switch zone {
                case .rest: restSec += Double(spanSec)
                case .activity: activitySec += Double(spanSec)
                case .exertion: exertionSec += Double(spanSec)
                }
                let endTs = cur.ts + spanSec
                if let last = curve.last, endTs - last.ts >= 900 || i == sorted.count - 1 {
                    curve.append(PaceCurvePoint(ts: endTs, cumulativePoints: round2(totalPoints)))
                }
            }
        }

        let wakeTs = dayStartTs + config.wakeHour * 3600
        let bedTs = dayStartTs + config.bedHour * 3600
        let idealFraction: Double
        if nowTs <= wakeTs {
            idealFraction = 0.0
        } else if nowTs >= bedTs {
            idealFraction = 1.0
        } else {
            idealFraction = Double(nowTs - wakeTs) / Double(max(1, bedTs - wakeTs))
        }
        let idealPaceNow = round1(dailyBudget * idealFraction)
        let roundedUsed = round1(totalPoints)
        let remaining = round1(dailyBudget - roundedUsed)
        let pctUsed = dailyBudget > 0 ? (roundedUsed / dailyBudget) * 100.0 : 0.0

        return PacingDaySummary(
            pointsUsed: roundedUsed,
            dailyBudget: dailyBudget,
            pointsRemaining: remaining,
            percentUsed: round1(pctUsed),
            idealPaceNow: idealPaceNow,
            restMinutes: round1(restSec / 60.0),
            activityMinutes: round1(activitySec / 60.0),
            exertionMinutes: round1(exertionSec / 60.0),
            stability: stabilityResult,
            budgetIsManualOverride: isManual,
            curve: curve
        )
    }

    private static func round1(_ v: Double) -> Double { (v * 10.0).rounded() / 10.0 }
    private static func round2(_ v: Double) -> Double { (v * 100.0).rounded() / 100.0 }
}
