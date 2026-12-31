#if DEBUG
import SwiftUI
import WorkspaceCore

/// Invented chats, to agree on the look before a server knows about them. Release builds do not contain any of this.
struct ChatSamples {
    private(set) var chats: [Chat] = []
    private(set) var talks: [String: [ChatMessage]] = [:]
    private(set) var people: [ChatPerson] = []

    init(me account: Account) {
        let now = Date.now, me = account.id
        func ago(_ minutes: Double) -> Date { now.addingTimeInterval(-minutes * 60) }
        func person(_ number: Int, _ name: String, _ tag: String?, online: Bool = false, seen: Double = 40, isClient: Bool = false) -> ChatPerson {
            ChatPerson(id: -number, name: name, photo: nil, tag: tag, standing: .member, isClient: isClient, isOnline: online, lastSeen: ago(seen))
        }
        let mine = ChatPerson(id: me, name: account.name, photo: account.avatarUrl, tag: "Founder", standing: .owner, isOnline: true)
        var lana = person(1, "Lana Test", "Manager", online: true)
        lana.standing = .admin
        let dilan = person(2, "Dilan Sample", "Designer", online: true), aram = person(3, "Aram Example", "Video", seen: 12), nian = person(4, "Nian Demo", "Content", seen: 300)
        let karo = person(5, "Karo Trial", "Designer", seen: 1500)
        let cafe = person(11, "Cedar owner", nil, online: true, isClient: true), clinic = person(12, "Nova desk", nil, seen: 90, isClient: true)
        people = [lana, dilan, aram, nian, karo]

        func say(_ from: ChatPerson?, _ text: String, _ minutes: Double, _ set: (inout ChatMessage) -> Void = { _ in }) -> ChatMessage {
            var one = ChatMessage(from: from?.id, text: text, at: ago(minutes))
            if from?.id == me { one.seen = [lana.id: ago(minutes - 1), dilan.id: ago(minutes - 2)] }
            set(&one)
            return one
        }
        func photo(_ name: String, _ width: Int, _ height: Int) -> ChatMedia {
            ChatMedia(kind: .photo, address: "sample:\(name)", name: "\(name).jpg", bytes: 2_400_000, width: width, height: height)
        }
        let wave = (0 ..< 42).map { Int(28 + 60 * abs(sin(Double($0) * 0.55) * cos(Double($0) * 0.21))) }

        let plan = say(lana, "پلانی هەفتەی داهاتوو ئامادەیە", 1500) { $0.isPinned = true; $0.reactions = [ChatReaction(emoji: "🔥", people: [me, dilan.id])] }
        var lunch = ChatPoll(question: "Lunch on Thursday?", options: ["Kebab", "Dolma", "Pizza"])
        lunch.choose(1, by: lana.id)
        lunch.choose(1, by: aram.id)
        lunch.choose(2, by: dilan.id)
        let poster = say(dilan, "New Year poster, second version", 58) { $0.media = [photo("poster", 1080, 1350)] }
        var team = Chat(id: "team", kind: .team, name: "Viola Team", people: [mine, lana, dilan, aram, nian, karo])
        (team.about, team.isPinned, team.unread) = ("Everybody who works at Viola", true, 3)
        talks["team"] = [
            say(mine, "Good morning everyone", 1620), say(mine, "The calendar for January is open", 1619), say(dilan, "Morning! I start with the café posts", 1610), plan,
            say(nil, "\(account.name) pinned “\u{2068}پلانی هەفتەی داهاتوو…\u{2069}”", 1499),
            say(aram, "", 1490) { $0.media = [ChatMedia(kind: .voice, address: "sample:voice", bytes: 48_000, seconds: 7, wave: wave)] }, say(mine, "👏👏", 1488),
            say(lana, "سوپاس بۆ هەمووان، کارەکان زۆر جوانن. تکایە دیزاینەکان پێش کاتژمێر چوار بنێرن بۆ ئەوەی کڕیار بتوانێت سەیریان بکات", 130),
            say(mine, "Sending them at three", 128) { $0.reactions = [ChatReaction(emoji: "👍", people: [lana.id])] },
            say(aram, "", 95) { $0.media = [photo("street", 1600, 1000), photo("coffee", 1000, 1000), photo("sunset", 1000, 1400)] }, say(aram, "Three frames from yesterday's shoot", 94),
            say(nil, "", 80) { $0.from = nian.id; $0.poll = lunch }, poster,
            say(mine, "The logo a little smaller, then it is ready", 50) { $0.replyTo = poster.id },
            say(dilan, "Done", 22), say(dilan, "", 21) { $0.media = [ChatMedia(kind: .file, address: "sample:file", name: "New-Year-poster-final.pdf", bytes: 3_800_000)] },
            say(lana, "Perfect, see https://example.com/january for the plan", 6)
        ]

        var cedar = Chat(id: "cedar", kind: .client, name: "Cedar Café", people: [mine, lana, dilan, cafe])
        (cedar.about, cedar.unread) = ("The team and Cedar Café", 1)
        talks["cedar"] = [
            say(nil, "\(account.name) made the group", 4500), say(lana, "بەخێربێن! لێرە هەموو شتێک پێکەوە باس دەکەین", 4490), say(cafe, "Thank you, happy to be here", 4400),
            say(dilan, "These are the first ideas for the menu", 300) { $0.media = [photo("coffee", 1000, 1000), photo("poster", 1080, 1350)] },
            say(cafe, "زۆر جوانە ❤️", 18)
        ]
        var nova = Chat(id: "nova", kind: .client, name: "Nova Clinic", people: [mine, lana, aram, clinic])
        (nova.isMuted, nova.unread) = (true, 12)
        talks["nova"] = [
            say(aram, "We film on Sunday at ten. Is the entrance free?", 3100), say(clinic, "Yes, the door on the left", 3050),
            say(clinic, "", 3040) { $0.spot = ChatSpot(latitude: 36.1911, longitude: 44.0092, name: "Main entrance") }
        ]
        var rona = Chat(id: "rona", kind: .client, name: "Rona Textile", people: [mine, nian, lana])
        rona.about = "Reels and posts"
        talks["rona"] = [say(nian, "The texts for four reels are written", 9000), say(mine, "Great, thank you", 8990)]
        var shoot = Chat(id: "shoot", kind: .group, name: "Shoot on Sunday", people: [mine, aram, karo])
        var list = ChatPoll(question: "To bring", options: ["Two lights", "Tripod", "Batteries"], isChecklist: true)
        list.choose(1, by: aram.id)
        talks["shoot"] = [say(nil, "\(account.name) made the group", 2000), say(aram, "", 1990) { $0.poll = list }, say(karo, "I bring the lights", 1700)]
        shoot.about = "One day only"
        func film(_ name: String, _ mega: Int, _ seconds: Double, _ waiting: Int?) -> ChatMedia {
            var one = ChatMedia(kind: .video, address: "sample:\(name)", name: "\(name).mov", bytes: mega << 20, width: 1600, height: 1000, seconds: seconds)
            one.waiting = waiting
            return one
        }
        func file(_ kind: ChatMedia.Kind, _ name: String, _ mega: Int, _ waiting: Int?) -> ChatMedia {
            var one = ChatMedia(kind: kind, address: "sample:file", name: name, bytes: mega << 20)
            one.waiting = waiting
            return one
        }
        let here = file(.file, "Script.pdf", 3, nil), coming = file(.file, "Raw-sound.zip", 240, nil), offer = film("coffee", 340, 95, nil), half = film("poster", 180, 40, nil)
        let files = Chat(id: "files", kind: .group, name: "Big files", people: [mine, aram, karo])
        talks["files"] = [
            say(aram, "", 58) { $0.media = [offer] }, say(aram, "", 57) { $0.media = [half] }, say(aram, "", 56) { $0.media = [here] }, say(aram, "", 55) { $0.media = [coming] },
            say(aram, "", 50) { $0.media = [file(.file, "Photos.zip", 610, 100)] }, say(mine, "", 48) { $0.media = [file(.file, "Project.zip", 340, 25)] },
            say(aram, "The whole film", 40) { $0.media = [film("street", 900, 312, 62)] }, say(mine, "", 30) { $0.media = [film("sunset", 340, 48, 40)] }
        ]
        chats = [team, cedar, nova, rona, shoot, files]
        var shelf = ChatShelf()
        for (place, one) in [("team", ChatMedia.Kind.photo, 640), ("team", .video, 1210), ("cedar", .video, 420), ("cedar", .photo, 96), ("nova", .voice, 22), ("rona", .file, 180)].enumerated() {
            shelf.add(ChatShelf.File(id: "sample-\(place)", path: "x", chat: one.0, kind: one.1, bytes: one.2 << 20, opened: .now))
        }
        shelf.add(ChatShelf.File(id: here.key, path: "x", chat: "shoot", kind: .file, bytes: here.bytes, opened: .now))
        ChatKeeper.shared.pretend(shelf, coming: [coming.key: 40, half.key: 12])
    }

    /// Drawn here, so no picture is asked for anywhere.
    static func picture(_ address: String) -> UIImage? {
        guard address.hasPrefix("sample:") else { return nil }
        let name = address.dropFirst(7)
        let looks: [Substring: (CGSize, UInt32, UInt32, String)] = [
            "poster": (CGSize(width: 720, height: 900), 0x1C5D4A, 0xE9C46A, "sparkles"), "street": (CGSize(width: 800, height: 500), 0x274690, 0xF2A65A, "building.2.fill"),
            "coffee": (CGSize(width: 700, height: 700), 0x4A2C2A, 0xD9A066, "cup.and.saucer.fill"), "sunset": (CGSize(width: 600, height: 840), 0x6A2C70, 0xF08A5D, "sun.horizon.fill")
        ]
        guard let (size, dark, light, symbol) = looks[name] else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { page in
            let colors = [UIColor(Color(hex: light)).cgColor, UIColor(Color(hex: dark)).cgColor] as CFArray
            if let sweep = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                page.cgContext.drawLinearGradient(sweep, start: .zero, end: CGPoint(x: size.width, y: size.height), options: [])
            }
            guard let icon = UIImage(systemName: symbol)?.withTintColor(.white.withAlphaComponent(0.9), renderingMode: .alwaysOriginal) else { return }
            let side = size.width * 0.42, high = side * icon.size.height / icon.size.width
            icon.draw(in: CGRect(x: (size.width - side) / 2, y: (size.height - high) / 2, width: side, height: high))
        }
    }

    /// Seven seconds of a soft tone, so the voice message can be played.
    static func voice() -> URL? {
        let rate = 8000, count = rate * 7
        var data = Data()
        func put(_ value: UInt32) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        func half(_ value: UInt16) { withUnsafeBytes(of: value.littleEndian) { data.append(contentsOf: $0) } }
        data.append(Data("RIFF".utf8)); put(UInt32(36 + count * 2)); data.append(Data("WAVEfmt ".utf8)); put(16); half(1); half(1)
        put(UInt32(rate)); put(UInt32(rate * 2)); half(2); half(16); data.append(Data("data".utf8)); put(UInt32(count * 2))
        for place in 0 ..< count {
            let time = Double(place) / Double(rate)
            half(UInt16(bitPattern: Int16(sin(time * 2 * .pi * 220) * abs(sin(time * 3)) * 3500)))
        }
        let file = FileManager.default.temporaryDirectory.appending(path: "sample-voice.wav")
        return (try? data.write(to: file)) == nil ? nil : file
    }
}
#endif
