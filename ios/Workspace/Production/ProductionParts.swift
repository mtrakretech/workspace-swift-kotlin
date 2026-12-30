import SwiftUI
import WorkspaceCore

/// The four steps as the website draws them, each with a colour of its own.
extension VideoStep {
    var color: Color {
        switch self {
        case .named: Color(hex: 0xE62C3D)
        case .registered: Color(hex: 0xA855F7)
        case .edited: Color(hex: 0x3B82F6)
        case .posted: Color(hex: 0x22C55E)
        }
    }

    /// The word under a finished step: all but the first are mixed with white.
    var wordColor: Color {
        switch self {
        case .named: color
        case .registered: Color(hex: 0xCFA2FB)
        case .edited: Color(hex: 0x93BAFA)
        case .posted: Color(hex: 0x85DFA6)
        }
    }

    var title: String {
        switch self {
        case .named: "Xam"
        case .registered: "Registered"
        case .edited: "Edited"
        case .posted: "Posted"
        }
    }
}

/// The website's own line icons.
struct LineIcon: View {
    enum Kind { case calendar, pencil, check, cross, camera }
    var kind: Kind
    var size: CGFloat = 20

    private static let camera = Outline("M4 6h10a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2ZM16 13l5.2 3.5a.5.5 0 0 0 .8-.4V7.9a.5.5 0 0 0-.8-.4L16 10.5")
    private static let calendar = Outline("M4 5h16v16H4zM8 3v4M16 3v4M4 10h16")
    private static let pencil = Outline("M16 3l5 5M4 20l4-1L21 6l-4-4L4 15z")
    private static let check = Outline("M5 12l4 4L19 6")
    private static let cross = Outline("M6 6l12 12M18 6L6 18")

    var body: some View {
        let outline =
            switch kind {
            case .calendar: Self.calendar
            case .pencil: Self.pencil
            case .check: Self.check
            case .cross: Self.cross
            case .camera: Self.camera
            }
        outline.path(in: CGRect(x: 0, y: 0, width: size, height: size)).stroke(style: StrokeStyle(lineWidth: 1.8 * size / 24, lineCap: .round, lineJoin: .round))
            .frame(width: size, height: size).accessibilityHidden(true)
    }
}

/// A client's whole logo in a place that is wider than it is high.
struct WideLogo: View {
    var address: String?
    var name: String
    var width: CGFloat
    var height: CGFloat
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack(alignment: .leading) {
            Color.clear
            if let picture {
                Image(uiImage: picture).resizable().scaledToFit()
            } else {
                Text(name.initials).font(.viola(height * 0.5, .semibold)).foregroundStyle(Look.cream).lineLimit(1).minimumScaleFactor(0.5)
            }
        }
        .frame(width: width, height: height).accessibilityHidden(true)
        .task(id: address) { picture = await Pictures.shared.picture(address, side: width * scale) }
    }
}

extension View {
    /// The website's entrance: a part rises a little and fades in, each a moment after the one before it.
    func entering(after delay: Double, for time: Double = 0.18, rise: CGFloat = 5, scale: CGFloat = 1) -> some View {
        modifier(Entrance(delay: delay, time: time, rise: rise, scale: scale))
    }
    /// The parts of a card, in their order.
    func enteringPart(_ place: Int) -> some View { entering(after: 0.16 + Double(min(place, 4)) * 0.065) }
}

private struct Entrance: ViewModifier {
    var delay: Double, time: Double, rise: CGFloat, scale: CGFloat
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        let isShown = isHere || isCalm
        content.opacity(isShown ? 1 : 0).offset(y: isShown ? 0 : rise).scaleEffect(isShown ? 1 : scale)
            .onAppear { withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: time).delay(delay)) { isHere = true } }
    }
}

/// Cards beside each other, all as high as the highest of their line.
struct CardLines<Item: Identifiable, Card: View>: View {
    var items: [Item]
    @ViewBuilder var card: (Item) -> Card
    @Environment(\.horizontalSizeClass) private var width

    var body: some View {
        let most = width == .regular ? 3 : 2
        LazyVStack(spacing: 10) {
            ForEach(Array(stride(from: 0, to: items.count, by: most)), id: \.self) { start in
                HStack(spacing: 10) {
                    ForEach(0 ..< most, id: \.self) { place in
                        if start + place < items.count { card(items[start + place]).id(items[start + place].id) } else { Color.clear.frame(maxWidth: .infinity, maxHeight: 0) }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// One day of a calendar in a sheet.
struct ProductionDaySheet: View {
    var title: String
    /// Only a day that may be taken away again has a word for it.
    var clear: (() -> Void)?
    var choose: (Day) -> Void
    @State private var day: Day
    @Environment(\.dismiss) private var dismiss

    init(_ title: String, day: Day?, clear: (() -> Void)? = nil, choose: @escaping (Day) -> Void) {
        (self.title, self.day, self.clear, self.choose) = (title, day ?? Day(at: .now), day == nil ? nil : clear, choose)
    }

    var body: some View {
        NavigationStack {
            DatePicker(
                title,
                selection: Binding {
                    day.start
                } set: {
                    day = Day(at: $0)
                }, displayedComponents: .date
            )
            .datePickerStyle(.graphical).tint(Look.cream).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar).padding(.horizontal)
            .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(clear == nil ? "Cancel" : "Remove the day", systemImage: clear == nil ? "xmark" : "trash", role: .cancel) {
                        clear?(); dismiss()
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Choose", systemImage: "checkmark", role: .confirm) {
                        choose(day); dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// Four small bars in the colours of the steps: named, day known, edited, posted.
struct Steps: View {
    var video: any Video

    var body: some View {
        HStack(spacing: 4) {
            ForEach(VideoStep.allCases, id: \.self) { step in Capsule().fill(video.has(step) ? step.color : .white.opacity(0.14)).frame(height: 4) }
        }
        .accessibilityElement().accessibilityLabel("\(VideoStep.allCases.count(where: video.has)) of 4 steps done")
    }
}
