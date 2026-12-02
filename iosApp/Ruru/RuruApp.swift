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
            ComposeView()
                .ignoresSafeArea()
                // A .ruru-eq file or a ruru:// link opened with Ruru: shown on "Add this profile?", which changes nothing until Add is pressed.
                .onOpenURL { url in OpenedProfile.open(url) }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

/// Hands a file or link that iOS opened Ruru with to the shared code. The link is checked there (only ruru://eq/import?code=..., with a size cap);
/// a file is read only if it is small enough to be a profile.
enum OpenedProfile {
    private static let maxFileBytes = 256 * 1024

    static func open(_ url: URL) {
        if url.isFileURL {
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url), data.count <= maxFileBytes,
                  let text = String(data: data, encoding: .utf8) else { return }
            IosIncomingProfiles.shared.openFile(name: url.lastPathComponent, text: text)
        } else {
            IosIncomingProfiles.shared.openLink(link: url.absoluteString)
        }
    }
}
