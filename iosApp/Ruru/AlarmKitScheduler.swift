import Foundation
import RuruShared

#if canImport(AlarmKit)
import AlarmKit
import SwiftUI

/// Nothing extra is kept with an alarm.
@available(iOS 26.1, *)
struct RuruAlarmMetadata: AlarmMetadata {}

/// Wake alarms through the system's own alarm (AlarmKit, iOS 26.1 and later). They ring through
/// Silent mode and Focus, which a notification can't do. It implements the Kotlin
/// `IosAlarmScheduler` (app/shared iosMain) and RuruApp installs it in `IosSleepHooks`.
@available(iOS 26.1, *)
final class AlarmKitScheduler: NSObject, IosAlarmScheduler {
    func ringsThroughSilent() -> Bool { true }

    func requestPermission(done: @escaping (KotlinBoolean) -> Void) {
        Task {
            let state = try? await AlarmManager.shared.requestAuthorization()
            done(KotlinBoolean(bool: state == .authorized))
        }
    }

    /// The last change that was asked for. Every change waits for the one before it, so two changes in quick
    /// succession (a launch and an edit) can never both be half-way through scheduling, which doubled alarms.
    private var tail: Task<Void, Never>?
    private let tailLock = NSLock()

    private func enqueue(_ work: @escaping () async -> Void) {
        tailLock.lock()
        let previous = tail
        tail = Task {
            await previous?.value
            await work()
        }
        tailLock.unlock()
    }

    func replaceAll(rings: [IosAlarmRing], done: @escaping (KotlinBoolean) -> Void) {
        enqueue { [self] in
            cancelAllNow()
            var allSet = true
            for ring in rings {
                do {
                    try await schedule(ring)
                } catch {
                    allSet = false
                }
            }
            done(KotlinBoolean(bool: allSet))
        }
    }

    func cancelAll() {
        enqueue { [self] in
            cancelAllNow()
        }
    }

    private func cancelAllNow() {
        for alarm in (try? AlarmManager.shared.alarms) ?? [] {
            try? AlarmManager.shared.cancel(id: alarm.id)
        }
    }

    private func schedule(_ ring: IosAlarmRing) async throws {
        let when: Alarm.Schedule
        if ring.isoDays.isEmpty {
            when = .fixed(Date(timeIntervalSince1970: Double(ring.atMillis) / 1000.0))
        } else {
            let days = ring.isoDays.compactMap { Self.weekday($0.intValue) }
            let time = Alarm.Schedule.Relative.Time(hour: Int(ring.hour), minute: Int(ring.minute))
            when = .relative(Alarm.Schedule.Relative(time: time, repeats: .weekly(days)))
        }
        let alert = AlarmPresentation.Alert(title: LocalizedStringResource(stringLiteral: ring.title))
        let attributes = AlarmAttributes<RuruAlarmMetadata>(
            presentation: AlarmPresentation(alert: alert),
            tintColor: Color.blue
        )
        let configuration = AlarmManager.AlarmConfiguration<RuruAlarmMetadata>.alarm(
            schedule: when,
            attributes: attributes
        )
        _ = try await AlarmManager.shared.schedule(id: UUID(), configuration: configuration)
    }

    /// ISO weekday (Monday = 1 ... Sunday = 7) as the system's weekday.
    private static func weekday(_ iso: Int) -> Locale.Weekday? {
        let days: [Locale.Weekday] = [.monday, .tuesday, .wednesday, .thursday, .friday, .saturday, .sunday]
        return (1...7).contains(iso) ? days[iso - 1] : nil
    }
}
#endif
