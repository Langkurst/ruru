import SwiftUI
import UIKit
import UserNotifications
import RuruShared

/// Ruru's iPhone app: a thin SwiftUI shell around the shared Compose screens.
@main
struct RuruApp: App {
    init() {
        UNUserNotificationCenter.current().delegate = NotificationDelegate.shared
        #if canImport(AlarmKit)
        // Wake alarms use the system's own alarm where it exists (iOS 26.1 and later); older
        // systems get the notification stand-in the shared code provides.
        if #available(iOS 26.1, *) {
            IosSleepHooks.shared.alarmScheduler = AlarmKitScheduler()
        }
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
