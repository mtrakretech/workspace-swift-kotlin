import SwiftUI
import UIKit
import WorkspaceCore

/// One client's month on an A4 sheet, in the two layouts of the website. The sizes are its millimetres and points.
enum MonthPaper {
    private static func mm(_ value: CGFloat) -> CGFloat { value * 72 / 25.4 }
    private enum At { case start, center, end }

    static func pdf(_ sheets: [PrintedMonth], isPortrait: Bool, logo: UIImage?) -> Data {
        let page = CGRect(x: 0, y: 0, width: mm(isPortrait ? 210 : 297), height: mm(isPortrait ? 297 : 210))
        return UIGraphicsPDFRenderer(bounds: page).pdfData { file in
            for sheet in sheets {
                file.beginPage()
                if isPortrait { portrait(file.cgContext, sheet, logo) } else { landscape(file.cgContext, sheet) }
            }
        }
    }

    // MARK: Words

    private static func text(_ words: String, _ size: CGFloat, _ color: UIColor, bold: Bool = false, most: CGFloat = .infinity, spacing: CGFloat = 0) -> NSAttributedString {
        func make(_ size: CGFloat) -> NSAttributedString { NSAttributedString(string: words, attributes: [.font: UIFont.viola(size, bold ? .bold : .medium).withSize(size), .foregroundColor: color, .kern: size * spacing]) }
        let whole = make(size), width = whole.size().width
        return width > most ? make(max(6, size * most / width)) : whole
    }
    /// The words stand with their middle on `y`.
    private static func write(_ words: NSAttributedString, _ x: CGFloat, _ y: CGFloat, _ at: At = .start) {
        let size = words.size()
        words.draw(at: CGPoint(x: switch at { case .start: x; case .center: x - size.width / 2; case .end: x - size.width }, y: y - size.height / 2))
    }
    private static func color(_ value: String?, _ usual: UInt32) -> UIColor { UIColor(value.flatMap { $0.wholeMatch(of: #/\#[0-9A-Fa-f]{6}/#) == nil ? nil : Color(server: $0) } ?? Color(hex: usual)) }
    private static func shape(_ outline: String, _ width: CGFloat, _ height: CGFloat, in rect: CGRect) -> CGPath {
        // The outline is drawn on a square of its own size, then stretched to the place it gets.
        let side = max(width, height), square = CGRect(x: 0, y: 0, width: side, height: side)
        let path = Outline(outline).path(in: square, field: side)
        return path.applying(CGAffineTransform(a: rect.width / width, b: 0, c: 0, d: rect.height / height, tx: rect.minX, ty: rect.minY)).cgPath
    }
    private static func fill(_ path: CGPath, _ color: UIColor, _ context: CGContext) { context.addPath(path); context.setFillColor(color.cgColor); context.fillPath() }
    private static func pill(_ rect: CGRect, _ color: UIColor, _ context: CGContext) { fill(CGPath(roundedRect: rect, cornerWidth: rect.height / 2, cornerHeight: rect.height / 2, transform: nil), color, context) }
    private static func dot(_ x: CGFloat, _ y: CGFloat, _ radius: CGFloat, _ color: UIColor, _ context: CGContext) { fill(CGPath(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2), transform: nil), color, context) }

    // MARK: Landscape

    private static func landscape(_ context: CGContext, _ sheet: PrintedMonth) {
        let ink = UIColor(white: 0.067, alpha: 1), left = mm(12.2), right = mm(297 - 12.2), top = mm(11.8), bottom = mm(210 - 11.2)
        let heading = text(sheet.heading, 30, ink)
        write(text(sheet.client.name, 32, ink, most: right - left - heading.size().width - mm(8)), left, top + 16)
        write(heading, right, top + 16, .end)
        let footer = bottom - 6, designs = text("\(sheet.designs) Design", 11, ink)
        write(designs, left, footer)
        write(text("\(sheet.reels) Reel", 11, ink), left + designs.size().width + mm(7), footer)
        write(text("@violakrd", 11, ink), (left + right) / 2, footer, .center)
        write(text("Viola Agency", 11, ink), right, footer, .end)

        let from = top + 32 + mm(3.4), to = bottom - 12 - mm(3.4), head = mm(7.2), cell = (right - left) / 7, weeks = sheet.weeks, row = (to - from - head) / CGFloat(weeks.count)
        for (place, day) in ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"].enumerated() { write(text(day, 10.5, ink), left + cell * (CGFloat(place) + 0.5), from + head / 2, .center) }
        for (week, days) in weeks.enumerated() {
            for (place, day) in days.enumerated() {
                let x = left + cell * CGFloat(place), y = from + head + row * CGFloat(week), isInside = Month(of: day) == sheet.month
                write(text("\(day.day)", 11, isInside ? ink : UIColor(white: 0.72, alpha: 1)), x + mm(2.2), y + mm(2.1) + 5.5)
                let labels = isInside ? sheet.days[day]?.labels ?? [] : [], middle = y + (11 + row) / 2
                for (index, label) in labels.enumerated() { write(text(label, 21, ink, bold: true, spacing: -0.03), x + cell / 2, middle + (CGFloat(index) - CGFloat(labels.count - 1) / 2) * (21 + mm(4)), .center) }
            }
        }
        context.setStrokeColor(ink.cgColor)
        context.setLineWidth(0.75)
        for place in 0 ... 7 { context.move(to: CGPoint(x: left + cell * CGFloat(place), y: from)); context.addLine(to: CGPoint(x: left + cell * CGFloat(place), y: to)) }
        for y in [from] + (0 ... weeks.count).map({ from + head + row * CGFloat($0) }) { context.move(to: CGPoint(x: left, y: y)); context.addLine(to: CGPoint(x: right, y: y)) }
        context.strokePath()
    }

    // MARK: Portrait

    private static func portrait(_ context: CGContext, _ sheet: PrintedMonth, _ logo: UIImage?) {
        let primary = color(sheet.client.primaryColor, 0x0F3F35), accent = color(sheet.client.accentColor, 0xFFD22E), reel = color(sheet.client.reelColor, 0xFF3366), ink = color(sheet.client.textColor, 0xFFFFFF)
        let production = UIColor(white: 0x8E / 255, alpha: 1), left = mm(13), width = mm(184)

        // The client, with the logo and the name in the middle of the pill.
        let top = CGRect(x: left, y: mm(18), width: width, height: mm(35)), name = sheet.client.name.trimmingCharacters(in: .whitespaces)
        pill(top, primary, context)
        let size: CGFloat = switch name.count { case 0 ... 10: 52; case 11 ... 16: 38; case 17 ... 22: 31; case 23 ... 30: 25; case 31 ... 40: 20; default: 16 }
        let title = text(name, size, ink, most: mm(121)), start = top.midX - (mm(37) + title.size().width) / 2, frame = CGRect(x: start, y: top.midY - mm(11), width: mm(27), height: mm(22))
        if let logo {
            let share = min(frame.width / logo.size.width, frame.height / logo.size.height), room = CGSize(width: logo.size.width * share, height: logo.size.height * share)
            logo.draw(in: CGRect(x: frame.midX - room.width / 2, y: frame.midY - room.height / 2, width: room.width, height: room.height))
        } else { write(text(String(name.prefix(1)).uppercased().ifEmpty("C"), 16, ink), frame.midX, frame.midY, .center) }
        write(title, start + mm(37), top.midY)

        // The month's shape: a sheet with a step, and the month's name in the step.
        let sheetTop = mm(60), sheetEnd = mm(252)
        fill(shape("M0 16 C0 7 7 0 16 0 H72 C79.7 0 86 6.3 86 14 V22 C86 29.7 92.3 36 100 36 H166 C176 36 184 44 184 54 V169 C184 179 176 187 166 187 H18 C8 187 0 179 0 169 Z", 184, 187, in: CGRect(x: left, y: sheetTop, width: width, height: sheetEnd - sheetTop)), primary, context)
        write(text(sheet.month.month < 10 ? "0\(sheet.month.month)" : "\(sheet.month.month)", 49, ink), left + mm(13), sheetTop + mm(18) + 24)
        let named = CGRect(x: left + width - mm(88), y: sheetTop, width: mm(88), height: mm(26))
        pill(named, accent, context)
        write(text(sheet.monthName, 43, primary, most: mm(68)), named.midX, named.midY, .center)

        let step = (width - mm(19)) / 7, cell = step - mm(3)
        func column(_ place: Int) -> CGFloat { left + mm(11) + step * CGFloat(place) + cell / 2 }
        let weekdays = sheetTop + mm(63), days = weekdays + 15 + mm(10), row = (sheetEnd - mm(12) - days + mm(1.6)) / CGFloat(sheet.weeks.count)
        for (place, day) in ["SU", "MO", "TU", "WE", "TH", "FR", "SA"].enumerated() { write(text(day, 15, ink.withAlphaComponent(place == 5 ? 0.2 : 1)), column(place), weekdays + 7.5, .center) }
        for (week, dates) in sheet.weeks.enumerated() {
            for (place, date) in dates.enumerated() where Month(of: date) == sheet.month {
                let x = column(place), y = days + row * CGFloat(week) + (row - mm(1.6)) / 2, calm: CGFloat = place == 5 ? 0.18 : 1, mark = sheet.days[date]?.mark
                let circle: UIColor? = switch mark { case .reel: reel; case .design: accent; case .cgi: UIColor(Color(hex: 0xF97316)); default: nil }
                if let circle {
                    dot(x, y, mm(5.9), circle.withAlphaComponent(calm), context)
                    write(text("\(date.day)", 16.5, (mark == .design ? primary : ink).withAlphaComponent(calm)), x, y, .center)
                } else { write(text("\(date.day)", 32, (mark == .production ? production : ink).withAlphaComponent(calm)), x, y, .center) }
            }
        }

        let foot = mm(280)
        for (place, one) in [(production, "Production Day"), (accent, "\(sheet.designs) Design"), (reel, "\(sheet.reels) Reel")].enumerated() {
            let y = foot - mm(2.5) - mm(7.2) * CGFloat(2 - place)
            dot(left + mm(2.5), y, mm(2.5), one.0, context)
            write(text(one.1, 8, UIColor(white: 0.16, alpha: 1), bold: true), left + mm(8), y)
        }
        let center = left + width / 2, brand = text("VIOLA", 21, primary), lockup = center - (mm(17) + brand.size().width) / 2, middle = foot - mm(12)
        let share = min(mm(13.8) / 520.04, mm(10) / 418.21), mark = CGRect(x: lockup + (mm(13.8) - 520.04 * share) / 2, y: middle - 418.21 * share / 2, width: 520.04 * share, height: 418.21 * share)
        for outline in ["M520.04 43.31V251.65L261.06 418.21L0 251.65V43.31C17.27 54.65 108.33 114.42 123.41 124.32V195.62L261.06 285.42L397.6 195.62V124.32C419.64 109.75 496.72 58.74 520.04 43.31Z", "M397.6 0L397.6 124.32L261.06 214.68L123.41 124.32L123.41 0L261.06 86.62Z"] { fill(shape(outline, 520.04, 418.21, in: mark), primary, context) }
        write(brand, lockup + mm(17), middle)
        write(text("Marketing and Technology Agency", 9.2, primary), center, middle + mm(8.6), .center)
    }
}

/// Prints a month, or saves it as a PDF from the phone's own print sheet. One client can choose between two layouts.
struct PrintSheet: View {
    var page: CalendarPage
    var client: ClientRef
    @Environment(\.dismiss) private var dismiss
    @State private var isBusy = false

    var body: some View {
        FittedSheet {
            Words("Print \(client.name)").font(.heading)
            HStack(spacing: 12) {
                layout("Landscape", "The whole month as a table.", 50, 35, isPortrait: false)
                layout("Portrait", "In the client's colours.", 35, 50, isPortrait: true)
            }
            .disabled(isBusy)
        }
    }
    private func layout(_ title: String, _ words: String, _ width: CGFloat, _ height: CGFloat, isPortrait: Bool) -> some View {
        Button { Task { isBusy = true; dismiss(); await Self.out(page, client, isPortrait: isPortrait) } } label: {
            VStack(alignment: .leading, spacing: 8) {
                RoundedRectangle(cornerRadius: 4).fill(Look.cream.opacity(0.08)).strokeBorder(Look.cream, lineWidth: 1.5).frame(width: width, height: height).frame(height: 52)
                Text(title).font(.strong)
                Text(words).font(.small).foregroundStyle(Look.quiet).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
            }
            .padding(16).frame(maxWidth: .infinity, minHeight: 150, alignment: .topLeading).background(Look.inset, in: .rect(cornerRadius: 18))
        }
        .buttonStyle(.press)
    }

    /// False when nobody has work in this month.
    @discardableResult static func out(_ page: CalendarPage, _ client: ClientRef?, isPortrait: Bool) async -> Bool {
        let sheets = page.printed(client)
        guard let first = sheets.first else { return false }
        let logo = isPortrait ? await Pictures.shared.picture(first.client.mainLogoUrl, side: 700) : nil
        let who = client?.name ?? page.employees.first { $0.id == page.selectedUserId }?.name ?? "All clients"
        Paper.printOut(MonthPaper.pdf(sheets, isPortrait: isPortrait, logo: logo), named: "\(who) - \(first.monthName) \(page.year)")
        return true
    }
}
