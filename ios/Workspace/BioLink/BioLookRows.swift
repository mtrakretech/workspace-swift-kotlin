import CoreText
import SwiftUI
import UniformTypeIdentifiers
import WorkspaceCore

/// The colours, shapes and fonts of a page.
struct BioLookRows: View {
    var editor: BioEditor
    @Environment(SignedIn.self) private var person
    @State private var client: BioClient?
    @State private var isColours = false
    @State private var isFonts = false

    var body: some View {
        Section {
            ScrollView(.horizontal) {
                HStack(spacing: 12) {
                    ForEach(BioLook.styles) { style in
                        let isChosen = editor.page.has(style)
                        Button {
                            withAnimation(.smooth) { editor.page.take(style) }
                        } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                SmallBioPage(page: wearing(style), width: 128, most: 190).frame(height: 190, alignment: .top).clipShape(.rect(cornerRadius: 18)).overlay {
                                    RoundedRectangle(cornerRadius: 18).strokeBorder(isChosen ? Look.cream : Look.line, lineWidth: isChosen ? 2.5 : 1)
                                }
                                Text(style.title).font(.strong)
                                Text(style.words).font(.small).foregroundStyle(Look.quiet).lineLimit(3, reservesSpace: true).multilineTextAlignment(.leading)
                            }
                            .frame(width: 128)
                        }
                        .buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
                    }
                }
                .padding(16)
            }
            .scrollIndicators(.hidden).listRowInsets(EdgeInsets())
        } header: {
            Text("Page style")
        } footer: {
            Text("A starting point. Your links, photo and texts stay as they are.")
        }

        Section {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 10)], spacing: 10) { ForEach((client?.themes ?? []) + BioLook.themes) { theme($0) } }.listRowInsets(
                EdgeInsets(top: 14, leading: 14, bottom: 14, trailing: 14))
        } header: {
            Text("Colours")
        } footer: {
            Text(client.map { "The first two come from \($0.name)'s own colours." } ?? "Sets every colour at once. You can still change each one below.")
        }
        .task { client = (try? await person.workspace.bioClients())?.first { $0.colors != nil && $0.owns(title: editor.page.title, clientId: editor.page.clientId) } }

        Section("Links") {
            choice("Layout", .linkLayout)
            choice("Right side of each link", .linkAction)
            ForEach([BioPage.Size.linkHeight, .linkGap, .linkRadius, .iconSize], id: \.self) { slider($0) }
            toggle(.iconTile)
            toggle(.linkBorder)
        }
        Section("Photo") {
            choice("Shape", .avatarShape)
            choice("Fit", .avatarFit)
            slider(.avatarSize)
            toggle(.avatarRing)
        }
        Section {
            choice("Card", .cardStyle)
            choice("Top corner", .brandStyle)
            ForEach([BioPage.Size.width, .radius, .shadow], id: \.self) { slider($0) }
            toggle(.glow)
            toggle(.deco)
        } header: {
            Text("Page")
        } footer: {
            Text("The width, corners, shadow and background show on computers. On phones the page fills the screen.")
        }

        Section {
            DisclosureGroup("Every colour", isExpanded: $isColours) {
                ForEach(BioLook.groups, id: \.title) { group in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(group.title).font(.strong); Text(group.words).font(.small).foregroundStyle(Look.quiet)
                    }.padding(.top, 8)
                    ForEach(group.colours) { colour in ColourRow(title: colour.title, colour: editor.bind(\.[colour])) }
                }
            }
        }
        Section {
            DisclosureGroup("Fonts and text sizes", isExpanded: $isFonts) {
                OwnFontRows(editor: editor)
                ForEach(BioPage.Text.allCases) { TextStyleRow(text: $0, editor: editor) }
            }
        }
    }

    private func wearing(_ style: BioLook.Style) -> BioPage {
        var page = editor.page
        page.take(style)
        return page
    }

    private func theme(_ theme: BioLook.Theme) -> some View {
        let isChosen = editor.page.wears(theme)
        func colour(_ colour: BioLook.Colour) -> Color { Color(bio: theme.colours[colour] ?? colour.usual) }
        return Button {
            withAnimation(.smooth) { editor.page.wear(theme) }
        } label: {
            VStack(spacing: 6) {
                VStack(spacing: 5) {
                    Circle().fill(colour(.accent)).frame(width: 15, height: 15)
                    ForEach(0 ..< 2, id: \.self) { _ in Capsule().fill(colour(.button)).frame(height: 11).overlay { Capsule().fill(colour(.text)).frame(width: 24, height: 3) } }
                }
                .padding(9).background(colour(.panel), in: .rect(cornerRadius: 10)).padding(.horizontal, 13).padding(.top, 11).frame(maxWidth: .infinity).background(colour(.page))
                .clipShape(.rect(cornerRadius: 14))
                .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(isChosen ? Look.cream : Look.line, lineWidth: isChosen ? 2.5 : 1) }
                Text(theme.title).font(.small).lineLimit(1)
            }
        }
        .buttonStyle(.press).accessibilityAddTraits(isChosen ? .isSelected : [])
    }

    private func choice(_ title: String, _ choice: BioPage.Choice) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            Text(title).font(.note).foregroundStyle(Look.quiet)
            Picker(title, selection: editor.bind(\.[choice])) { ForEach(choice.options, id: \.value) { Text($0.title).tag($0.value) } }.pickerStyle(.segmented)
        }
    }

    private func slider(_ size: BioPage.Size) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(size.name).font(.note).foregroundStyle(Look.quiet); Spacer(); Text("\(editor.page[size])\(size == .shadow ? "%" : "")").font(.note).monospacedDigit()
            }
            Slider(
                value: Binding {
                    Double(editor.page[size])
                } set: {
                    editor.page[size] = Int($0.rounded())
                }, in: Double(size.range.lowerBound) ... Double(size.range.upperBound)
            ) { Text(size.name) }.tint(Look.cream)
        }
    }

    private func toggle(_ one: BioPage.Switch) -> some View { Toggle(one.name, isOn: editor.bind(\.[one])).tint(Look.gold) }
}

/// A colour with the phone's own colour picker.
struct ColourRow: View {
    var title: String
    @Binding var colour: String

    var body: some View {
        ColorPicker(
            selection: Binding {
                CGColor.bio(colour)
            } set: {
                colour = $0.bioHex ?? colour
            }, supportsOpacity: false
        ) {
            HStack {
                Text(title); Spacer(); Text(colour.uppercased()).font(.small).monospaced().foregroundStyle(Look.faint)
            }
        }
    }
}

extension CGColor {
    static func bio(_ hex: String) -> CGColor { (UIColor(bio: hex) ?? .gray).cgColor }
    var bioHex: String? {
        guard let plain = converted(to: CGColorSpace(name: CGColorSpace.sRGB)!, intent: .defaultIntent, options: nil), let parts = plain.components, parts.count >= 3 else {
            return nil
        }
        return "#" + parts.prefix(3).map { String(format: "%02x", Int((min(1, max(0, $0)) * 255).rounded())) }.joined()
    }
}

private struct TextStyleRow: View {
    var text: BioPage.Text
    var editor: BioEditor
    @State private var isOpen = false

    var body: some View {
        let style = editor.page[text]
        DisclosureGroup(isExpanded: $isOpen) {
            Picker("Font", selection: bind(\.font)) {
                ForEach(BioPage.builtInFonts, id: \.id) { Text($0.title).tag($0.id) }
                ForEach(editor.page.fonts) { Text($0.family).tag($0.family) }
            }
            Picker("Weight", selection: bind(\.weight)) {
                Text("As the page").tag(0); ForEach(Array(stride(from: 100, through: 900, by: 100)), id: \.self) { Text("\($0)").tag($0) }
            }
            amount("Size", bind(\.size), 0 ... 90, step: 1) { $0 == 0 ? "As the page" : $0 < 6 ? "6" : $0.plain }
            amount("Letter spacing", bind(\.spacing), -0.2 ... 1, step: 0.01) { $0 == 0 ? "As the page" : $0.formatted(.number.precision(.fractionLength(2))) }
            amount("Line height", bind(\.line), 0 ... 3, step: 0.05) { $0 == 0 ? "As the page" : $0.formatted(.number.precision(.fractionLength(2))) }
            Toggle("Capital letters", isOn: bind(\.isUpper)).tint(Look.gold)
        } label: {
            HStack {
                Text(text.name); Spacer(); Text(BioPage.builtInFonts.first { $0.id == style.font }?.title ?? style.font).font(.note).foregroundStyle(Look.quiet).lineLimit(1)
            }
        }
    }

    private func bind<Value>(_ path: WritableKeyPath<BioPage.TextStyle, Value>) -> Binding<Value> {
        Binding {
            editor.page[text][keyPath: path]
        } set: {
            editor.page[text][keyPath: path] = $0
        }
    }

    private func amount(_ title: String, _ value: Binding<Double>, _ range: ClosedRange<Double>, step: Double, _ words: @escaping (Double) -> String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).font(.note).foregroundStyle(Look.quiet); Spacer(); Text(words(value.wrappedValue)).font(.note).monospacedDigit()
            }
            Slider(value: value, in: range, step: step) { Text(title) }.tint(Look.cream)
        }
    }
}

/// Fonts that somebody added for this page.
private struct OwnFontRows: View {
    var editor: BioEditor
    @Environment(SignedIn.self) private var person
    @State private var isChoosing = false
    @State private var isBusy = false
    @State private var problem: String?

    var body: some View {
        ForEach(editor.page.fonts) { font in
            HStack {
                Image(systemName: "textformat"); Text(font.family); Spacer();
                Button("Remove \(font.family)", systemImage: "xmark.circle.fill") { withAnimation { editor.page.remove(font) } }.labelStyle(.iconOnly).buttonStyle(.plain)
                    .foregroundStyle(Look.quiet)
            }
        }
        Button {
            isChoosing = true
        } label: {
            HStack {
                Label("Add a font file", systemImage: "plus"); if isBusy { Spacer(); ProgressView() }
            }
        }.disabled(isBusy)
            .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.font, UTType(filenameExtension: "woff2") ?? .data, UTType(filenameExtension: "woff") ?? .data]) {
                read($0)
            }
        if let problem { Text(problem).font(.note).foregroundStyle(Look.late) }
    }

    private func read(_ result: Result<URL, any Error>) {
        guard case .success(let place) = result else { return }
        let isOpen = place.startAccessingSecurityScopedResource()
        defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
        guard let data = try? Data(contentsOf: place) else { return }
        // Only letters, digits and spaces may stand in a font's name on the page.
        let known =
            (CTFontManagerCreateFontDescriptorFromData(data as CFData).flatMap { CTFontDescriptorCopyAttribute($0, kCTFontFamilyNameAttribute) as? String })
            ?? place.deletingPathExtension().lastPathComponent
        let name = String(known.filter { $0.isASCII && ($0.isLetter || $0.isNumber || " _-".contains($0)) }.prefix(60)).trimmingCharacters(in: .whitespaces)
        (isBusy, problem) = (true, nil)
        Task {
            do {
                let made = try await person.workspace.addBioFont(data, named: place.lastPathComponent)
                editor.page.fonts.append(BioPage.OwnFont(family: name.ifEmpty("Custom Font"), file: made.file, format: made.format))
            } catch { problem = error.localizedDescription }
            isBusy = false
        }
    }
}
