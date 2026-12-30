import CoreImage.CIFilterBuiltins
import SwiftUI
import WorkspaceCore

/// A QR code in the look of a page: drawn from its squares, so print stays sharp at any size.
nonisolated struct QRArt: Sendable {
    enum Shape: String, CaseIterable, Identifiable, Sendable { case soft = "Soft", dots = "Dots", square = "Classic"; var id: String { rawValue } }
    struct Card: Sendable { var colour: String, text: String, title: String, address: String }

    private let count: Int
    private let squares: [Bool]

    init?(_ address: String) {
        let filter = CIFilter.qrCodeGenerator()
        // High error correction keeps it readable under the logo.
        (filter.message, filter.correctionLevel) = (Data(address.utf8), "H")
        guard let made = filter.outputImage, let image = CIContext(options: [.useSoftwareRenderer: true]).createCGImage(made, from: made.extent) else { return nil }
        let side = image.width
        var dots = [UInt8](repeating: 255, count: side * side)
        guard
            dots.withUnsafeMutableBytes({ room -> Bool in
                guard
                    let canvas = CGContext(
                        data: room.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side, space: CGColorSpaceCreateDeviceGray(),
                        bitmapInfo: CGImageAlphaInfo.none.rawValue)
                else { return false }
                canvas.interpolationQuality = .none
                canvas.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
                return true
            })
        else { return nil }
        // The three big corners reach the edges of the code, so its first and last dark squares are its border.
        guard let first = dots.firstIndex(where: { $0 < 128 }).map({ $0 % side }), first * 2 < side else { return nil }
        let count = side - first * 2
        (self.count, squares) = (count, (0 ..< count * count).map { dots[($0 / count + first) * side + $0 % count + first] < 128 })
    }

    /// Draws the code alone in a square, or on a card with the page's name.
    static let cardSize = CGSize(width: 1200, height: 1500), codeSize = CGSize(width: 1600, height: 1600)

    @MainActor func draw(in canvas: CGContext, size: CGSize, colour: String, shape: Shape, logo: LogoArt?, card: Card?) {
        let quiet: CGFloat = 4, whole = CGFloat(count) + quiet * 2
        if let card {
            canvas.scaleBy(x: size.width / Self.cardSize.width, y: size.height / Self.cardSize.height)
            UIColor(bio: card.colour)?.setFill()
            canvas.fill(CGRect(origin: .zero, size: Self.cardSize))
            UIColor.white.setFill()
            UIBezierPath(roundedRect: CGRect(x: 120, y: 120, width: 960, height: 960), cornerRadius: 72).fill()
            words(card.title, 84, .bold, card.text, top: 1150)
            words(card.address, 44, .medium, card.text, top: 1296)
            canvas.translateBy(x: 120, y: 120)
            canvas.scaleBy(x: 960 / whole, y: 960 / whole)
        } else {
            UIColor.white.setFill()
            canvas.fill(CGRect(origin: .zero, size: size))
            canvas.scaleBy(x: size.width / whole, y: size.height / whole)
        }
        canvas.translateBy(x: quiet, y: quiet)
        code(colour, shape, logo)
    }

    @MainActor private func words(_ text: String, _ size: CGFloat, _ weight: Font.Weight, _ colour: String, top: CGFloat) {
        let style: [NSAttributedString.Key: Any] = [.font: UIFont.viola(size, weight).withSize(size), .foregroundColor: UIColor(bio: colour) ?? .black]
        let whole = NSAttributedString(string: text, attributes: style).size(), scale = min(1, 1040 / max(1, whole.width))
        let line = NSAttributedString(string: text, attributes: [.font: UIFont.viola(size, weight).withSize(size * scale), .foregroundColor: UIColor(bio: colour) ?? .black]),
            fit = line.size()
        line.draw(at: CGPoint(x: (Self.cardSize.width - fit.width) / 2, y: top + (whole.height - fit.height) / 2))
    }

    private func code(_ colour: String, _ shape: Shape, _ logo: LogoArt?) {
        // An odd number of squares keeps the logo's plate in the middle of the grid.
        var hole = logo == nil ? 0 : count / 4
        if hole > 0, hole % 2 == 0 { hole -= 1 }
        let from = (count - hole) / 2, mark = count > 21 && count < 45 ? count - 9 : 0
        func isDark(_ x: Int, _ y: Int) -> Bool {
            guard x >= 0, y >= 0, x < count, y < count, squares[y * count + x] else { return false }
            if (y < 7 && (x < 7 || x >= count - 7)) || (y >= count - 7 && x < 7) { return false }
            if mark > 0, x >= mark, x < mark + 5, y >= mark, y < mark + 5 { return false }
            return !(hole > 0 && x >= from && x < from + hole && y >= from && y < from + hole)
        }
        let path = UIBezierPath()
        for y in 0 ..< count {
            for x in 0 ..< count where isDark(x, y) {
                let place = CGRect(x: x, y: y, width: 1, height: 1)
                switch shape {
                case .square: path.append(UIBezierPath(rect: place))
                case .dots: path.append(UIBezierPath(ovalIn: place.insetBy(dx: 0.01, dy: 0.01)))
                case .soft:
                    // A corner is round only where both of its sides are free, so neighbours flow together.
                    let up = isDark(x, y - 1), down = isDark(x, y + 1), left = isDark(x - 1, y), right = isDark(x + 1, y)
                    var corners: UIRectCorner = []
                    if !up, !left { corners.insert(.topLeft) }
                    if !up, !right { corners.insert(.topRight) }
                    if !down, !left { corners.insert(.bottomLeft) }
                    if !down, !right { corners.insert(.bottomRight) }
                    path.append(UIBezierPath(roundedRect: place, byRoundingCorners: corners, cornerRadii: CGSize(width: 0.5, height: 0.5)))
                }
            }
        }
        let ink = UIColor(bio: colour) ?? .black, round: (CGFloat, CGFloat, CGFloat) = shape == .square ? (0, 0, 0) : shape == .dots ? (2.6, 1.8, 1.3) : (2.2, 1.35, 0.95)
        ink.setFill()
        path.fill()
        for (x, y) in [(0, 0), (count - 7, 0), (0, count - 7)] {
            for (inset, corner, fill) in [(CGFloat(0), round.0, ink), (1, round.1, .white), (2, round.2, ink)] {
                fill.setFill()
                UIBezierPath(roundedRect: CGRect(x: x, y: y, width: 7, height: 7).insetBy(dx: inset, dy: inset), cornerRadius: corner).fill()
            }
        }
        // The small square near the last corner helps scanners with the grid: drawn whole, like the big ones.
        if mark > 0 {
            let line = UIBezierPath(roundedRect: CGRect(x: CGFloat(mark) + 0.5, y: CGFloat(mark) + 0.5, width: 4, height: 4), cornerRadius: round.0 / 3)
            line.lineWidth = 1
            ink.setStroke()
            line.stroke()
            ink.setFill()
            UIBezierPath(roundedRect: CGRect(x: mark + 2, y: mark + 2, width: 1, height: 1), cornerRadius: round.2 / 4).fill()
        }
        if let logo, hole > 1 {
            let room = CGRect(x: CGFloat(from) + 0.5, y: CGFloat(from) + 0.5, width: CGFloat(hole - 1), height: CGFloat(hole - 1)), wide = CGFloat(logo.picture.width),
                high = CGFloat(logo.picture.height), scale = min(room.width / wide, room.height / high)
            let place = CGRect(x: room.midX - wide * scale / 2, y: room.midY - high * scale / 2, width: wide * scale, height: high * scale), canvas = UIGraphicsGetCurrentContext()
            canvas?.saveGState()
            if logo.isSolid, shape != .square { UIBezierPath(roundedRect: place, cornerRadius: min(place.width, place.height) * 0.2).addClip() }
            // A pale logo would vanish on the white plate: give it the code's colour.
            logo.tinted(!logo.isSolid && logo.light > 0.72 ? colour : "").draw(in: place)
            canvas?.restoreGState()
        }
    }
}

/// The QR code of a page, to save, print and share.
struct QRSheet: View {
    var title: String
    var slug: String
    var address: URL
    var photo: String
    var text: String
    var panel: String
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var logo: LogoArt?
    @State private var hasLogo = true
    @State private var isCard = true
    @State private var shape = QRArt.Shape.soft
    @State private var colour = LogoArt.ink
    @State private var isCopied = 0

    private var shownAddress: String { address.absoluteString.replacingOccurrences(of: "https://", with: "") }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    if let code = QRArt(address.absoluteString) {
                        let size = isCard ? QRArt.cardSize : QRArt.codeSize
                        Image(uiImage: picture(code, size, scale: 0.6)).resizable().scaledToFit().clipShape(.rect(cornerRadius: 22)).frame(maxWidth: 330).frame(maxWidth: .infinity)
                            .accessibilityLabel("QR code that opens \(shownAddress)")
                        Button {
                            UIPasteboard.general.url = address; isCopied += 1; person.tell("Link copied.")
                        } label: {
                            Inset {
                                HStack {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text("Opens").font(.small).foregroundStyle(Look.quiet); Text(shownAddress).font(.strong).lineLimit(1)
                                    }; Spacer(); Image(systemName: "doc.on.doc").foregroundStyle(Look.cream)
                                }
                            }
                        }
                        .buttonStyle(.press).sensoryFeedback(.success, trigger: isCopied)
                        Picker("Print as", selection: $isCard) {
                            Text("Card with name").tag(true); Text("Code only").tag(false)
                        }.pickerStyle(.segmented)
                        Picker("Shape", selection: $shape) { ForEach(QRArt.Shape.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.segmented)
                        if BioLook.contrast(text, "#ffffff") >= 5, BioLook.contrast(text, LogoArt.ink) > 1.3 {
                            Swatches(title: "Colour", all: [(LogoArt.ink, "Black"), (text, "Page colour")], chosen: $colour)
                        }
                        if logo != nil { Toggle("Logo in the middle", isOn: $hasLogo).font(.text).tint(Look.gold) }
                        HStack(spacing: 10) {
                            share("Picture", "photo") { Paper.file(picture(code, size, scale: isCard ? 2 : 1).pngData() ?? Data(), named: "\(name).png") }
                            share("PDF for print", "printer") { Paper.file(pdf(code, size), named: "\(name).pdf") }
                        }
                        Text("If you change this page's address later, printed codes stop working.").font(.small).foregroundStyle(Look.faint)
                    }
                }
                .padding(18)
            }
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
        }
        .task {
            guard let place = person.workspace.bioPicture(photo), let picture = await Pictures.shared.picture(place, side: 512), let data = picture.pngData() else { return }
            logo = try? await LogoArt.read(data)
        }
    }

    private var name: String { "\(slug == "default" ? "bio-link" : slug)-qr" }
    private var card: QRArt.Card? {
        guard isCard else { return nil }
        let ink = BioLook.contrast(text, panel) >= 4.5 ? text : BioLook.contrast("#ffffff", panel) > BioLook.contrast(LogoArt.ink, panel) ? "#ffffff" : LogoArt.ink
        return QRArt.Card(colour: panel, text: ink, title: title, address: shownAddress)
    }

    private func picture(_ code: QRArt, _ size: CGSize, scale: CGFloat) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (scale, true)
        return UIGraphicsImageRenderer(size: size, format: format).image {
            code.draw(in: $0.cgContext, size: size, colour: colour, shape: shape, logo: hasLogo ? logo : nil, card: card)
        }
    }
    private func pdf(_ code: QRArt, _ size: CGSize) -> Data {
        // 72 points are one inch: the card prints 10 cm wide.
        let page = CGSize(width: 283.5, height: 283.5 * size.height / size.width)
        return UIGraphicsPDFRenderer(bounds: CGRect(origin: .zero, size: page)).pdfData {
            $0.beginPage(); code.draw(in: $0.cgContext, size: page, colour: colour, shape: shape, logo: hasLogo ? logo : nil, card: card)
        }
    }

    private func share(_ title: String, _ icon: String, _ make: @escaping () -> URL?) -> some View { ShareFileButton(title: title, icon: icon, make: make) }
}

/// Makes a file when the person asks for it, and hands it to the phone's share sheet.
struct ShareFileButton: View {
    var title: String
    var icon: String
    var make: () -> URL?
    @State private var file: SharedFile?
    struct SharedFile: Identifiable { var id: URL }

    var body: some View {
        QuietButton(title: title, icon: icon) { file = make().map(SharedFile.init) }.appSheet(item: $file) {
            ShareSheet(items: [$0.id]).presentationDetents([.medium, .large]).ignoresSafeArea()
        }
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    var items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ sheet: UIActivityViewController, context: Context) {}
}
