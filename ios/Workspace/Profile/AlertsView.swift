import SwiftUI
import WorkspaceCore

/// Alerts on this phone: on or off, and one to try them.
struct AlertsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @State private var isBusy = false
    private var alerts: Alerts { .shared }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Panel(padding: 20, snow: 0) {
                    Toggle(
                        isOn: Binding {
                            isOn
                        } set: { wanted in
                            Task {
                                isBusy = true; if wanted { await alerts.turnOn() } else { await alerts.turnOff() }; isBusy = false
                            }
                        }
                    ) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("Alerts on this phone").font(.title)
                            Text(words).font(.note).foregroundStyle(isProblem ? Look.late : Look.quiet)
                        }
                    }
                    .tint(Look.done).disabled(isBusy)
                }
                if case .denied = alerts.state {
                    QuietButton(title: "Open the phone’s settings", icon: "gear") {
                        if let settings = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(settings) }
                    }
                }
                if case .on = alerts.state {
                    QuietButton(title: "Send me a test alert", icon: "bell.badge") {
                        Task {
                            do {
                                try await alerts.test()
                                person.tell("A test alert is on its way.")
                            } catch { person.tell(error.localizedDescription, isProblem: true) }
                        }
                    }
                }
                if person.access.isAdmin { QuietButton(title: "The sound of everybody’s alerts", icon: "speaker.wave.2") { navigator.open(.alertSounds) } }
                Text("You get alerts for your tasks, reminders, messages, stories and approvals. This choice is only for this phone and your account.").font(.note).foregroundStyle(
                    Look.quiet
                ).padding(.horizontal, 6)
            }
            .padding(.horizontal, 16).padding(.vertical, 12).frame(maxWidth: 560).frame(maxWidth: .infinity)
        }
        .navigationTitle("Notifications").navigationBarTitleDisplayMode(.inline)
        .task(id: phase) { if phase == .active { await alerts.look() } }
    }

    private var isOn: Bool {
        switch alerts.state {
        case .on, .starting: true
        default: false
        }
    }

    private var isProblem: Bool {
        switch alerts.state {
        case .denied, .failed: true
        default: false
        }
    }

    private var words: String {
        switch alerts.state {
        case .off: "Off"
        case .starting: "Turning them on…"
        case .on: "On, with sound"
        case .denied: "The phone’s settings do not allow alerts from Viola."
        case .failed(let problem): problem
        }
    }
}
