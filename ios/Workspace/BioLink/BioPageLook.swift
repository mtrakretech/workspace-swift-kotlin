import SwiftUI
import WorkspaceCore

/// A bio page as visitors see it, drawn by the app from the same document.
struct BioPageLook: View {
    enum Screen: String, CaseIterable, Identifiable { case phone = "Phone", computer = "Computer"; var id: String { rawValue } }
    var page: BioPage
    var screen = Screen.phone
    /// The height of the visitor's screen.
    var height: CGFloat = 780
    @State private var showsWeek = false
    private var fonts: BioFonts { .shared }
    private var isPhone: Bool { screen == .phone }
    private var isSheet: Bool { page[.cardStyle] == "sheet" }

    var body: some View {
        Group {
            if isPhone { card.frame(minHeight: height, alignment: .top).background(colour(.panel)) } else { desk }
        }
        .environment(\.layoutDirection, page.language.readsFromRight ? .rightToLeft : .leftToRight)
        .foregroundStyle(colour(.text))
    }

    private func colour(_ colour: BioLook.Colour) -> Color { Color(bio: page[colour]) }

    // MARK: Around the card

    private var desk: some View {
        card.frame(minHeight: isSheet ? 0 : min(790, height - 68), alignment: .top)
            .background(colour(.panel), in: .rect(cornerRadius: CGFloat(page[.radius])))
            .clipShape(.rect(cornerRadius: CGFloat(page[.radius])))
            .overlay { if !isSheet { RoundedRectangle(cornerRadius: CGFloat(page[.radius])).strokeBorder(colour(.cardBorder)) } }
            .shadow(color: .black.opacity(Double(page[.shadow]) * (isSheet ? 0.0036 : 0.0024)), radius: isSheet ? 16 : 42, y: isSheet ? 24 : 28)
            .frame(width: CGFloat(page[.width])).padding(.vertical, page[.madeBy] ? 68 : 40).frame(width: 1180).frame(minHeight: height)
            .overlay(alignment: .bottom) { credit(on: page[.page]) }
            .background { backdrop }.clipped()
    }

    private var backdrop: some View {
        ZStack {
            colour(.page)
            if page[.glow] {
                RadialGradient(colors: [colour(.glow1), .clear], center: UnitPoint(x: 0.17, y: 0.12), startRadius: 0, endRadius: 520)
                RadialGradient(colors: [colour(.glow2), .clear], center: UnitPoint(x: 0.86, y: 0.83), startRadius: 0, endRadius: 500)
            }
            if page[.deco] {
                rings(460, 32).position(x: 1110, y: -15)
                rings(310, 26).frame(maxHeight: .infinity, alignment: .bottom).offset(x: -595, y: 180)
            }
        }
    }

    private func rings(_ side: CGFloat, _ step: CGFloat) -> some View {
        ZStack { ForEach(0 ..< 3) { ring in Circle().strokeBorder(.white.opacity(ring == 0 ? 0.5 : 0.13)).frame(width: side + CGFloat(ring) * step * 2) } }.frame(
            width: side, height: side)
    }

    @ViewBuilder private func credit(on surface: String) -> some View {
        if page[.madeBy] {
            HStack(spacing: 4) {
                Text("Developed by"); Text("Viola Agency").bold()
            }.font(fonts.font("sans", 13, 400)).foregroundStyle(Color(bio: BioLook.readable(page[.text], on: surface, 4.5)))
                .frame(minHeight: 44).padding(.bottom, 12).environment(\.layoutDirection, .leftToRight)
        }
    }

    // MARK: The card

    private var card: some View {
        VStack(spacing: 0) {
            top
            heading
            linksHeading
            links
            Spacer(minLength: 0)
            footer
            if isPhone { credit(on: page[.panel]).padding(.top, 14) }
        }
        .padding(.horizontal, isPhone ? isSheet ? 14 : 20 : isSheet ? 28 : 34).padding(.top, isPhone ? isSheet ? 14 : 21 : 28).padding(.bottom, isPhone && page[.madeBy] ? 0 : 28)
    }

    private func words(_ text: String, _ style: BioPage.Text, _ size: CGFloat, _ weight: Int, spacing: CGFloat = 0, line: CGFloat = 1.3) -> some View {
        let own = page[style], size = own.size > 0 ? CGFloat(own.size) : size, line = own.line > 0 ? CGFloat(own.line) : line
        return Text(text).font(fonts.font(own.font, size, own.weight > 0 ? own.weight : weight)).tracking(size * (own.spacing != 0 ? CGFloat(own.spacing) : spacing)).lineSpacing(
            max(0, (line - 1.2) * size)
        ).textCase(own.isUpper ? .uppercase : nil)
    }

    private var top: some View {
        HStack {
            switch page[.brandStyle] {
            case "name":
                if page[.brand] || page[.brandTag] {
                    HStack(spacing: 10) {
                        if page[.brand] {
                            Text(first(page[.brandName].ifEmpty(page.title))).font(fonts.font("serif", 20, 700)).foregroundStyle(colour(.iconText)).frame(width: 36, height: 36)
                                .background(colour(.accentSoft), in: .rect(cornerRadius: 12))
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            if page[.brand] { words(page[.brandName].ifEmpty(page.title), .brand, 12, 700, spacing: 0.1).lineLimit(1) }
                            if page[.brandTag], !page[.brandTag as BioPage.Copy].isEmpty {
                                words(page[.brandTag as BioPage.Copy], .brandTag, 8, 400, spacing: 0.17).foregroundStyle(colour(.muted))
                            }
                        }
                    }
                }
            case let style:
                if page[.brand] {
                    Group {
                        if style == "viola" {
                            ViolaMark().foregroundStyle(colour(.topButtonText)).frame(width: 22, height: 22)
                        } else {
                            BioPicture(place: page.photo, side: 40) { Text(first(page.title)).font(fonts.font("sans", 16, 700)).foregroundStyle(colour(.topButtonText)) }
                        }
                    }
                    .frame(width: 40, height: 40).background(colour(.topButton)).clipShape(.rect(cornerRadius: isSheet ? 14 : 20))
                }
            }
            Spacer(minLength: 0)
            if page[.shareButton] {
                Image(systemName: "square.and.arrow.up").font(.system(size: 15, weight: .medium)).foregroundStyle(colour(.topButtonText)).frame(width: 40, height: 40).background(
                    colour(.topButton), in: .rect(cornerRadius: isSheet ? 14 : 20)
                )
                .overlay { if !isSheet { Circle().strokeBorder(colour(.line)) } }
            }
        }
        .frame(height: isSheet ? 40 : 43)
    }

    private var heading: some View {
        VStack(spacing: 0) {
            if page[.avatar] { photo.padding(.bottom, isSheet ? 15 : 19) }
            if page[.kicker], !page[.kicker as BioPage.Copy].isEmpty {
                HStack(spacing: 7) {
                    Circle().fill(colour(.accent)).frame(width: 6, height: 6); words(page[.kicker as BioPage.Copy], .kicker, 9, 700, spacing: 0.2)
                }.foregroundStyle(colour(.accent)).padding(.bottom, 9)
            }
            if page[.title] { words(page.title, .title, isSheet ? 24 : isPhone ? 31 : 35, 600, spacing: isSheet ? 0 : -0.02, line: 1.15) }
            if page[.bio], !page.words.isEmpty {
                words(page.words, .bio, 14, 400, line: 1.6).foregroundStyle(colour(isSheet ? .text : .muted)).frame(maxWidth: 390).padding(.top, isSheet ? 8 : 11)
            }
            openNow
            if !small.isEmpty {
                FlowRow(spacing: 6, line: 6) {
                    ForEach(small) { link in LinkIcon(name: link.icon, tint: colour(.iconText), side: link.icon.contains("/") ? 32 : 26).frame(width: 44, height: 44) }
                }.fixedSize().padding(.top, 14)
            }
        }
        .multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.top, isSheet ? isPhone ? 50 : 36 : 34).padding(.bottom, isSheet ? 37 : 30)
    }

    private var photo: some View {
        let side = CGFloat(page[.avatarSize]), hasRing = page[.avatarRing], isWhole = page[.avatarFit] == "contain",
            shape = RoundedRectangle(cornerRadius: page[.avatarShape] == "circle" ? side / 2 : page[.avatarShape] == "rounded" ? side * 0.22 : 0)
        return BioPicture(place: page.photo, side: side, fills: !isWhole) {
            Text(first(page.title)).font(fonts.font("serif", 38, 600)).foregroundStyle(colour(.text).opacity(hasRing ? 0.6 : 1)).frame(width: side, height: side).background(
                colour(.avatarBg))
        }
        .frame(width: hasRing && isWhole && !page.photo.isEmpty ? side * 0.76 : side, height: hasRing && isWhole && !page.photo.isEmpty ? side * 0.76 : side).frame(
            width: side, height: side
        )
        .background(hasRing ? colour(.avatarBg) : .clear).clipShape(shape)
        .overlay { if hasRing { shape.strokeBorder(colour(.cardBorder)); shape.inset(by: -6).stroke(colour(.line).opacity(0.8)) } }
    }

    @ViewBuilder private var openNow: some View {
        if let week = page.hours {
            TimelineView(.everyMinute) { time in
                if let now = BioHours.now(week, page.specialDays, time.date, page.language) {
                    VStack(spacing: 4) {
                        HStack(spacing: 8) {
                            Circle().fill(Color(hex: now.isOpen ? 0x23A55A : 0xD8574A)).frame(width: 8, height: 8)
                            Text(now.words)
                            if page[.hoursWeek] { Image(systemName: "chevron.down").font(.system(size: 10, weight: .semibold)).rotationEffect(.degrees(showsWeek ? 180 : 0)) }
                        }
                        .font(fonts.font("sans", 13, 400)).frame(minHeight: 30).contentShape(.rect).onTapGesture {
                            if page[.hoursWeek] { withAnimation(.snappy) { showsWeek.toggle() } }
                        }
                        if showsWeek, page[.hoursWeek] {
                            let days = BioHours.week(week, page.specialDays, from: time.date, page.language)
                            VStack(spacing: 14) {
                                ForEach(days.indices, id: \.self) { one in
                                    HStack(alignment: .firstTextBaseline) {
                                        VStack(alignment: .leading) {
                                            Text(days[one].day); if !days[one].name.isEmpty { Text(days[one].name).font(fonts.font("sans", 12, 400)) }
                                        }
                                        Spacer()
                                        Text(days[one].time).monospacedDigit()
                                    }
                                    .font(fonts.font("sans", 14, one == 0 ? 700 : 400))
                                }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 13).frame(maxWidth: 300).background(colour(.button), in: .rect(cornerRadius: 18))
                        }
                    }
                }
            }
            .padding(.top, 8)
        }
    }

    private var small: [BioLink] { page.shownLinks.filter(\.isSmall) }
    private var large: [BioLink] { page.shownLinks.filter { !$0.isSmall } }

    @ViewBuilder private var linksHeading: some View {
        if page[.linksHeading], !page[.sectionTitle].isEmpty || page[.linkCount] {
            HStack {
                words(page[.sectionTitle], .sectionTitle, 18, 600)
                Spacer()
                if page[.linkCount] {
                    words("\(large.count < 10 ? "0" : "")\(large.count) \(page[.linkCountSuffix])", .linkCount, 9, 400, spacing: 0.14).foregroundStyle(colour(.muted))
                }
            }
            .padding(.horizontal, 2).padding(.bottom, 12)
        }
    }

    @ViewBuilder private var links: some View {
        let gap = CGFloat(page[.linkGap])
        if page.shownLinks.isEmpty {
            if page[.emptyLinks], !page[.emptyLinks as BioPage.Copy].isEmpty {
                words(page[.emptyLinks as BioPage.Copy], .emptyLinks, 11, 400, line: 1.6).foregroundStyle(colour(.muted)).multilineTextAlignment(.center).padding(.vertical, 26)
                    .padding(.horizontal, 12).frame(maxWidth: .infinity)
                    .overlay { RoundedRectangle(cornerRadius: CGFloat(page[.linkRadius])).strokeBorder(colour(.line), style: StrokeStyle(dash: [4])) }
            }
        } else if page[.linkLayout] == "grid" {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: gap), GridItem(.flexible(), spacing: gap)], spacing: gap) { ForEach(large) { tile($0) } }
        } else {
            VStack(spacing: gap) { ForEach(large) { row($0) } }
        }
    }

    private func icon(_ link: BioLink) -> some View {
        let side = CGFloat(page[.iconSize]), hasTile = page[.iconTile], isPicture = link.icon.contains("/")
        return LinkIcon(name: link.icon, tint: colour(.iconText), side: side * (isPicture ? hasTile ? 0.72 : 1 : hasTile ? 0.52 : 0.62)).frame(width: side, height: side)
            .background(hasTile ? colour(.iconBg) : .clear).clipShape(.rect(cornerRadius: min(13, CGFloat(page[.linkRadius]) * 0.8)))
    }

    @ViewBuilder private func action(_ side: CGFloat) -> some View {
        switch page[.linkAction] {
        case "arrow":
            Image(systemName: "arrow.up.right").font(.system(size: side * 0.4, weight: .medium)).foregroundStyle(colour(.iconText)).frame(width: side, height: side).background(
                colour(.accentSoft), in: .circle
            ).flipsForRightToLeftLayoutDirection(true)
        case "menu":
            Image(systemName: "ellipsis").font(.system(size: 15, weight: .bold)).rotationEffect(.degrees(90)).foregroundStyle(colour(.text).opacity(0.55)).frame(
                width: side, height: side)
        default: EmptyView()
        }
    }

    private func surface(_ content: some View) -> some View {
        let shape = RoundedRectangle(cornerRadius: CGFloat(page[.linkRadius]))
        return content.background(colour(.button), in: shape).overlay { if page[.linkBorder] { shape.strokeBorder(colour(.line)) } }
    }

    private func row(_ link: BioLink) -> some View {
        let layout = page[.linkLayout], isClassic = layout == "classic", side = CGFloat(page[.iconSize])
        return surface(
            HStack(spacing: isClassic ? 12 : 8) {
                if layout != "text" { icon(link) }
                VStack(alignment: isClassic ? .leading : .center, spacing: 3) {
                    words(link.title, .linkTitle, isClassic ? isPhone ? 13 : 14 : 16, isClassic ? 600 : 500, spacing: isClassic ? 0 : -0.012).lineLimit(isClassic ? 1 : 2)
                    if !link.words.isEmpty { words(link.words, .linkSubtitle, isPhone ? 10 : 11, 400).foregroundStyle(colour(.muted)).lineLimit(1) }
                }
                .multilineTextAlignment(isClassic ? .leading : .center).frame(maxWidth: .infinity, alignment: isClassic ? .leading : .center)
                if layout == "center" { Color.clear.frame(width: side, height: 1) } else if isClassic { Color.clear.frame(width: 34, height: 1) }
            }
            .padding(.horizontal, layout == "text" ? 52 : isClassic ? 12 : 8).padding(.vertical, 8).frame(minHeight: CGFloat(page[.linkHeight]))
        )
        .overlay(alignment: .trailing) { action(34).padding(.trailing, page[.linkAction] == "menu" ? 7 : 12) }
    }

    private func tile(_ link: BioLink) -> some View {
        surface(
            VStack(spacing: 8) {
                icon(link)
                VStack(spacing: 3) {
                    words(link.title, .linkTitle, 16, 500, spacing: -0.012).lineLimit(2)
                    if !link.words.isEmpty { words(link.words, .linkSubtitle, 11, 400).foregroundStyle(colour(.muted)).lineLimit(1) }
                }
                .multilineTextAlignment(.center)
            }
            .padding(.vertical, 18).padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: CGFloat(page[.linkHeight]), maxHeight: .infinity)
        )
        .overlay(alignment: .topTrailing) { action(26).padding(8) }
    }

    @ViewBuilder private var footer: some View {
        let last = page[.bottomLine].trimmingCharacters(in: .whitespacesAndNewlines), text = page[.footerText]
        if !last.isEmpty || (page[.footer] && (page[.footerRule] || !text.isEmpty || page[.footerBrand])) {
            VStack(spacing: 11) {
                if !last.isEmpty { Text(last).font(fonts.font("sans", 14, 400)).lineSpacing(5).foregroundStyle(colour(.text)) }
                if page[.footer] {
                    if page[.footerRule] { colour(.line).frame(width: 34, height: 1) }
                    if !text.isEmpty { words(text, .footer, 8, 400, spacing: 0.2) }
                    if page[.footerBrand] {
                        words(page[.footerBrand as BioPage.Copy].ifEmpty(page.title), .footerBrand, 12, 400, spacing: 0.08).foregroundStyle(colour(.text).opacity(0.7))
                    }
                }
            }
            .multilineTextAlignment(.center).foregroundStyle(colour(.muted)).padding(.top, 27)
        }
    }

    private func first(_ text: String) -> String { text.trimmingCharacters(in: .whitespaces).first.map { String($0).uppercased() } ?? "" }
}

/// The agency's mark in the corner of a page.
struct ViolaMark: View {
    private static let back = ShapeReader.path("M81 48l51 32 51-32v47l-51 33-51-33z"), front = ShapeReader.path("M35 64l46 31v25l51 34 51-34V95l46-31v76l-97 64-97-64z")
    var body: some View {
        Canvas { canvas, size in
            canvas.scaleBy(x: size.width / 208, y: size.height / 208)
            canvas.translateBy(x: -28, y: -22)
            canvas.fill(Self.front, with: .foreground)
            canvas.opacity = 0.62
            canvas.fill(Self.back, with: .foreground)
        }
    }
}

/// The page drawn small, whole and still: for the editor and for choosing a look.
struct SmallBioPage: View {
    var page: BioPage
    var screen = BioPageLook.Screen.phone
    var width: CGFloat
    var most: CGFloat = .infinity

    private var full: CGFloat { screen == .phone ? 390 : 1180 }
    var body: some View {
        let scale = width / full
        SmallerLayout(scale: scale, most: most) { BioPageLook(page: page, screen: screen).frame(width: full).scaleEffect(scale, anchor: .topLeading) }.clipped()
    }

    /// Takes the room of the page after it is made smaller.
    private struct SmallerLayout: Layout {
        var scale: CGFloat, most: CGFloat
        func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
            let size = subviews.first?.sizeThatFits(.unspecified) ?? .zero
            return CGSize(width: size.width * scale, height: min(most, size.height * scale))
        }
        func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
            subviews.first?.place(at: bounds.origin, anchor: .topLeading, proposal: .unspecified)
        }
    }
}
