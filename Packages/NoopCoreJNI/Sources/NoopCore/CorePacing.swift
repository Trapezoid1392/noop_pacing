import Foundation
import StrandAnalytics

/// JNI bridge for ME/CFS Visible-style pacing (`PacingEngine`). Pure and store-free.
enum CorePacing {

    static func run(_ op: String, _ args: [String: Any]) -> String? {
        switch op {
        case "pacing.evaluateDay": return evaluateDay(args)
        default: return nil
        }
    }

    static func evaluateDay(_ args: [String: Any]) -> String {
        func int(_ key: String) -> Int? { (args[key] as? NSNumber)?.intValue }
        func dbl(_ key: String) -> Double? { (args[key] as? NSNumber)?.doubleValue }

        let config = PacingConfig(
            activityBpm: int("activityBpm") ?? 80,
            exertionBpm: int("exertionBpm") ?? 105,
            baseDailyBudget: dbl("baseDailyBudget") ?? 15.0,
            autoAdjustBudget: args["autoAdjustBudget"] as? Bool ?? true,
            restPtsPerHour: dbl("restPtsPerHour") ?? 0.0,
            activityPtsPerHour: dbl("activityPtsPerHour") ?? 1.0,
            exertionPtsPerHour: dbl("exertionPtsPerHour") ?? 4.0,
            wakeHour: int("wakeHour") ?? 7,
            bedHour: int("bedHour") ?? 22
        )

        let rawSamples = (args["samples"] as? [[String: Any]]) ?? []
        let samples = rawSamples.compactMap { row -> PacingHrSample? in
            guard let ts = (row["ts"] as? NSNumber)?.intValue,
                  let bpm = (row["bpm"] as? NSNumber)?.doubleValue else { return nil }
            return PacingHrSample(ts: ts, bpm: bpm)
        }

        let summary = PacingEngine.evaluateDay(
            samples: samples,
            config: config,
            dayStartTs: int("dayStartTs") ?? 0,
            nowTs: int("nowTs") ?? 0,
            morningHrv: dbl("morningHrv"),
            baselineHrv: dbl("baselineHrv"),
            morningRhr: dbl("morningRhr"),
            baselineRhr: dbl("baselineRhr"),
            manualBudgetOverride: dbl("manualBudgetOverride")
        )
        return CoreRead.json(summary)
    }
}
