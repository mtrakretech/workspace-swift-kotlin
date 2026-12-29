import SwiftUI
import WorkspaceCore

@main
struct ViolaApp: App {
    @UIApplicationDelegateAdaptor(PhoneEvents.self) private var events
    @State private var app = AppModel.start()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(app)
                .preferredColorScheme(.dark)
                .tint(Look.cream)
                .onOpenURL { app.open(link: $0.absoluteString) }
                .task { Alerts.shared.begin(app) }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        ZStack {
            Look.night.ignoresSafeArea()
            screens
                // A newly arrived brand font redraws every text once. Only the screens: the start of the app goes on beside them.
                .id(app.fonts.version)
        }
        .font(.text)
        // Kurdish and Arabic stand on the right everywhere, also in the fields people write in.
        .writingDirection(strategy: .contentBased).multilineTextAlignment(strategy: .writingDirectionBased)
        .animation(.smooth(duration: 0.32), value: app.state.name)
        .task { await app.begin() }
    }

    private var screens: some View {
        ZStack {
            if app.needsUpdate {
                UpdateView()
            } else {
                switch app.state {
                case .starting: ProgressView().controlSize(.large)
                case .unreachable(let message):
                    Quiet(icon: "wifi.slash", title: "Could not reach your workspace", words: message, retry: app.check)
                case .signedOut(let notice): StartView(notice: notice).transition(.opacity)
                case .waiting(let session): ApprovalView(session: session).transition(.opacity)
                case .signedIn(let person): ShellView().environment(person).id(ObjectIdentifier(person)).transition(.opacity)
                }
            }
        }
    }
}
