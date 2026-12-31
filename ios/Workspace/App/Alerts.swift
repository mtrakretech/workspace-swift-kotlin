import Observation
import Security
import SwiftUI
import UserNotifications
import WorkspaceCore

/// What the system tells the app outside its screens.
final class PhoneEvents: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        UNUserNotificationCenter.current().delegate = Alerts.shared
        PhoneCards.watch()
        return true
    }

    /// A push without words. It wakes the closed app for some seconds, to hand over the tokens of the reminder cards.
    func application(
        _ application: UIApplication, didReceiveRemoteNotification info: [AnyHashable: Any], fetchCompletionHandler answer: @escaping (UIBackgroundFetchResult) -> Void
    ) {
        let ticket = info["stories"] as? String
        let work = Task {
            if let ticket {
                // Home knows of the new story too when the app is opened.
                async let home: Void = Ahead.whileClosed(Alerts.shared.app, onlyHome: true)
                let isNew = await StoriesAhead.fetch(ticket, site: AppModel.site)
                await home
                return isNew
            }
            await PhoneCards.handOverAll()
            try? await Task.sleep(for: .seconds(6))
            await PhoneCards.handOverAll()
            return true
        }
        // iOS closes an app that has not answered after 30 seconds.
        let limit = Task {
            try? await Task.sleep(for: .seconds(25))
            if !Task.isCancelled { work.cancel() }
        }
        Task {
            let isNew = await work.value
            limit.cancel()
            answer(isNew ? .newData : .noData)
        }
    }

    /// Parts of a chat's file went out while the app was closed.
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession name: String, completionHandler: @escaping () -> Void) {
        if name == ChatSender.name { ChatSender.shared.woken(completionHandler) } else { completionHandler() }
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken token: Data) { Alerts.shared.got(token) }
    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: any Error) { Alerts.shared.failed(error) }
}

/// The alerts of this phone: the system's permission, Apple's address for the phone, and the server that sends to it.
/// Everybody turns them on or off for themselves on each phone.
@Observable
final class Alerts: NSObject {
    static let shared = Alerts()
    enum State { case off, denied, starting, on, failed(String) }
    private(set) var state = State.off
    /// Apple's address of this phone, as the server writes it.
    private(set) var address: String?
    /// The first time, the app explains what the alerts are for before the system asks.
    var isInviting = false
    @ObservationIgnored fileprivate weak var app: AppModel?
    @ObservationIgnored private var account: Int?

    func begin(_ app: AppModel) {
        self.app = app
        Task { await look() }
    }

    func entered(_ account: Account) {
        self.account = account.id
        Task { await look() }
    }

    private var offKey: String { "alerts-off-\(account ?? 0)" }
    private var isWanted: Bool {
        get { !UserDefaults.standard.bool(forKey: offKey) }
        set { UserDefaults.standard.set(!newValue, forKey: offKey) }
    }

    /// Looks at the permission again: it can change in the phone's settings.
    func look() async {
        guard account != nil else { return }
        switch await UNUserNotificationCenter.current().notificationSettings().authorizationStatus {
        case .notDetermined:
            state = .off
            let last = UserDefaults.standard.double(forKey: "alerts-asked")
            if isWanted, Date.now.timeIntervalSince1970 - last > 3 * 86400 { isInviting = true }
        case .denied: state = .denied
        default: if isWanted { register() } else { state = .off }
        }
    }

    func later() {
        isInviting = false
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: "alerts-asked")
    }

    func turnOn() async {
        later()
        isWanted = true
        let isAllowed = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        if isAllowed { register() } else { state = .denied }
    }

    func turnOff() async {
        isWanted = false
        if let address { try? await app?.workspace.turnOffAlerts(at: address) }
        state = .off
    }

    func test() async throws { if let address { try await app?.workspace.testAlert(at: address) } }

    private func register() {
        if case .on = state {} else { state = .starting }
        UIApplication.shared.registerForRemoteNotifications()
    }

    fileprivate func got(_ token: Data) {
        let address = PushAddress.endpoint(token)
        self.address = address
        guard isWanted, account != nil, let workspace = app?.workspace else { return }
        Task {
            do {
                try await workspace.turnOnAlerts(at: address, Self.keys)
                state = .on
            } catch { state = .failed(error.localizedDescription) }
        }
    }

    fileprivate func failed(_ error: any Error) { state = .failed("Apple did not give this phone an address for alerts.") }

    // MARK: The keys that prove it is the same phone

    private static var keys: PushAddress {
        let place: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.violakrd.workspace.alerts", kSecAttrAccount: "phone"]
        var found: CFTypeRef?
        if SecItemCopyMatching(place.merging([kSecReturnData: true]) { $1 } as CFDictionary, &found) == errSecSuccess, let data = found as? Data,
            let known = try? JSONDecoder().decode(PushAddress.self, from: data)
        {
            return known
        }
        let made = PushAddress()
        if let data = try? JSONEncoder().encode(made) {
            SecItemAdd(place.merging([kSecValueData: data, kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]) { $1 } as CFDictionary, nil)
        }
        return made
    }
}

extension Alerts: UNUserNotificationCenterDelegate {
    // iOS wants its answers on the main thread. The async forms of these two answer from another one, and iOS closes the app
    // for it, right when an alert is pressed.

    /// Alerts show while the app is open too.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler answer: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        nonisolated(unsafe) let answer = answer
        let link = notification.request.content.userInfo["url"] as? String
        Task { @MainActor in
            guard case .chat(let id, _) = Destination(link ?? ""), case .signedIn(let person)? = app?.state else { return answer([.banner, .list, .sound]) }
            // The message comes into the chat that is open, so nothing covers it.
            answer(person.chats.shown == id ? [] : [.banner, .list, .sound])
            person.chats.moved(isOnlySeen: false)
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler answer: @escaping () -> Void
    ) {
        let link = response.notification.request.content.userInfo["url"] as? String
        nonisolated(unsafe) let answer = answer
        Task { @MainActor in
            open(link)
            answer()
        }
    }

    private func open(_ link: String?) {
        // The app may just have been started by this press.
        if let app {
            app.open(link: link)
        } else {
            Task {
                try? await Task.sleep(for: .milliseconds(300)); app?.open(link: link)
            }
        }
    }
}

/// What the alerts are for, before the system asks: a card of clear glass over the page.
struct AlertsInvite: View {
    @Environment(SignedIn.self) private var person
    @Environment(\.accessibilityReduceTransparency) private var isPlain
    private var alerts: Alerts { .shared }
    private var name: String { person.account.name.split(separator: " ").first.map(String.init) ?? person.account.name }

    var body: some View {
        ZStack {
            if alerts.isInviting {
                // Light enough for the glass to show the page behind it.
                Color.black.opacity(isPlain ? 0.6 : 0.4).ignoresSafeArea().transition(.opacity)
                VStack(spacing: 0) {
                    Image(systemName: "bell.badge.fill").font(.system(size: 28)).foregroundStyle(Look.onCream).frame(width: 68, height: 68)
                        .background(Look.cream, in: .circle).accessibilityHidden(true)
                    Text("Enable notifications").font(.heading).padding(.top, 20)
                    Text("Hi \(name), turn on alerts and sounds so you don’t miss important tasks, reminders and updates.")
                        .font(.note).foregroundStyle(.white.opacity(0.85)).lineSpacing(3).padding(.top, 8)
                    Button {
                        Task { await alerts.turnOn() }
                    } label: {
                        Text("Enable Notifications").font(.strong).foregroundStyle(Look.onCream).frame(maxWidth: .infinity, minHeight: 52).background(Look.cream, in: .capsule)
                    }.buttonStyle(.press).padding(.top, 24)
                    Button {
                        alerts.later()
                    } label: {
                        Text("Close").font(.strong).foregroundStyle(.white).frame(maxWidth: .infinity, minHeight: 52).background(.white.opacity(0.12), in: .capsule)
                    }.buttonStyle(.press).padding(.top, 10)
                }
                .multilineTextAlignment(.center)
                .padding(24)
                .glassEffect(.regular, in: .rect(cornerRadius: 40))
                .padding(28).frame(maxWidth: 440).transition(.scale(scale: 0.92).combined(with: .opacity))
                .accessibilityAddTraits(.isModal)
            }
        }
        .animation(.snappy(duration: 0.35), value: alerts.isInviting)
    }
}
