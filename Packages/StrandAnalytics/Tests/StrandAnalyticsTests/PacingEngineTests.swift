import XCTest
@testable import StrandAnalytics

final class PacingEngineTests: XCTestCase {

    func test_pacing_points_and_morning_stability_budget() {
        let cfg = PacingConfig(activityBpm: 80, exertionBpm: 105, baseDailyBudget: 20.0, autoAdjustBudget: true)
        let dayStart = 1_700_000_000
        var samples: [PacingHrSample] = []
        var t = dayStart + 7 * 3600
        for _ in 0..<12 { samples.append(PacingHrSample(ts: t, bpm: 68)); t += 300 }
        for _ in 0..<12 { samples.append(PacingHrSample(ts: t, bpm: 90)); t += 300 }
        for _ in 0..<6 { samples.append(PacingHrSample(ts: t, bpm: 115)); t += 300 }

        let summary = PacingEngine.evaluateDay(
            samples: samples,
            config: cfg,
            dayStartTs: dayStart,
            nowTs: t,
            morningHrv: 32.5,
            baselineHrv: 50.0,
            morningRhr: 72.0,
            baselineRhr: 64.0
        )

        XCTAssertEqual(summary.stability.score, 1)
        XCTAssertEqual(summary.dailyBudget, 9.0, accuracy: 0.01)
        XCTAssertEqual(summary.pointsUsed, 3.0, accuracy: 0.05)
        XCTAssertEqual(summary.pointsRemaining, 6.0, accuracy: 0.05)
    }
}
