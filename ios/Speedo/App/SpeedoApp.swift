import SwiftUI

/// Speedo for iPhone: the car-screen app, landscape, on the phone in the dashboard mount.
/// Same engine as the Android head unit (SpeedoCore, shared Kotlin), drawn natively in SwiftUI.
@main
struct SpeedoApp: App {
    @StateObject private var app = AppState()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(app)
                .onAppear { app.launch() }
                .onChange(of: phase) { _, now in
                    UIApplication.shared.isIdleTimerDisabled = now == .active && app.keepScreenOn
                }
        }
    }
}
