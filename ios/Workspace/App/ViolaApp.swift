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
        .backgroundTask(.appRefresh(Ahead.task)) {
            await Ahead.plan()
            await Ahead.whileClosed(app)
        }
    }
}

/// Most starts are over before anybody could see it turn.
private struct LateSpinner: View {
    @State private var isShown = false
    var body: some View {
        ProgressView().controlSize(.large).opacity(isShown ? 1 : 0).task {
            try? await Task.sleep(for: .seconds(0.7))
            withAnimation(.smooth) { isShown = true }
        }
    }
}

struct RootView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.scenePhase) private var phase

    var body: some View {
        ZStack {
            Look.night.ignoresSafeArea()
            // An app that is too old stops here: whatever was open is closed, with its films, its sound and its questions to the server.
            if !app.needsUpdate {
                screens
                    // A newly arrived brand font redraws every text once. Only the screens: the start of the app goes on beside them.
                    .id(app.fonts.version)
            }
        }
        .font(.text)
        // No scroll bars, on no page: they make an app look like a web page.
        .scrollIndicators(.never)
        // Kurdish and Arabic stand on the right everywhere, also in the fields people write in.
        .writingDirection(strategy: .contentBased).multilineTextAlignment(strategy: .writingDirectionBased)
        .animation(.smooth(duration: 0.32), value: app.state.name)
        .task { await app.begin() }
        // Also when the app was only put away: a new version is seen as soon as somebody comes back to it.
        // While it is open it asks every ten seconds, on the first screens too, so an old one stops almost at once.
        .task(id: phase) {
            while phase == .active, !Task.isCancelled {
                await app.lookForUpdate()
                try? await Task.sleep(for: .seconds(10))
            }
        }
        .onChange(of: phase) {
            if phase == .background, case .signedIn = app.state { Ahead.plan() }
        }
    }

    private var screens: some View {
        ZStack {
            switch app.state {
            case .starting: LateSpinner()
            case .unreachable(let message):
                Quiet(icon: "wifi.slash", title: "Could not reach your workspace", words: message, retry: app.check)
            case .signedOut(let notice): StartView(notice: notice).transition(.opacity)
            case .waiting(let session): ApprovalView(session: session).transition(.opacity)
            case .signedIn(let person): ShellView().environment(person).id(ObjectIdentifier(person)).transition(.opacity)
            }
        }
    }
}
