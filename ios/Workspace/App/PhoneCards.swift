import ActivityKit
import SwiftUI
import WorkspaceCore

/// The reminder cards on the Lock Screen and in the Dynamic Island. The server starts, changes and ends them by push, also
/// while the app is closed. The app hands over the two kinds of tokens that this needs, and brings back a card that was swiped away.
@MainActor
enum PhoneCards {
    // The names of the app before this one, so the server still sees the same phone after the update.
    private static let tokenKey = "viola-reminder-start-token", beforeKey = "viola-reminder-start-token-before", savedKey = "viola-reminder-tokens-saved"
    private static var isWatching = false, isBusy = false
    private static weak var app: AppModel?

    private static var all: [Activity<ViolaReminderAttributes>] { Activity<ViolaReminderAttributes>.activities }
    private static func hex(_ data: Data) -> String { data.map { ($0 < 16 ? "0" : "") + String($0, radix: 16) }.joined() }

    /// Runs from the start of the app, also when the system wakes it because a push started a card.
    static func watch() {
        guard !isWatching else { return }
        isWatching = true
        Task {
            for await data in Activity<ViolaReminderAttributes>.pushToStartTokenUpdates {
                let token = hex(data), before = UserDefaults.standard.string(forKey: tokenKey)
                guard token != before else { continue }
                UserDefaults.standard.set(before, forKey: beforeKey)
                UserDefaults.standard.set(token, forKey: tokenKey)
                await report()
            }
        }
        Task {
            var known = Set<String>()
            for one in all where known.insert(one.id).inserted { follow(one.id) }
            for await one in Activity<ViolaReminderAttributes>.activityUpdates {
                let id = one.id, reminder = one.attributes.reminder
                guard known.insert(id).inserted else { continue }
                follow(id)
                // The newest card of a reminder is the right one, never two of the same.
                await end(all.filter { $0.id != id && $0.attributes.reminder == reminder }.map(\.id))
            }
        }
    }

    private static func follow(_ id: String) {
        guard let one = all.first(where: { $0.id == id }) else { return }
        let ticket = one.attributes.ticket, tokens = one.pushTokenUpdates
        Task { for await data in tokens { await handOver(id, ticket, hex(data)) } }
    }

    /// A silent push asks for this when the server knows a card and not its token.
    static func handOverAll() async {
        for one in all { if let token = one.pushToken { await handOver(one.id, one.attributes.ticket, hex(token)) } }
    }

    private static func handOver(_ id: String, _ ticket: String, _ token: String) async {
        var saved = UserDefaults.standard.dictionary(forKey: savedKey) as? [String: String] ?? [:]
        guard saved[id] != token else { return }
        let time = UIApplication.shared.beginBackgroundTask(withName: "Reminder token")
        defer { UIApplication.shared.endBackgroundTask(time) }
        let request = Workspace.ticket(ticket, token: token, site: AppModel.site)
        for wait in [0, 2, 5] {
            try? await Task.sleep(for: .seconds(wait))
            guard let (_, answer) = try? await URLSession.shared.data(for: request), let status = (answer as? HTTPURLResponse)?.statusCode, status < 500, status != 429 else {
                continue
            }
            // Saved, or this card is over already.
            guard status == 200 || status == 404 else { return }
            let here = Set(all.map(\.id))
            saved = (UserDefaults.standard.dictionary(forKey: savedKey) as? [String: String] ?? [:]).filter { here.contains($0.key) }
            saved[id] = token
            UserDefaults.standard.set(saved, forKey: savedKey)
            return
        }
    }

    /// Asks the server what belongs on this phone now: when somebody signs in, on every return to the app, and when the tasks change.
    static func report(_ now: AppModel? = nil) async {
        if let now { app = now }
        guard !isBusy, let app, case .signedIn(let person) = app.state, !person.access.isClient, ActivityAuthorizationInfo().areActivitiesEnabled,
            let token = Activity<ViolaReminderAttributes>.pushToStartToken.map(hex) ?? UserDefaults.standard.string(forKey: tokenKey)
        else { return }
        isBusy = true
        defer { isBusy = false }
        let shown = all.filter { $0.activityState == .active || $0.activityState == .stale }.map(\.attributes.id)
        guard let answer = try? await app.workspace.reminderCards(token: token, before: UserDefaults.standard.string(forKey: beforeKey), shown: shown) else { return }
        for card in answer.start { start(card) }
        await end(all.filter { !answer.keep.contains($0.attributes.id) }.map(\.id))
    }

    /// One that the system refuses is offered again the next time.
    private static func start(_ card: ReminderCards.Card) {
        let fixed = card.attributes, now = card.state
        let state = ViolaReminderAttributes.ContentState(name: now.name, note: now.note, due: now.due, by: now.by, others: now.others, late: now.late, more: now.more)
        _ = try? Activity.request(
            attributes: ViolaReminderAttributes(ticket: fixed.ticket, reminder: fixed.reminder, logo: fixed.logo, colors: fixed.colors),
            content: ActivityContent(state: state, staleDate: now.late ? nil : Date(timeIntervalSince1970: now.due), relevanceScore: card.score ?? 0), pushType: .token)
    }

    /// After signing out nothing of that person stays on the phone.
    static func clear() { Task { await end(all.map(\.id)) } }

    @concurrent private static func end(_ ids: [String]) async {
        for one in Activity<ViolaReminderAttributes>.activities where ids.contains(one.id) { await one.end(nil, dismissalPolicy: .immediate) }
    }
}

/// Keeps the active alert sound where the system looks for the sounds that a push names.
enum PhoneSound {
    static func follow(_ workspace: Workspace) async {
        guard let sound = try? await workspace.activeSound(), let id = sound.id, let address = sound.url.flatMap(URL.init(string:)),
            sound.file.wholeMatch(of: #/viola-sound-[0-9]+\.wav/#) != nil
        else { return }
        let folder = URL.libraryDirectory.appending(path: "Sounds"), place = folder.appending(path: sound.file)
        guard !FileManager.default.fileExists(atPath: place.path()) else { return }
        // The file is asked from the site the app talks to, whatever host the answer names.
        guard address.path().hasSuffix("/\(id).wav"),
            let (data, answer) = try? await URLSession.shared.data(from: AppModel.site.appending(path: "clients-calendar/workspace/notification-sounds/file/\(id).wav")),
            (answer as? HTTPURLResponse)?.statusCode == 200, data.starts(with: Data("RIFF".utf8))
        else { return }
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for old in (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where old.lastPathComponent.hasPrefix("viola-sound-") {
            try? FileManager.default.removeItem(at: old)
        }
        try? data.write(to: place)
    }
}
