import SwiftUI
import UIKit

/// Drawing on an A4 sheet by millimetres and points, for the pages that look the same every time.
protocol Drawn {}
extension Drawn {
    static func mm(_ value: CGFloat) -> CGFloat { value * 72 / 25.4 }
    typealias At = DrawnPlace

    // MARK: Words

    static func text(_ words: String, _ size: CGFloat, _ color: UIColor, bold: Bool = false, most: CGFloat = .infinity, spacing: CGFloat = 0) -> NSAttributedString {
        func make(_ size: CGFloat) -> NSAttributedString {
            NSAttributedString(string: words, attributes: [.font: UIFont.viola(size, bold ? .bold : .medium).withSize(size), .foregroundColor: color, .kern: size * spacing])
        }
        let whole = make(size), width = whole.size().width
        return width > most ? make(max(6, size * most / width)) : whole
    }
    /// The words stand with their middle on `y`.
    static func write(_ words: NSAttributedString, _ x: CGFloat, _ y: CGFloat, _ at: At = .start) {
        let size = words.size()
        let left =
            switch at {
            case .start: x;
            case .center: x - size.width / 2;
            case .end: x - size.width
            }
        words.draw(at: CGPoint(x: left, y: y - size.height / 2))
    }
    static func fill(_ path: CGPath, _ color: UIColor, _ context: CGContext) { context.addPath(path); context.setFillColor(color.cgColor); context.fillPath() }
    static func pill(_ rect: CGRect, _ color: UIColor, _ context: CGContext) {
        fill(CGPath(roundedRect: rect, cornerWidth: rect.height / 2, cornerHeight: rect.height / 2, transform: nil), color, context)
    }
    static func dot(_ x: CGFloat, _ y: CGFloat, _ radius: CGFloat, _ color: UIColor, _ context: CGContext) {
        fill(CGPath(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2), transform: nil), color, context)
    }

    /// A picture inside a place, as large as it fits.
    static func picture(_ picture: UIImage, in place: CGRect) {
        let share = min(place.width / max(1, picture.size.width), place.height / max(1, picture.size.height)),
            room = CGSize(width: picture.size.width * share, height: picture.size.height * share)
        picture.draw(in: CGRect(x: place.midX - room.width / 2, y: place.midY - room.height / 2, width: room.width, height: room.height))
    }
}
enum DrawnPlace { case start, center, end }
