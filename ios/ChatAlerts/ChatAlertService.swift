import CoreText
import Intents
import UIKit
import UserNotifications

/// A message of a chat gets the round picture of its chat before it shows, with the sign of the app small at its edge.
nonisolated final class ChatAlertService: UNNotificationServiceExtension, @unchecked Sendable {
    private let line = NSLock()
    private var answer: ((UNNotificationContent) -> Void)?
    private var plain = UNNotificationContent()

    override func didReceive(_ request: UNNotificationRequest, withContentHandler handler: @escaping (UNNotificationContent) -> Void) {
        line.withLock { (answer, plain) = (handler, request.content) }
        let info = request.content.userInfo
        guard let chat = info["chat"] as? String else { return give(request.content) }
        let look = info["look"] as? String ?? "group", face = info["face"] as? String
        Task {
            let content = line.withLock { plain }
            let picture = await ChatAlertFace.picture(chat: chat, look: look, name: content.title, address: face)
            give(dressed(content, chat: chat, picture: picture))
        }
    }

    /// iOS waits half a minute at most. The message is worth more than its picture.
    override func serviceExtensionTimeWillExpire() { give(line.withLock { plain }) }

    private func give(_ content: UNNotificationContent) {
        line.withLock { () -> ((UNNotificationContent) -> Void)? in
            defer { answer = nil }
            return answer
        }?(content)
    }

    /// iOS draws a message from "somebody" this way. For us that is the chat, and the words already say who wrote.
    private func dressed(_ content: UNNotificationContent, chat: String, picture: Data) -> UNNotificationContent {
        let room = INPerson(
            personHandle: INPersonHandle(value: chat, type: .unknown), nameComponents: nil, displayName: content.title, image: INImage(imageData: picture), contactIdentifier: nil, customIdentifier: chat)
        let message = INSendMessageIntent(
            recipients: nil, outgoingMessageType: .outgoingMessageText, content: content.body, speakableGroupName: nil, conversationIdentifier: chat, serviceName: nil, sender: room, attachments: nil)
        return (try? content.updating(from: message)) ?? content
    }
}

/// The picture of a chat, the same as in the list of chats.
nonisolated enum ChatAlertFace {
    private static let site = URL(string: "https://workspace.violakrd.com/")!
    private static let side: CGFloat = 240
    private static let names: [UInt32] = [0xE98A9F, 0x6FC7C0, 0xE6B455, 0x8FB4F5, 0xB99AF0, 0x8CCB7E, 0xF09A6B]

    static func picture(chat: String, look: String, name: String, address: String?) async -> Data {
        draw(chat: chat, look: look, name: name, picture: await load(address, chat: chat))
    }

    /// Each picture is loaded once. Its address holds the chat and a sign that changes only with the picture.
    private static func load(_ address: String?, chat: String) async -> UIImage? {
        guard let address, let from = URL(string: address, relativeTo: site)?.absoluteURL, from.host() == site.host(), from.scheme == site.scheme,
            let parts = address.firstMatch(of: /\/chats\/face\/([0-9a-f-]{36})\/([0-9a-f]{12})\//)
        else { return nil }
        let files = FileManager.default, folder = URL.cachesDirectory.appending(path: "chat-faces", directoryHint: .isDirectory), file = folder.appending(path: "\(parts.1)-\(parts.2)")
        if let kept = (try? Data(contentsOf: file)).flatMap(UIImage.init(data:)) { return kept }
        var request = URLRequest(url: from, timeoutInterval: 8)
        request.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 26_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148 Viola", forHTTPHeaderField: "User-Agent")
        guard let (data, answer) = try? await URLSession.shared.data(for: request), (answer as? HTTPURLResponse)?.statusCode == 200, data.count < 4_000_000, let picture = UIImage(data: data) else { return nil }
        try? files.createDirectory(at: folder, withIntermediateDirectories: true)
        for old in (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? [] where old.lastPathComponent.hasPrefix(chat) { try? files.removeItem(at: old) }
        try? data.write(to: file, options: .atomic)
        return picture
    }

    /// iOS cuts the circle.
    private static func draw(chat: String, look: String, name: String, picture: UIImage?) -> Data {
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (1, true)
        let all = CGRect(x: 0, y: 0, width: side, height: side)
        func put(_ picture: UIImage, _ scale: CGFloat) {
            let size = CGSize(width: picture.size.width * scale, height: picture.size.height * scale)
            picture.draw(in: CGRect(x: all.midX - size.width / 2, y: all.midY - size.height / 2, width: size.width, height: size.height))
        }
        return UIGraphicsImageRenderer(size: all.size, format: format).pngData { page in
            switch (look, picture) {
            case ("photo", let picture?): put(picture, side / max(1, min(picture.size.width, picture.size.height)))
            case ("team", _):
                color(0xF4E8BE).setFill()
                page.fill(all)
                color(0x111111).setFill()
                sign(in: all).fill()
            // A client's logo stands whole and is never cut.
            case ("client", let picture?):
                color(0x5C5647).setFill()
                page.fill(all)
                put(picture, side * 0.62 / max(1, picture.size.width, picture.size.height))
            default:
                let place = chat.utf8.reduce(0) { $0 + Int($1) } % names.count, top = color(names[place])
                var (red, green, blue, clear) = (CGFloat(0), CGFloat(0), CGFloat(0), CGFloat(0))
                top.getRed(&red, green: &green, blue: &blue, alpha: &clear)
                let low = UIColor(red: red * 0.6, green: green * 0.6, blue: blue * 0.6, alpha: 1)
                if let fade = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [top.cgColor, low.cgColor] as CFArray, locations: nil) {
                    page.cgContext.drawLinearGradient(fade, start: .zero, end: CGPoint(x: 0, y: side), options: [])
                }
                let letters = name.split(separator: " ").prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
                let words = NSAttributedString(string: letters.isEmpty ? "?" : letters, attributes: [.font: font(side * 0.36), .foregroundColor: UIColor.white]), size = words.size()
                words.draw(at: CGPoint(x: all.midX - size.width / 2, y: all.midY - size.height / 2))
            }
        }
    }

    private static func color(_ hex: UInt32) -> UIColor { UIColor(red: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1) }

    /// The letters of the app, out of the app this part lies in.
    private static func font(_ size: CGFloat) -> UIFont {
        let file = Bundle.main.bundleURL.deletingLastPathComponent().deletingLastPathComponent().appending(path: "Outfit-SemiBold.ttf")
        guard let found = (CTFontManagerCreateFontDescriptorsFromURL(file as CFURL) as? [CTFontDescriptor])?.first else { return .systemFont(ofSize: size, weight: .semibold) }
        return CTFontCreateWithFontDescriptor(found, size, nil) as UIFont
    }

    /// Viola's sign.
    private static func sign(in all: CGRect) -> UIBezierPath {
        let scale = all.width * 0.5 / 520.04, path = UIBezierPath()
        for part: [(CGFloat, CGFloat)] in [
            [(520.04, 43.31), (520.04, 251.65), (261.06, 418.21), (0, 251.65), (0, 43.31), (123.41, 124.32), (123.41, 195.62), (261.06, 285.42), (397.6, 195.62), (397.6, 124.32)],
            [(397.6, 0.02), (397.6, 124.32), (261.06, 214.68), (123.41, 124.32), (123.41, 0), (261.06, 86.62)],
        ] {
            for (place, one) in part.enumerated() {
                let point = CGPoint(x: all.midX + (one.0 - 260.02) * scale, y: all.midY + (one.1 - 209.1) * scale)
                if place == 0 { path.move(to: point) } else { path.addLine(to: point) }
            }
            path.close()
        }
        return path
    }
}
