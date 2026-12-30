import Foundation
import Observation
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
    /// A place an alert or a link asked for. It waits until the person is signed in and the screens are there.
    var waitingLink: Destination?

    init(transport: any Transport, answers: SavedAnswers, check: (any BrowserCheckSolver)?) {
        self.answers = answers
        workspace = Workspace(WorkspaceHTTP(site: Self.site, transport: transport, userAgent: Browser.userAgent, browserCheck: check, store: answers))
    }

    static func start() -> AppModel {
        #if DEBUG
        if let demo = Demo.app { return demo }
        #endif
        return AppModel(transport: WebTransport(), answers: SavedAnswers(), check: HiddenBrowserCheck())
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
        if Browser.hasSession(for: Self.site), let known = workspace.keptSession?.user { enter(known) }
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

    func lookForUpdate() async {
        guard let oldest = try? await workspace.versions().ios?.oldest else { return }
        UserDefaults.standard.set(oldest, forKey: Self.oldestKey)
        needsUpdate = AppVersions.stops(build: Self.build, oldest: oldest)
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

    private func enter(_ account: Account) {
        hasUsedAccount = true
        if case .signedIn(let person) = state, person.account.id == account.id {
            person.account = account
        } else {
            state = .signedIn(SignedIn(app: self, account: account))
            Alerts.shared.entered(account)
            Task { await fonts.fetchMissing(from: Self.site) }
        }
    }

    private func leave(_ notice: String?) {
        state = .signedOut(notice)
        answers.clear()
        Pictures.shared.clear()
        SiteIcons.shared.clear()
        PhoneCards.clear()
        StoriesAhead.clear()
        Browser.forget(Self.site)
    }
}
