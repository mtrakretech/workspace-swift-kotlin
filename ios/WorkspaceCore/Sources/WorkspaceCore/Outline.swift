import Foundation

/// The website's own icon shapes, read from the same path text (`M4 10a3 3 0 0 1 …`), so both draw the same icon.
public struct Outline: Sendable, Equatable {
    public struct Point: Sendable, Equatable {
        public var x: Double, y: Double
        public init(_ x: Double, _ y: Double) { (self.x, self.y) = (x, y) }
    }

    public enum Step: Sendable, Equatable {
        case move(Point)
        case line(Point)
        case curve(Point, Point, to: Point)
        case close
    }

    public private(set) var steps: [Step] = []

    public init(_ text: String) {
        var numbers = Numbers(text)
        var at = Point(0, 0), start = Point(0, 0), last: Point?
        var command: Character = "M"
        while let next = numbers.command(after: command) {
            command = next
            let isRelative = command.isLowercase
            let base = isRelative ? at : Point(0, 0)
            func point() -> Point? {
                guard let x = numbers.number(), let y = numbers.number() else { return nil }
                return Point(base.x + x, base.y + y)
            }
            var handle: Point?
            switch command.uppercased() {
            case "M":
                guard let to = point() else { return }
                steps.append(.move(to))
                (at, start) = (to, to)
                command = isRelative ? "l" : "L"
            case "L":
                guard let to = point() else { return }
                steps.append(.line(to))
                at = to
            case "H":
                guard let x = numbers.number() else { return }
                at.x = base.x + x
                steps.append(.line(at))
            case "V":
                guard let y = numbers.number() else { return }
                at.y = base.y + y
                steps.append(.line(at))
            case "C":
                guard let first = point(), let second = point(), let to = point() else { return }
                steps.append(.curve(first, second, to: to))
                (at, handle) = (to, second)
            case "S":
                guard let second = point(), let to = point() else { return }
                let first = last.map { Point(2 * at.x - $0.x, 2 * at.y - $0.y) } ?? at
                steps.append(.curve(first, second, to: to))
                (at, handle) = (to, second)
            case "Q":
                guard let middle = point(), let to = point() else { return }
                func toward(_ end: Point) -> Point { Point(end.x + (middle.x - end.x) * 2 / 3, end.y + (middle.y - end.y) * 2 / 3) }
                steps.append(.curve(toward(at), toward(to), to: to))
                at = to
            case "A":
                guard let rx = numbers.number(), let ry = numbers.number(), let turn = numbers.number(), let large = numbers.flag(), let sweep = numbers.flag(), let to = point()
                else { return }
                steps += Self.arc(from: at, to: to, rx: abs(rx), ry: abs(ry), turn: turn * .pi / 180, isLarge: large, isClockwise: sweep)
                at = to
            case "Z":
                steps.append(.close)
                at = start
            default: return
            }
            last = handle
        }
    }

    /// An arc of an ellipse as curves of at most a quarter turn, by the rules of the SVG standard.
    private static func arc(from: Point, to: Point, rx: Double, ry: Double, turn: Double, isLarge: Bool, isClockwise: Bool) -> [Step] {
        guard rx > 0, ry > 0, from != to else { return from == to ? [] : [.line(to)] }
        let (cosine, sine) = (cos(turn), sin(turn))
        let dx = (from.x - to.x) / 2, dy = (from.y - to.y) / 2
        let x = cosine * dx + sine * dy, y = -sine * dx + cosine * dy
        let stretch = max(1, (x * x / (rx * rx) + y * y / (ry * ry)).squareRoot())
        let (a, b) = (rx * stretch, ry * stretch)
        let below = a * a * y * y + b * b * x * x
        let factor = (isLarge == isClockwise ? -1 : 1) * (max(0, a * a * b * b - below) / below).squareRoot()
        let cx = factor * a * y / b, cy = -factor * b * x / a
        let middle = Point(cosine * cx - sine * cy + (from.x + to.x) / 2, sine * cx + cosine * cy + (from.y + to.y) / 2)
        let begin = atan2((y - cy) / b, (x - cx) / a)
        var way = atan2((-y - cy) / b, (-x - cx) / a) - begin
        if isClockwise, way < 0 { way += 2 * .pi }
        if !isClockwise, way > 0 { way -= 2 * .pi }
        let count = max(1, Int((abs(way) / (.pi / 2)).rounded(.up)))
        let part = way / Double(count), reach = 4 / 3 * tan(part / 4)
        func place(_ u: Double, _ v: Double) -> Point { Point(middle.x + cosine * a * u - sine * b * v, middle.y + sine * a * u + cosine * b * v) }
        return (0 ..< count).map { index in
            let one = begin + part * Double(index), two = one + part
            return .curve(
                place(cos(one) - reach * sin(one), sin(one) + reach * cos(one)), place(cos(two) + reach * sin(two), sin(two) - reach * cos(two)),
                to: index == count - 1 ? to : place(cos(two), sin(two)))
        }
    }

    private struct Numbers {
        private let letters: [Character]
        private var place = 0
        init(_ text: String) { letters = Array(text) }

        private mutating func skip() { while place < letters.count, letters[place] == " " || letters[place] == "," || letters[place].isNewline { place += 1 } }

        /// The next command, or the same one again when more numbers follow.
        mutating func command(after known: Character) -> Character? {
            skip()
            guard place < letters.count else { return nil }
            guard letters[place].isLetter else { return known }
            defer { place += 1 }
            return letters[place]
        }

        /// The two flags of an arc can stand without a space: `0 01.5.5`.
        mutating func flag() -> Bool? {
            skip()
            guard place < letters.count, letters[place] == "0" || letters[place] == "1" else { return nil }
            defer { place += 1 }
            return letters[place] == "1"
        }

        mutating func number() -> Double? {
            skip()
            let start = place
            var hasPoint = false
            if place < letters.count, letters[place] == "-" || letters[place] == "+" { place += 1 }
            while place < letters.count {
                let letter = letters[place]
                if letter == "." { if hasPoint { break } else { hasPoint = true } } else if !letter.isNumber { break }
                place += 1
            }
            return Double(String(letters[start ..< place]))
        }
    }
}
