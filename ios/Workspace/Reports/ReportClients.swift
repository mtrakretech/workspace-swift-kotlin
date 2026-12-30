import SwiftUI
import WorkspaceCore

/// The five clients with the most planned work. The first three stand on steps.
struct Podium: View {
    var top: [ReportPage.TopClient]
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        Panel(padding: 14) {
            Text("Top clients").font(.title).accessibilityAddTraits(.isHeader)
            Text("Ranked by total designs, reels and stories").font(.small).foregroundStyle(Color(hex: 0xA5A8B2)).padding(.top, 5)
            HStack(alignment: .bottom, spacing: 8) {
                ForEach([(1, 96.0, 0.08), (0, 120.0, 0.2), (2, 80.0, 0.32)].filter { $0.0 < top.count }, id: \.0) { place, height, delay in
                    step(top[place], place + 1, height, delay)
                }
            }
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
            .padding(.top, 22).arrives($isIn)
            if top.count > 3 {
                VStack(spacing: 12) {
                    ForEach(Array(top.enumerated().dropFirst(3)), id: \.element.id) { place, one in
                        HStack(spacing: 12) {
                            Text("\(place + 1)").font(.strong).foregroundStyle(Look.quiet).frame(width: 16)
                            Logo(address: one.logo, name: one.name, size: 34)
                            Words(one.name).font(.note).lineLimit(1)
                            Spacer(minLength: 0)
                            figures(one).frame(width: 118)
                        }
                        .accessibilityElement(children: .ignore).accessibilityLabel(words(one, place + 1))
                    }
                }
                .padding(.top, 16)
            }
        }
    }

    private func words(_ one: ReportPage.TopClient, _ place: Int) -> String {
        "Place \(place), \(one.name), \(one.designs) designs, \(one.reels) reels, \(one.stories) stories"
    }

    private func figures(_ one: ReportPage.TopClient) -> some View {
        HStack(alignment: .top, spacing: 3) {
            ForEach([("Designs", one.designs), ("Reels", one.reels), ("Stories", one.stories)], id: \.0) { name, count in
                VStack(spacing: 3) {
                    Text(name).font(.viola(9.5, .regular, .caption2)).foregroundStyle(Color(hex: 0xA5A8B2)).lineLimit(1).minimumScaleFactor(0.7)
                    CountUp(value: count, alignment: .center).font(.viola(14, .semibold, .footnote)).foregroundStyle(Color(hex: 0xF3F1E9))
                }
                .frame(maxWidth: .infinity)
            }
        }
    }

    private func step(_ one: ReportPage.TopClient, _ place: Int, _ height: CGFloat, _ delay: Double) -> some View {
        let isFirst = place == 1, isThere = isIn || isCalm, shape = UnevenRoundedRectangle(topLeadingRadius: 16, topTrailingRadius: 16)
        let cream = Color(hex: 0xEFE7BC), colors = isFirst ? [Color(hex: 0xF3ECC3), Color(hex: 0xBDB17C)] : [cream.opacity(0.125), cream.opacity(0.03)]
        return VStack(spacing: 0) {
            Logo(address: one.logo, name: one.name, size: 46)
            Text(one.name.sided).font(.viola(12, .semibold, .caption1)).lineLimit(2).multilineTextAlignment(.center).padding(.top, 10)
            figures(one).padding(.top, 8).padding(.bottom, 12)
            shape.fill(LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom))
                .overlay { shape.stroke(LinearGradient(colors: [.white.opacity(isFirst ? 0.5 : 0.14), .clear], startPoint: .top, endPoint: .center), lineWidth: 0.75) }
                .scaleEffect(y: isThere ? 1 : 0.12, anchor: .bottom).opacity(isThere ? 1 : 0)
                .animation(isThere ? Arrival.rise(0.7).delay(delay) : nil, value: isThere)
                .overlay {
                    Text("\(place)").font(.viola(22, .bold, .title3)).foregroundStyle(isFirst ? Color(hex: 0x202217) : cream)
                        .opacity(isThere ? 1 : 0).offset(y: isThere ? 0 : 5).animation(isThere ? .easeOut(duration: 0.3).delay(0.65) : nil, value: isThere)
                }
                .frame(height: height)
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore).accessibilityLabel(words(one, place))
    }
}

/// How far every client's package is, as a ring around the logo.
struct Packages: View {
    var all: [ReportPage.Package]
    var days: String
    @Environment(\.horizontalSizeClass) private var width
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let across = all.count == 1 || size.isAccessibilitySize ? 1 : width == .regular ? 4 : 2
        Panel(padding: 14) {
            Text("Clients data").font(.title).accessibilityAddTraits(.isHeader)
            Text("\(days) · Scheduled work and saved reels").font(.small).foregroundStyle(Color(hex: 0xA5A8B2)).padding(.top, 5)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: across), spacing: 12) {
                ForEach(Array(all.enumerated()), id: \.element.id) { place, one in PackageCard(one: one, delay: Double(place % 5) * 0.07) }
            }
            .padding(.top, 16)
        }
    }
}

private struct PackageCard: View {
    var one: ReportPage.Package
    var delay: Double
    @State private var isIn = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        let part = Double(min(100, max(0, one.progress))) / 100, isOnWay = one.hasPackage && part > 0 && part < 1, shown = isIn || isCalm ? part : 0
        let red = Color(hex: 0xEF4444)
        VStack(spacing: 0) {
            ZStack {
                Circle().stroke(Color(hex: 0x30363D), lineWidth: 4)
                // A round end would leave a dot where nothing is planned.
                Circle().trim(from: 0, to: shown).stroke(Color(hex: part < 1 ? 0xFF5268 : 0x20D997), style: StrokeStyle(lineWidth: 4, lineCap: .round))
                    .rotationEffect(.degrees(-90)).opacity(part > 0 ? 1 : 0)
                    .animation(isIn ? Arrival.rise(1.6).delay(delay) : nil, value: isIn).animation(Arrival.rise(0.9), value: part)
                Logo(address: one.logo, name: one.name, size: 46)
            }
            .frame(width: 70, height: 70).padding(5).arrives($isIn, isOnce: true)
            Text(one.name.sided).font(.viola(13, .semibold, .footnote)).lineLimit(2).multilineTextAlignment(.center).padding(.top, 10)
            HStack(spacing: 0) {
                if one.hasPackage, !one.isCovered { CountUp(value: one.progress, delay: delay) }
                Text(!one.hasPackage ? "No package set" : one.isCovered ? "Package covered" : "% of the way")
            }
            .font(.viola(11, .regular, .caption1)).foregroundStyle(Color(hex: 0xA5A8B2)).padding(.top, 6).padding(.bottom, 10)
            Spacer(minLength: 0)
            HStack(alignment: .top, spacing: 4) {
                ForEach([("Designs", one.designs), ("Reels", one.reels), ("Stories", one.stories)], id: \.0) { name, count in
                    VStack(spacing: 4) {
                        Text(name).foregroundStyle(Color(hex: 0xA5A8B2)).lineLimit(1).minimumScaleFactor(0.7)
                        HStack(spacing: 0) {
                            CountUp(value: count.scheduled, delay: delay, alignment: .trailing)
                            Text(" / \(count.quota)").monospacedDigit()
                        }
                        .foregroundStyle(Color(hex: 0xF3F1E9)).lineLimit(1).minimumScaleFactor(0.7)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .font(.viola(11, .regular, .caption2))
        }
        .padding(.vertical, 16).padding(.horizontal, 10).frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(one.isCovered ? Color(hex: 0x14201B) : isOnWay ? red.opacity(0.025 + (1 - part) * 0.13) : Color(hex: 0x151618), in: .rect(cornerRadius: 18))
        .overlay {
            RoundedRectangle(cornerRadius: 18).strokeBorder(one.isCovered ? Color(hex: 0x2B4A3B) : isOnWay ? red.opacity(0.12 + (1 - part) * 0.23) : Color(hex: 0x292C30))
        }
        .cardArrives()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            "\(one.name), "
                + (one.hasPackage
                    ? "\(one.progress) percent of the package, \(one.designs.scheduled) of \(one.designs.quota) designs, \(one.reels.scheduled) of \(one.reels.quota) reels, \(one.stories.scheduled) of \(one.stories.quota) stories"
                    : "no package set"))
    }
}
