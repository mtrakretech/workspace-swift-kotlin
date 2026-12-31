import Foundation
import Observation
import SwiftUI
import UserNotifications
import WebKit
import WorkspaceCore

/// Who uses the app now, and every step between two people.
@Observable
final class AppModel {
    enum State {
        case starting
        /// Nothing is known yet and the server cannot be reached.
        case unreachable(String)
        case signedOut(String?)
        /// The account is made and an administrator has not said yes.
        case waiting(Session)
        case signedIn(SignedIn)

        var name: String {
            switch self {
            case .starting: "starting"
            case .unreachable: "unreachable"
            case .signedOut: "out"
            case .waiting: "waiting"
            case .signedIn(let person): "in\(person.account.id)"
            }
        }
    }

    static let site = URL(string: "https://workspace.violakrd.com/")!

    private(set) var state = State.starting
    /// This build is older than the server allows. It covers everything else, open sheets too.
    private(set) var needsUpdate = false { didSet { if needsUpdate != oldValue { UpdateCover.shared.show(needsUpdate) } } }
    let workspace: Workspace
    let fonts = BrandFonts()
    private let answers: SavedAnswers
    private var begun = false
    /// Read beside the start of the app, while the system still prepares the first picture.
    @ObservationIgnored private let kept: Task<Workspace.Start, Never>
    /// A place an alert or a link asked for. It waits until the person is signed in and the screens are there.
    var waitingLink: Destination?

    init(transport: any Transport, answers: SavedAnswers, check: (any BrowserCheckSolver)?) {
        self.answers = answers
        let workspace = Workspace(WorkspaceHTTP(site: Self.site, transport: transport, userAgent: Browser.userAgent, browserCheck: check, store: answers))
        self.workspace = workspace
        kept = Task.detached(priority: .userInitiated) { await workspace.keptStart() }
    }

    /// The way to the server, for the app and for what it does while it is closed.
    static var transport: any Transport {
        #if DEBUG
        if let demo = Demo.transport { return demo }
        #endif
        return WebTransport()
    }

    static func start() -> AppModel {
        #if DEBUG
        if let demo = Demo.app { return demo }
        #endif
        return AppModel(transport: transport, answers: SavedAnswers(), check: HiddenBrowserCheck())
    }

    var hasUsedAccount: Bool {
        get { UserDefaults.standard.bool(forKey: "has-used-account") }
        set { UserDefaults.standard.set(newValue, forKey: "has-used-account") }
    }

    func begin() async {
        guard !begun else { return }
        begun = true
        // What the server said last still counts, so an old app does not open without a connection either.
        needsUpdate = AppVersions.stops(build: Self.build, oldest: UserDefaults.standard.object(forKey: Self.oldestKey) as? Int)
        await Browser.takeOverOldLogin(for: Self.site)
        if Browser.hasSession(for: Self.site) {
            let kept = await kept.value
            if let known = kept.session?.user {
                // Home simply stands there. Only a real change between two screens is shown as one.
                var still = Transaction()
                still.disablesAnimations = true
                withTransaction(still) { enter(known, kept) }
            }
        }
        Task(priority: .utility) { [answers] in
            try? await Task.sleep(for: .seconds(20))
            await answers.tidy()
            await Pictures.shared.tidy()
        }
        async let session: Void = checkNow()
        async let update: Void = lookForUpdate()
        async let fonts: Void = fonts.fetchMissing(from: Self.site)
        _ = await (session, update, fonts)
    }

    func check() {
        if case .unreachable = state { state = .starting }
        Task { await checkNow() }
    }

    func checkNow() async {
        do {
            take(try await workspace.session())
        } catch WorkspaceError.signedOut {
            leave("Please sign in again.")
        } catch {
            if case .starting = state { state = .unreachable(error.localizedDescription) }
        }
    }

    func signIn(email: String, password: String) async throws {
        _ = try await workspace.signIn(email: email, password: password)
        take(try await workspace.session())
    }

    /// The server ends the session and stops this phone's alerts. The phone forgets the person even when it is offline.
    func signOut() {
        Task {
            try? await workspace.signOut(pushEndpoint: Alerts.shared.address)
            leave(nil)
        }
    }

    func expired() { leave("Please sign in again.") }

    func open(link: String?) {
        guard let link, !link.isEmpty else { return }
        waitingLink = Destination(link)
    }

    private static let oldestKey = "oldest-build"
    private static var build: String? { Bundle.main.infoDictionary?["CFBundleVersion"] as? String }

    /// The server's last word since the app was opened. The same word again changes nothing.
    @ObservationIgnored private var heardOldest: Int?

    func lookForUpdate() async {
        // The window for the card may not have been there yet when it was first asked for.
        if needsUpdate { UpdateCover.shared.show(true) }
        guard let oldest = try? await workspace.versions().ios?.oldest, oldest != heardOldest else { return }
        heardOldest = oldest
        UserDefaults.standard.set(oldest, forKey: Self.oldestKey)
        needsUpdate = AppVersions.stops(build: Self.build, oldest: oldest)
        // Whoever sees the card needs no alert about it, and an alert about a version that is here now goes away.
        if needsUpdate { UserDefaults.standard.set(oldest, forKey: Self.toldKey) }
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [Self.toldKey])
    }

    /// Somebody asked for it: whether a newer version must be put on, or nothing when the server did not answer.
    func askForUpdate() async -> Bool? {
        guard let oldest = try? await workspace.versions().ios?.oldest else { return nil }
        await lookForUpdate()
        return AppVersions.stops(build: Self.build, oldest: oldest)
    }

    private static let toldKey = "told-update"

    /// While the app is closed: one short alert for every version that is out. The app opens with the card then, also without internet.
    static func tellOfUpdate(_ workspace: Workspace) async {
        guard let oldest = try? await workspace.versions().ios?.oldest else { return }
        let store = UserDefaults.standard
        store.set(oldest, forKey: oldestKey)
        guard AppVersions.tells(build: build, oldest: oldest, told: store.object(forKey: toldKey) as? Int) else { return }
        let words = UNMutableNotificationContent()
        (words.title, words.body, words.sound) = ("Update Viola", "A new version is ready. Tap to update.", .default)
        // Without the permission nothing is shown, and it is tried again at the next chance.
        guard await UNUserNotificationCenter.current().notificationSettings().authorizationStatus == .authorized,
            (try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: toldKey, content: words, trigger: nil))) != nil
        else { return }
        store.set(oldest, forKey: toldKey)
    }
    #if DEBUG
    /// Shows the card about a new version for a picture of it.
    func pretendUpdate(_ isOut: Bool) { needsUpdate = isOut }
    #endif

    private func take(_ session: Session) {
        if let account = session.user {
            enter(account)
        } else if session.pending {
            hasUsedAccount = true
            state = .waiting(session)
        } else if case .signedIn = state {
            leave("Please sign in again.")
        } else {
            state = .signedOut(nil)
        }
    }

    private func enter(_ account: Account, _ kept: Workspace.Start = .init()) {
        hasUsedAccount = true
        if case .signedIn(let person) = state, person.account.id == account.id {
            person.account = account
        } else {
            // Another person than the one whose pages are on this phone.
            if case .signedIn = state { forget() }
            SavedAnswers.open()
            state = .signedIn(SignedIn(app: self, account: account, kept: kept))
            Alerts.shared.entered(account)
            Task { await fonts.fetchMissing(from: Self.site) }
        }
    }

    private func leave(_ notice: String?) {
        state = .signedOut(notice)
        forget()
        Browser.forget(Self.site)
    }

    /// Nothing of a person stays on a phone that somebody else may use next.
    private func forget() {
        Ahead.stop()
        ChatPlayer.forget()
        ChatSender.shared.forget()
        ChatKeeper.shared.forget()
        answers.clear()
        Pictures.shared.clear()
        SiteIcons.shared.clear()
        PhoneCards.clear()
        StoriesAhead.clear()
    }
}
