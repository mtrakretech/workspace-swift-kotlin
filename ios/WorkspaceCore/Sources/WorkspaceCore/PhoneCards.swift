import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// The reminder cards on the Lock Screen and in the Dynamic Island: which ones this phone shows, and what the server wants there.
public struct ReminderCards: Decodable, Sendable {
    public struct Card: Decodable, Sendable {
        public struct Fixed: Decodable, Sendable {
            public var ticket: String
            public var reminder: String
            @Fallback<Blank> public var logo: String
            public var colors: String?
        }
        public struct State: Decodable, Sendable {
            @Fallback<Blank> public var name: String
            @Fallback<Blank> public var note: String
            public var due: Double
            @Fallback<Blank> public var by: String
            @Fallback<Zero> public var others: Int
            @Fallback<No> public var late: Bool
            public var more: Int?
        }
        public var attributes: Fixed
        public var state: State
        public var score: Double?
    }
    /// The cards that are missing here, for example one that was swiped away.
    @Fallback<Empty<Card>> public var start: [Card]
    /// The numbers of the cards that may stay.
    public var keep: [String]
}

/// A sound for the alerts. The active one is on every phone.
public struct AlertSound: Decodable, Sendable, Identifiable {
    public var id: Int?
    @Fallback<Blank> public var name: String
    @Fallback<Blank> public var file: String
    public var url: String?
    public var durationMs: Int?
    @Fallback<No> public var active: Bool
    public var version: Int?
    public init(name: String, active: Bool) { (self.name, self.active) = (name, active) }
}

public extension Workspace {
    /// Says which cards this phone shows. The token changes now and then: the one before tells the server that it is the same phone.
    func reminderCards(token: String, before: String?, shown: [String]) async throws -> ReminderCards {
        try JSONDecoder().decode(
            ReminderCards.self,
            from: try await http.post(
                "workspace/live-activities/device", ["token": .string(token), "before": before.map { .string($0) } ?? .null, "shown": .list(shown.map { .string($0) })]))
    }

    /// Nobody may be signed in while the system wakes the app, so the card's ticket is the proof, and no cookie goes along.
    nonisolated static func ticket(_ ticket: String, token: String, site: URL) -> URLRequest {
        var request = URLRequest(url: site.appending(path: "clients-calendar/workspace/live-activities/ticket"), timeoutInterval: 15)
        request.httpMethod = "POST"
        request.httpShouldHandleCookies = false
        for name in ["Content-Type", "Accept"] { request.setValue("application/json", forHTTPHeaderField: name) }
        request.httpBody = try? JSONEncoder().encode(["ticket": ticket, "token": token])
        return request
    }

    /// Open to everybody: the sound that the alerts name.
    func activeSound() async throws -> AlertSound { try await http.get("workspace/notification-sounds/active") }

    // MARK: The administrator's list

    func alertSounds() async throws -> [AlertSound] {
        struct Answer: Decodable, Sendable { @Fallback<Empty<AlertSound>> var sounds: [AlertSound] }
        let answer: Answer = try await http.get("workspace/notification-sounds/list")
        return answer.sounds
    }
    func addSound(_ sound: Data, name: String) async throws {
        var form = FormBody()
        form.add("name", name)
        form.add("sound", file: sound, named: "sound.wav", type: "audio/wav")
        try await http.post("workspace/notification-sounds", form: form)
    }
    /// 0 is the sound that comes with the app.
    func useSound(_ id: Int) async throws { try await http.post("workspace/notification-sounds/\(id)/activate") }
    func tryOutSound(_ id: Int) async throws { try await http.post("workspace/notification-sounds/\(id)/test") }
    func removeSound(_ id: Int) async throws { try await http.delete("workspace/notification-sounds/\(id)") }
}
