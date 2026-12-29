import SwiftUI
import WorkspaceCore

/// A logo without the empty space around it, and how light its colours are.
nonisolated struct LogoArt: Sendable {
    /// Where the picture goes: the browser tab, the photo of the page, or a link.
    enum Use: Sendable { case tab, photo, icon }
    static let ink = "#17131b"

    var picture: CGImage
    var light: Double
    /// A picture that fills its whole box. Another colour would leave a plain block of it.
    var isSolid: Bool

    @concurrent static func read(_ data: Data) async throws -> LogoArt {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 1024
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil), let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            throw LogoProblem(errorDescription: "This logo can't be opened on the phone. Add it as a PNG.")
        }
        let wide = image.width, high = image.height
        var dots = [UInt8](repeating: 0, count: wide * high * 4)
        let space = CGColorSpace(name: CGColorSpace.sRGB)!
        let isDrawn = dots.withUnsafeMutableBytes { room -> Bool in
            guard
                let canvas = CGContext(
                    data: room.baseAddress, width: wide, height: high, bitsPerComponent: 8, bytesPerRow: wide * 4, space: space,
                    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
            else { return false }
            canvas.draw(image, in: CGRect(x: 0, y: 0, width: wide, height: high))
            return true
        }
        guard isDrawn else { throw LogoProblem(errorDescription: "This logo can't be opened.") }
        var left = wide, top = high, right = -1, bottom = -1, sum = 0.0, weight = 0.0
        for y in 0 ..< high {
            for x in 0 ..< wide {
                let at = (y * wide + x) * 4, alpha = Double(dots[at + 3])
                guard alpha >= 12 else { continue }
                (left, right, top, bottom) = (min(left, x), max(right, x), min(top, y), max(bottom, y))
                // The colours already carry their alpha.
                sum += 0.299 * Double(dots[at]) + 0.587 * Double(dots[at + 1]) + 0.114 * Double(dots[at + 2])
                weight += alpha
            }
        }
        guard right >= 0, let cut = image.cropping(to: CGRect(x: left, y: top, width: right - left + 1, height: bottom - top + 1)) else {
            throw LogoProblem(errorDescription: "This logo is empty.")
        }
        return LogoArt(picture: cut, light: sum / weight, isSolid: weight / 255 > Double(cut.width * cut.height) * 0.97)
    }

    private static func light(_ hex: String) -> Double {
        let value = Int(hex.dropFirst(), radix: 16) ?? 0
        return (0.299 * Double(value >> 16) + 0.587 * Double(value >> 8 & 255) + 0.114 * Double(value & 255)) / 255
    }

    /// Colours to start with, so the logo can be seen: many are white on nothing. An empty one means the logo's own, or none.
    func start(_ use: Use, surface: String, text: String) -> (colour: String, background: String) {
        if use == .tab { return ("", isSolid ? "" : light > 0.72 ? Self.ink : "#ffffff") }
        return (!isSolid && abs(light - Self.light(surface)) < 0.3 ? text : "", "")
    }

    /// A square picture with the logo in the middle.
    func draw(_ use: Use, colour: String, background: String) -> UIImage {
        let side: CGFloat = use == .tab ? 256 : 512, format = UIGraphicsImageRendererFormat()
        (format.scale, format.opaque) = (1, use == .photo && !background.isEmpty)
        return UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            let whole = CGRect(x: 0, y: 0, width: side, height: side)
            if let back = UIColor(bio: background) {
                back.setFill()
                // The page cuts the photo to its own shape; the others get round corners here.
                (use == .photo ? UIBezierPath(rect: whole) : UIBezierPath(roundedRect: whole, cornerRadius: side * 0.22)).fill()
            }
            let room = side * (background.isEmpty ? 0.98 : use == .photo ? 0.64 : 0.76)
            let scale = min(room / CGFloat(picture.width), room / CGFloat(picture.height)),
                size = CGSize(width: CGFloat(picture.width) * scale, height: CGFloat(picture.height) * scale)
            tinted(colour).draw(in: CGRect(x: (side - size.width) / 2, y: (side - size.height) / 2, width: size.width, height: size.height))
        }
    }

    func tinted(_ colour: String) -> UIImage {
        let image = UIImage(cgImage: picture)
        return UIColor(bio: colour).map { image.withTintColor($0, renderingMode: .alwaysOriginal) } ?? image
    }

    /// Photo and tab icon for a new page, sent and ready to use.
    @MainActor static func pictures(of client: BioClient, surface: String, text: String, _ workspace: Workspace) async throws -> (photo: String, icon: String) {
        let logo = try await read(try await workspace.bioLogoFile(client))
        func send(_ use: Use) async throws -> String {
            let start = logo.start(use, surface: surface, text: text)
            return try await workspace.addBioPicture(
                logo.draw(use, colour: start.colour, background: start.background).pngData() ?? Data(), named: "\(BioAddress.clean(client.name).ifEmpty("client"))-logo.png",
                type: "image/png")
        }
        return (try await send(.photo), try await send(.tab))
    }
}

nonisolated struct LogoProblem: LocalizedError { var errorDescription: String? }

nonisolated extension UIColor {
    convenience init?(bio hex: String) {
        guard let value = UInt32(hex.dropFirst(), radix: 16), hex.count == 7 else { return nil }
        self.init(red: CGFloat(value >> 16 & 255) / 255, green: CGFloat(value >> 8 & 255) / 255, blue: CGFloat(value & 255) / 255, alpha: 1)
    }
}

/// Choose a client's logo, give it colours that can be seen, and use it as a photo or an icon.
struct ClientLogoSheet: View {
    var use: LogoArt.Use
    var page: BioPage
    var choose: (String) -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var search = ""
    @State private var picked: BioClient?
    @State private var logo: LogoArt?
    @State private var colour = ""
    @State private var background = ""
    @State private var problem: String?
    @State private var isBusy = false

    private var surface: String { page[use == .icon ? .button : .panel] }

    var body: some View {
        NavigationStack {
            Group {
                if let picked {
                    editor(picked)
                } else {
                    Loaded(width: 700) {
                        try await person.workspace.bioClients()
                    } content: { clients, _ in
                        if let problem { Message(text: problem, isProblem: true) }
                        // The page's own client comes first.
                        let shown = clients.filter { !$0.logo.isEmpty && (search.isEmpty || $0.name.localizedStandardContains(search)) }
                            .sorted { $0.owns(title: page.title, clientId: page.clientId) && !$1.owns(title: page.title, clientId: page.clientId) }
                        if shown.isEmpty { Quiet(icon: "photo", title: search.isEmpty ? "No client logos here yet" : "No client with this name") }
                        ClientTiles(clients: shown, picked: nil) { open($0) }
                    }
                    .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Client")
                }
            }
            .navigationTitle(picked?.name ?? (use == .tab ? "Tab icon from a client" : use == .photo ? "Photo from a client" : "Icon from a client")).navigationBarTitleDisplayMode(
                .inline
            )
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if picked == nil {
                        Button("Close", systemImage: "xmark", role: .close) { dismiss() }
                    } else {
                        Button("Clients", systemImage: "chevron.left") { (picked, logo) = (nil, nil) }
                    }
                }
            }
        }
    }

    private func editor(_ client: BioClient) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                if let problem { Message(text: problem, isProblem: true) }
                if let logo {
                    let picture = logo.draw(use, colour: colour, background: background)
                    Image(uiImage: picture).resizable().scaledToFit().frame(width: use == .tab ? 72 : 150).clipShape(
                        use == .photo ? AnyShape(.circle) : AnyShape(.rect(cornerRadius: 4))
                    )
                    .frame(maxWidth: .infinity).frame(height: 210).background(Color(bio: use == .tab ? "#dee1e6" : surface), in: .rect(cornerRadius: 22))
                    if !logo.isSolid {
                        Swatches(title: "Logo colour", all: [("", "Original"), ("#ffffff", "White"), (LogoArt.ink, "Black"), (page[.text], "Page text")], chosen: $colour)
                    }
                    Swatches(
                        title: "Background", all: [("", "None"), ("#ffffff", "White"), (LogoArt.ink, "Black"), (page[.panel], "Page card"), (page[.text], "Page text")],
                        chosen: $background)
                    MainButton(title: "Use this logo", isBusy: isBusy) { send(picture, client) }
                } else if problem == nil {
                    ProgressView().frame(maxWidth: .infinity).padding(.top, 60)
                }
            }
            .padding(18)
        }
    }

    private func open(_ client: BioClient) {
        (picked, logo, problem) = (client, nil, nil)
        Task {
            do {
                let art = try await LogoArt.read(try await person.workspace.bioLogoFile(client))
                guard picked?.id == client.id else { return }
                (colour, background) = art.start(use, surface: surface, text: page[.text])
                logo = art
            } catch { if picked?.id == client.id { (picked, problem) = (nil, error.localizedDescription) } }
        }
    }

    private func send(_ picture: UIImage, _ client: BioClient) {
        // A photo with a background fills its frame, which is how the page treats a JPG.
        let isFull = use == .photo && !background.isEmpty, data = isFull ? picture.jpegData(compressionQuality: 0.94) : picture.pngData()
        guard let data else { return }
        (isBusy, problem) = (true, nil)
        Task {
            do {
                choose(
                    try await person.workspace.addBioPicture(
                        data, named: "\(BioAddress.clean(client.name).ifEmpty("client"))-logo.\(isFull ? "jpg" : "png")", type: isFull ? "image/jpeg" : "image/png"))
                dismiss()
            } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}

/// Clients to choose from, with their logos.
struct ClientTiles: View {
    var clients: [BioClient]
    var picked: String?
    var note: (BioClient) -> String? = { _ in nil }
    var press: (BioClient) -> Void
    @Environment(SignedIn.self) private var person

    init(clients: [BioClient], picked: String?, note: @escaping (BioClient) -> String? = { _ in nil }, press: @escaping (BioClient) -> Void) {
        (self.clients, self.picked, self.note, self.press) = (clients, picked, note, press)
    }

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 10)], spacing: 10) {
            ForEach(clients) { client in
                Button {
                    press(client)
                } label: {
                    VStack(spacing: 7) {
                        Logo(address: client.logo.isEmpty ? nil : person.workspace.bioLogo(client), name: client.name, size: 46)
                        Words(client.name).font(.small).lineLimit(1)
                        if let note = note(client) { Text(note).font(.small).foregroundStyle(Look.faint).lineLimit(1) }
                    }
                    .frame(maxWidth: .infinity).padding(10).background(Look.inset, in: .rect(cornerRadius: 16))
                    .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(picked == client.id ? Look.cream : Look.line, lineWidth: picked == client.id ? 2 : 1) }
                }
                .buttonStyle(.press).accessibilityAddTraits(picked == client.id ? .isSelected : [])
            }
        }
    }
}

/// A few colours to choose from. An empty one is no colour.
struct Swatches: View {
    var title: String
    var all: [(colour: String, name: String)]
    @Binding var chosen: String

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            Text(title).font(.small).foregroundStyle(Look.quiet)
            FlowRow {
                ForEach(all.indices.filter { one in all.firstIndex { $0.colour == all[one].colour } == one }, id: \.self) { one in
                    let colour = all[one].colour, isChosen = chosen == colour
                    Button {
                        withAnimation(.snappy) { chosen = colour }
                    } label: {
                        HStack(spacing: 7) {
                            Circle().fill(colour.isEmpty ? .clear : Color(bio: colour)).frame(width: 18, height: 18).overlay {
                                Circle().strokeBorder(.white.opacity(0.4));
                                if colour.isEmpty { Image(systemName: "line.diagonal").font(.system(size: 9)).foregroundStyle(Look.quiet) }
                            }
                            Text(all[one].name).font(.note)
                        }
                        .padding(.leading, 8).padding(.trailing, 13).frame(height: 38).background(isChosen ? Look.cream.opacity(0.16) : Look.inset, in: .capsule).overlay {
                            Capsule().strokeBorder(isChosen ? Look.cream : Look.line)
                        }
                    }
                    .buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
                }
            }
        }
    }
}
