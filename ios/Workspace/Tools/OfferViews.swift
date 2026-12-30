import SwiftUI

/// What Viola does, in its own colours. The words are fixed in the website too.
struct ServicesView: View {
    private struct Service: Identifiable {
        var title: String
        /// Without one it is the ring.
        var icon: String?
        var color: Color
        var items: [String]
        var id: String { title }
    }
    private static let all = [
        Service(
            title: "Brand Identity", icon: "touchid", color: Color(hex: 0xBD6282),
            items: ["Brand Identity Development", "Logo Design & Visual Identity Systems", "Brand Guidelines & Creative Direction"]),
        Service(
            title: "Media Production", icon: "video", color: Color(hex: 0xCB6848),
            items: ["Content Production", "Professional Videography & Photography", "Video Production & Post-Production"]),
        Service(
            title: "Design & Visuals", icon: "paintpalette", color: Color(hex: 0x5968BB),
            items: ["Graphic Design & Marketing Visuals", "Motion Graphics & Animation", "3D Design, CGI & Visual Effects (VFX)"]),
        Service(
            title: "IT Technology", icon: "chevron.left.forwardslash.chevron.right", color: Color(hex: 0x438577),
            items: ["Website Design & Development", "Mobile Application Development", "UI/UX Design & Digital Product Interfaces"]),
        Service(title: "Business Systems", icon: "storefront", color: Color(hex: 0x9A732F), items: ["POS & Cashier Systems", "Digital Menu Systems For Restaurants & Cafes"]),
        Service(
            title: "Social Marketing", icon: "megaphone", color: Color(hex: 0x9565B0),
            items: ["Social Media & Campaign Management", "Digital Advertising & Ads Management", "Account Promotion & Sponsoring"]),
        Service(
            title: "Professional Printing", icon: "printer", color: Color(hex: 0x377EAA),
            items: ["Business Cards & Stationery", "Brochures, Flyers & Posters", "Packaging, Labels & Custom Print Solutions"]),
        Service(
            title: "Wedding Events", color: Color(hex: 0xBA6273),
            items: ["Wedding Photography & Videography", "Engagement & Graduation Coverage", "Highlight Reels & Visual Storytelling"])
    ]
    @State private var opened: String?
    @Environment(\.accessibilityReduceMotion) private var isCalm
    private static let curve = Animation.timingCurve(0.16, 1, 0.3, 1, duration: 0.7)

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                VStack(spacing: 10) {
                    ForEach(Array(Self.all.enumerated()), id: \.element.id) { index, one in
                        let isOpen = opened == one.id
                        Button {
                            withAnimation(isCalm ? nil : Self.curve) { opened = isOpen ? nil : one.id }
                        } label: {
                            card(one, isOpen)
                        }
                        .buttonStyle(.press).accessibilityValue(isOpen ? "Open" : "Closed").zIndex(isOpen ? 1 : 0).arriving(index).id(one.id)
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 640).frame(maxWidth: .infinity)
            }
            // The last ones would open behind the bar.
            .onChange(of: opened) { if let opened { withAnimation(isCalm ? nil : Self.curve) { reader.scrollTo(opened) } } }
        }
        .sensoryFeedback(.selection, trigger: opened)
        .navigationTitle("Viola Services").navigationBarTitleDisplayMode(.inline)
    }

    private func card(_ one: Service, _ isOpen: Bool) -> some View {
        let shape = RoundedRectangle(cornerRadius: 22)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 14) {
                Group { if let icon = one.icon { Image(systemName: icon).font(.system(size: 20, weight: .medium)) } else { WeddingRing().frame(width: 25, height: 25) } }
                    .foregroundStyle(isOpen ? .white : one.color).frame(width: 46, height: 46)
                    .background(isOpen ? .white.opacity(0.16) : one.color.opacity(0.16), in: .rect(cornerRadius: 14))
                Text(one.title).font(.viola(isOpen ? 22 : 17, .semibold, .headline)).multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: "chevron.down").font(.system(size: 14, weight: .bold)).rotationEffect(.degrees(isOpen ? 180 : 0)).opacity(0.6)
            }
            if isOpen {
                VStack(spacing: 0) { ForEach(Array(one.items.enumerated()), id: \.element) { Offering(text: $1, place: $0) } }
                    .padding(.top, 14).transition(.opacity)
            }
        }
        .foregroundStyle(.white).padding(16).frame(maxWidth: .infinity, alignment: .leading)
        .background {
            // Its colour rises from the bottom, as the pressed bar does on the website.
            ZStack {
                LinearGradient(colors: [one.color.opacity(0.18), one.color.opacity(0.04)], startPoint: .top, endPoint: .bottom)
                LinearGradient(colors: [one.color, one.color.mix(with: .black, by: 0.32)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    .scaleEffect(y: isOpen ? 1 : 0, anchor: .bottom)
            }
        }
        .clipShape(shape)
        .overlay { shape.strokeBorder(one.color.opacity(isOpen ? 1 : 0.25)) }
        .overlay { if !isCalm { Flash(color: one.color, isOpen: isOpen) } }
        .contentShape(shape)
    }
}

/// One thing of a service, on its own line. It comes a moment after the one above it.
private struct Offering: View {
    var text: String
    var place: Int
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        HStack(spacing: 16) {
            Text(text).font(.viola(16, .medium)).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: "arrow.up.right").font(.system(size: 13, weight: .semibold)).opacity(0.5).accessibilityHidden(true)
        }
        .padding(.vertical, 15)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.2)).frame(height: 1).scaleEffect(x: isHere ? 1 : 0, anchor: .leading) }
        .opacity(isHere ? 1 : 0).offset(y: isHere || isCalm ? 0 : 12)
        .onAppear { withAnimation(isCalm ? nil : .easeOut(duration: 0.35).delay(0.12 + Double(place) * 0.07)) { isHere = true } }
    }
}

/// The ring of light that leaves a service when it opens. It is always there, so it grows together with the card.
private struct Flash: View {
    var color: Color
    var isOpen: Bool
    @State private var count = 0

    var body: some View {
        RoundedRectangle(cornerRadius: 22).stroke(color, lineWidth: 1.5).shadow(color: color.opacity(0.6), radius: 12)
            .keyframeAnimator(initialValue: 1.0, trigger: count) { ring, part in
                ring.scaleEffect(0.94 + 0.18 * part).opacity(0.6 * (1 - part))
            } keyframes: { _ in
                MoveKeyframe(0)
                CubicKeyframe(1, duration: 0.5)
            }
            .allowsHitTesting(false).accessibilityHidden(true)
            .onChange(of: isOpen) { if isOpen { count += 1 } }
    }
}

/// The website's own ring with a stone, which Apple's symbols do not have.
private struct WeddingRing: View {
    var body: some View { Drawing().stroke(style: StrokeStyle(lineWidth: 1.9, lineCap: .round, lineJoin: .round)) }

    private nonisolated struct Drawing: Shape {
        func path(in place: CGRect) -> Path {
            var path = Path()
            path.addLines([(9, 3), (15, 3), (17, 6), (12, 11), (7, 6)].map { CGPoint(x: $0.0, y: $0.1) })
            path.closeSubpath()
            path.move(to: CGPoint(x: 8, y: 10))
            path.addArc(center: CGPoint(x: 12, y: 15.745), radius: 7, startAngle: .degrees(235.2), endAngle: .degrees(-55.2), clockwise: true)
            return path.applying(CGAffineTransform(scaleX: place.width / 24, y: place.height / 24))
        }
    }
}

/// The three plans as on the website: under each other on a phone, beside each other where there is room.
struct PackagesView: View {
    private struct Plan: Identifiable {
        var name: String
        var items: [String]
        var isMain = false
        var id: String { name }
    }
    private static let shared = ["Product & interior\nStyling direction", "Monthly content planning\nand captions", "Moodboard & seasonal theme", "Targeted Ads Management"]
    private static let plans = [
        Plan(name: "STANDARD", items: ["4 Posts\n(Realistic Photo/Graphic)", "2 Reels", "Social Media Grid"] + shared),
        Plan(name: "PLUS", items: ["6 Posts\n(Realistic Photo/Graphic)", "3 Videos\n(Reel/Motion Visual/3D CGI)", "Social Media Grid\nand Story Design"] + shared, isMain: true),
        Plan(
            name: "PREMIUM",
            items: ["Unlimited Posts\n(Realistic Photo/Graphic)", "Unlimited Videos\n(Reel/Motion Visual/3D CGI)", "Social Media Grid\nand Story Design"] + shared)
    ]
    private static let line = Color(hex: 0x34383E)
    private static let words = Color(hex: 0xF3F1E9)
    @State private var isWide = false

    var body: some View {
        ScrollView {
            VStack(spacing: isWide ? 44 : 32) {
                title
                if isWide {
                    Grid(horizontalSpacing: 24, verticalSpacing: 18) {
                        GridRow { ForEach(Self.plans, content: name) }
                        GridRow { ForEach(Self.plans, content: deliverables) }
                        GridRow {
                            Color.clear.gridCellColumns(2).gridCellUnsizedAxes(.vertical)
                            tailored
                        }
                    }
                } else {
                    ForEach(Array(Self.plans.enumerated()), id: \.element.id) { index, plan in
                        VStack(spacing: 16) {
                            name(plan)
                            deliverables(plan)
                        }
                        .arriving(index + 1)
                    }
                    tailored.padding(.top, -8)
                }
            }
            .frame(maxWidth: isWide ? 980 : 360).padding(.horizontal, 20).padding(.vertical, 12).frame(maxWidth: .infinity)
        }

        .onGeometryChange(for: Bool.self) {
            $0.size.width > 650
        } action: {
            isWide = $0
        }
        // The page has its title in the frame at its top, so the bar does not say it again.
        .navigationTitle("Viola Packages").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .principal) { Color.clear.frame(width: 1, height: 1).accessibilityHidden(true) } }
    }

    private var title: some View {
        Text("INVESTMENT & PACKAGES").font(.viola(isWide ? 26 : 16, .medium, .title2)).foregroundStyle(Self.words).multilineTextAlignment(.center)
            .padding(.leading, 68).padding(.trailing, 12).frame(maxWidth: .infinity, minHeight: 64)
            .background(Color(hex: 0x141819), in: .capsule).overlay { Capsule().strokeBorder(Self.line, lineWidth: 2) }
            .overlay(alignment: .leading) {
                ViolaLogo().fill(.black).frame(width: 31, height: 31).frame(width: 64, height: 64).background(Look.cream, in: .circle).accessibilityHidden(true)
            }
            .accessibilityAddTraits(.isHeader).arriving(0)
    }

    private func name(_ plan: Plan) -> some View {
        Text(plan.name).font(.viola(24, .bold, .title2)).tracking(-0.6).foregroundStyle(plan.isMain ? Color(hex: 0x211B0F) : Self.words)
            .frame(maxWidth: .infinity, minHeight: 60)
            .background { if plan.isMain { Capsule().fill(Look.cream) } }
            .overlay { if !plan.isMain { Capsule().strokeBorder(Self.line, lineWidth: 2) } }
            .accessibilityAddTraits(.isHeader)
    }

    private func deliverables(_ plan: Plan) -> some View {
        let shape = RoundedRectangle(cornerRadius: 38)
        return VStack(alignment: .leading, spacing: 18) {
            Text("Deliverables:").font(.viola(12, .regular, .caption1)).foregroundStyle(Color(hex: 0xA5A8B2)).padding(.bottom, 4)
            ForEach(plan.items, id: \.self) { item in
                line(item).font(.viola(15, .regular)).tracking(-0.3).lineSpacing(3).foregroundStyle(Self.words).fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(22).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background {
            shape.fill(Color(hex: 0x131315))
            shape.fill(
                LinearGradient(
                    colors: [.white.opacity(0.03), .white.opacity(0.125), .white.opacity(0.03)], startPoint: UnitPoint(x: 1, y: 0.63), endPoint: UnitPoint(x: 0, y: 0.37)))
        }
        .overlay { shape.strokeBorder(Self.line, lineWidth: 2) }
        .overlay { shape.inset(by: 2).strokeBorder(Self.rim) }
    }

    /// Light on two corners of the edge, as the website's glass has it.
    private static let rim = AngularGradient(
        stops: [(0.44, 0), (0, 0.05), (0, 0.4), (0.44, 0.5), (0, 0.6), (0, 0.95), (0.44, 1)].map { .init(color: .white.opacity($0.0), location: $0.1) }, center: .center,
        angle: .degrees(-165))

    private func line(_ item: String) -> Text {
        guard item.hasPrefix("Unlimited") else { return Text(item) }
        return Text("\(Text("Unlimited").font(.viola(15, .bold)))\(String(item.dropFirst(9)))")
    }

    private var tailored: some View {
        Text("Tailored Plans\nAvailable Upon\nRequest").font(.viola(17, .light, .body)).lineSpacing(2).foregroundStyle(Color(hex: 0xA5A8B2))
            .multilineTextAlignment(.center).frame(maxWidth: .infinity)
    }
}
