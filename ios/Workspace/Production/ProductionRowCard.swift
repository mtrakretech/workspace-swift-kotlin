import SwiftUI
import WorkspaceCore

/// One video of a client's month: who worked on it, its day and note, and the four steps joined by a line.
struct ProductionRowCard: View {
    var editor: RowEditor
    var canFill: Bool
    /// Shown around the row that was just jumped to.
    var isMarked = false
    @State private var isPicking = false
    @State private var isAsking = false
    @State private var needsName = false
    @State private var shakes = 0
    @State private var opened: Int?
    @FocusState private var isNaming: Bool
    @Environment(\.accessibilityReduceMotion) private var isCalm

    private var row: ProductionRow { editor.row }
    private var draft: RowDraft { editor.draft }
    private var canEdit: Bool { canFill && row.canEdit && !row.archived }
    private var isBlank: Bool { !VideoStep.allCases.contains(where: draft.has) }
    private var tone: Tone? { draft.cancelled ? .cancelled : draft.posted ? .posted : nil }
    private var number: String { "\(row.extra ? "Extra video" : "Row") \(row.position < 10 ? "0" : "")\(row.position)" }

    /// A posted card is green in all its parts and a cancelled one red.
    private struct Tone {
        var accent: Color, text: Color, strong: Color, back: Color, wash: Color
        static let posted = Tone(accent: Color(hex: 0x22C55E), text: Color(hex: 0x86EFAC), strong: Color(hex: 0xDCFCE7), back: Color(hex: 0x102418), wash: Color(hex: 0x1B5E3A))
        static let cancelled = Tone(accent: Color(hex: 0xE62C3D), text: Color(hex: 0xFCA5A5), strong: Color(hex: 0xFFE4E6), back: Color(hex: 0x2A1216), wash: Color(hex: 0x7A1F2B))
    }

    var body: some View {
        let credits = isBlank ? [] : credits, canCancel = canEdit && (draft.has(.named) || draft.cancelled)
        VStack(alignment: .leading, spacing: 20) {
            if !credits.isEmpty || canCancel || row.extra {
                OverSteps {
                    HStack(spacing: 12) {
                        if !credits.isEmpty { people(credits) }
                        if row.extra {
                            Text("Extra").font(.small).foregroundStyle(tone?.text ?? Color(hex: 0xF9D77A)).padding(.horizontal, 10).frame(minHeight: 28)
                                .background((tone?.accent ?? Color(hex: 0xF5C45A)).opacity(0.16), in: .capsule)
                                .overlay { Capsule().strokeBorder((tone?.accent ?? Color(hex: 0xF5C45A)).opacity(0.4)) }.fixedSize().accessibilityHidden(true)
                        }
                        Spacer(minLength: 0)
                        if canCancel { cancelButton }
                    }
                }
            }
            OverSteps {
                dayButton
                note
            }
            .enteringPart(0)
            steps
            if editor.failed || row.archived || opened != nil { footer }
        }
        .padding(16).frame(maxWidth: .infinity, alignment: .leading)
        .background {
            ZStack {
                Color(hex: 0x18181B)
                wash(.posted, draft.posted && !draft.cancelled)
                wash(.cancelled, draft.cancelled)
            }
            .clipShape(.rect(cornerRadius: 16))
        }
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(tone?.accent.opacity(0.25) ?? .white.opacity(0.08)) }
        .overlay {
            if isMarked {
                RoundedRectangle(cornerRadius: 20).inset(by: -4).stroke(Color(hex: 0xADADAD), lineWidth: 2).shadow(color: Color(hex: 0x60A5FA), radius: 6).transition(.opacity)
                    .allowsHitTesting(false)
            }
        }
        .opacity(row.archived ? 0.58 : 1)
        .animation(.smooth(duration: 0.35), value: draft).animation(.snappy(duration: 0.3), value: opened).animation(.smooth(duration: 0.5), value: isMarked)
        .sensoryFeedback(trigger: draft) { old, new in
            if new.cancelled != old.cancelled { return new.cancelled ? .warning : .selection }
            if new.posted != old.posted { return new.posted ? .success : .selection }
            return new.editing != old.editing || new.day != old.day ? .impact(weight: .medium) : nil
        }
        .sensoryFeedback(.error, trigger: shakes)
        .accessibilityElement(children: .contain).accessibilityLabel(number)
        .appSheet(isPresented: $isPicking) {
            ProductionDaySheet("Recording day", day: draft.day) {
                editor.change { $0.day = nil }
            } choose: { day in
                editor.change { $0.day = day }
            }
        }
        .confirmationDialog("Cancel this video?", isPresented: $isAsking, titleVisibility: .visible) {
            Button("Cancel the video", role: .destructive) { editor.change { $0.cancelled = true } }
            Button("Keep it", role: .cancel) {}
        } message: {
            Text(draft.recordingName)
        }
    }

    private func wash(_ tone: Tone, _ isOn: Bool) -> some View {
        LinearGradient(
            stops: [.init(color: tone.wash.opacity(0.3), location: 0), .init(color: tone.wash.opacity(0), location: 0.62)], startPoint: .topLeading, endPoint: .bottomTrailing
        )
        .opacity(isOn ? 1 : 0)
    }

    // MARK: Who

    private struct CreditLine {
        var name: String, avatar: String?, steps: String
    }

    /// The website says "XAM" for the name and the day alike. A row from before there was a history has only its last editor.
    private var credits: [CreditLine] {
        let known = row.people.map { one in
            var steps: [String] = []
            for step in one.steps.map({ $0 == "Date" ? "XAM" : $0 }) where !steps.contains(step) { steps.append(step) }
            return CreditLine(name: one.name, avatar: one.avatar, steps: steps.joined(separator: " · "))
        }
        return known.isEmpty ? row.editorName.map { [CreditLine(name: $0, avatar: nil, steps: "Last saved")] } ?? [] : known
    }

    private func people(_ credits: [CreditLine]) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 6) {
                ForEach(Array(credits.enumerated()), id: \.offset) { place, one in
                    let isOpen = opened == place
                    Button {
                        opened = isOpen ? nil : place
                    } label: {
                        HStack(spacing: 8) {
                            Portrait(address: one.avatar, name: one.name, size: 38, ring: .clear)
                            if isOpen {
                                VStack(alignment: .leading, spacing: 1) {
                                    Words(one.name).font(.viola(12, .semibold, .caption1)).foregroundStyle(tone?.text ?? Color(hex: 0xE4E4E7))
                                    Text(one.steps).font(.viola(11, .regular, .caption2)).foregroundStyle(tone?.text ?? Color(hex: 0xAAA5B0))
                                }
                                .lineLimit(1).fixedSize().transition(.opacity)
                            }
                        }
                        .padding(6).padding(.trailing, isOpen ? 8 : 0).frame(height: 50).background(tone?.back ?? .white.opacity(0.03), in: .capsule)
                        .overlay { Capsule().strokeBorder(tone?.accent.opacity(0.4) ?? .white.opacity(0.08)) }.contentShape(.capsule)
                    }
                    .buttonStyle(.press).accessibilityLabel("\(one.name): \(one.steps)").accessibilityHint(isOpen ? "Hides when it was saved" : "Shows when it was saved")
                    .entering(after: 0)
                }
            }
        }
        .scrollIndicators(.hidden).scrollBounceBehavior(.basedOnSize, axes: .horizontal)
    }

    private var cancelButton: some View {
        Button {
            if draft.cancelled { editor.change { $0.cancelled = false } } else { isAsking = true }
        } label: {
            LineIcon(kind: .cross, size: 18).foregroundStyle(tone?.text ?? Color(hex: 0xB8B8BD)).frame(width: 50, height: 50).background(
                tone?.back ?? .white.opacity(0.04), in: .circle
            )
            .overlay { Circle().strokeBorder(tone?.accent.opacity(0.4) ?? .white.opacity(0.19)) }.contentShape(.circle)
        }
        .buttonStyle(.press).accessibilityLabel(draft.cancelled ? "Uncancel video" : "Cancel video")
    }

    // MARK: Day and note

    private var back: Color { tone?.back ?? Color(hex: isBlank ? 0x303030 : 0x1C1C20) }
    private var line: Color { tone?.accent.opacity(0.4) ?? .white.opacity(isBlank ? 0.19 : 0.15) }
    private var ink: Color { tone?.strong ?? (isBlank ? Look.quiet : Color(hex: 0xF4F4F5)) }

    private var dayButton: some View {
        Button {
            named { isPicking = true }
        } label: {
            ZStack {
                if let day = draft.day {
                    Text("\(day.day < 10 ? "0" : "")\(day.day)/\(day.month < 10 ? "0" : "")\(day.month)").font(.viola(12, .medium, .caption1)).monospacedDigit().lineLimit(1)
                        .minimumScaleFactor(0.6).padding(.horizontal, 5).contentTransition(.numericText())
                } else {
                    LineIcon(kind: .calendar)
                }
            }
            .foregroundStyle(ink).frame(width: 50, height: 50).background(back, in: .circle).overlay { Circle().strokeBorder(line) }.contentShape(.circle)
        }
        .buttonStyle(.press).disabled(!canEdit).accessibilityLabel("Recording day").accessibilityValue(draft.day.map { Clock.day($0.start) } ?? "None")
    }

    private var note: some View {
        let isWrong = needsName && !draft.has(.named), shape = RoundedRectangle(cornerRadius: 25)
        return Group {
            if canEdit {
                TextField(
                    "Note",
                    text: Binding {
                        draft.recordingName
                    } set: { typed in
                        editor.change { $0.recordingName = String(typed.prefix(255)) }
                        // The server takes no day without a name.
                        needsName = !draft.canSave
                    }, prompt: Text("Add Note").foregroundStyle(tone?.text.opacity(0.8) ?? Color(hex: isWrong ? 0xFFD4D8 : 0x8E8E8E))
                )
                .focused($isNaming).submitLabel(.done).sided(like: draft.recordingName)
            } else {
                Paragraph(draft.has(.named) ? draft.recordingName : "No name yet").lineLimit(3)
            }
        }
        .font(.text).foregroundStyle(isWrong ? Color(hex: 0xFFD4D8) : ink).padding(.horizontal, 20).padding(.vertical, 6).frame(maxWidth: .infinity, minHeight: 50)
        .background {
            shape.fill(back)
            shape.fill(LinearGradient(colors: [Color(hex: 0x4B1822), Color(hex: 0x321219)], startPoint: .topLeading, endPoint: .bottomTrailing)).opacity(isWrong ? 1 : 0)
        }
        .overlay { shape.strokeBorder(isWrong ? VideoStep.named.color : isNaming ? Look.cream : line, lineWidth: isWrong ? 1.5 : 1) }
        .contentShape(shape).onTapGesture { isNaming = canEdit }
        .keyframeAnimator(initialValue: 0.0, trigger: isCalm ? 0 : shakes) { content, x in
            content.offset(x: x)
        } keyframes: { _ in
            for x in [-6.0, 6, -4, 0] { LinearKeyframe(x, duration: 0.0875) }
        }
        .animation(.easeInOut(duration: 0.18), value: isWrong)
    }

    /// Every step after the first needs the video to have a name, as the server does.
    private func named(_ then: () -> Void) {
        needsName = !draft.has(.named)
        guard needsName else { return then() }
        shakes += 1
        isNaming = true
        AccessibilityNotification.Announcement("Give the video a name first.").post()
    }

    // MARK: Steps

    private var steps: some View {
        HStack(alignment: .top, spacing: OverSteps.gap) {
            ForEach(VideoStep.allCases, id: \.self) { step in
                let isOn = draft.has(step), isStopped = step == .posted && draft.cancelled
                Button {
                    press(step)
                } label: {
                    VStack(spacing: 8) {
                        icon(step).foregroundStyle(tone?.strong ?? (isOn ? .white : Look.quiet)).frame(width: OverSteps.side, height: OverSteps.side)
                            // The colour lies on the glass, which would make it paler. The glass gives the edge and the press.
                            .background(isOn ? tone?.accent ?? step.color : tone?.back ?? Color(hex: 0x303030), in: .circle)
                            .overlay {
                                Circle().strokeBorder(isOn ? .clear : tone?.accent ?? .white.opacity(0.19))
                                Circle().strokeBorder(
                                    LinearGradient(colors: [.white.opacity(0.45), .clear, .white.opacity(0.18)], startPoint: .topLeading, endPoint: .bottomTrailing)
                                )
                                .opacity(isOn ? 1 : 0)
                            }
                            .glassEffect(.clear.interactive(canEdit), in: .circle)
                            .modifier(Pop(isOn: isOn, isFinished: tone != nil, place: step.rawValue, ring: step == .posted ? tone?.accent ?? .clear : nil))
                        Text(isStopped ? "Canceled" : step.title).font(.viola(12, .regular, .caption1)).foregroundStyle(tone?.text ?? (isOn ? step.wordColor : Look.quiet))
                            .lineLimit(1)
                            .minimumScaleFactor(0.7).contentTransition(.opacity)
                    }
                    .frame(maxWidth: .infinity)
                    .background(alignment: .top) {
                        if step != .posted { StepLine(light: isOn && tone == nil ? step.color : nil, done: tone?.accent.opacity(0.4), place: step.rawValue) }
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain).allowsHitTesting(canEdit).accessibilityLabel(isStopped ? "Canceled" : step.title).accessibilityValue(isOn ? "Done" : "Not done")
                .entering(after: Double(step.rawValue) * 0.065, for: 0.32, rise: 12, scale: 0.97)
                // A line runs under the circle after it.
                .zIndex(Double(step.rawValue))
            }
        }
    }

    @ViewBuilder private func icon(_ step: VideoStep) -> some View {
        switch step {
        case .named: ViolaLogo().fill().frame(width: 20, height: 20 / ViolaLogo.ratio)
        case .registered: LineIcon(kind: .calendar)
        case .edited: LineIcon(kind: .pencil)
        case .posted: LineIcon(kind: draft.cancelled ? .cross : .check).id(draft.cancelled).transition(.scale(scale: 0.6).combined(with: .opacity))
        }
    }

    private func press(_ step: VideoStep) {
        switch step {
        case .named: isNaming = true
        case .registered: named { isPicking = true }
        case .edited, .posted: named { editor.change { $0.toggle(step) } }
        }
    }

    private var footer: some View {
        VStack(alignment: .leading, spacing: 4) {
            if editor.failed { Button(editor.state, systemImage: "arrow.clockwise") { editor.save() }.font(.strong).foregroundStyle(Look.late).frame(minHeight: 44) }
            if row.archived { Text("Outside the plan") }
            if opened != nil {
                Text("\(number) · \(editor.state)")
                if let saved = ErbilTime.moment(row.savedAt) { Text("Last saved by \(row.editorName ?? "somebody who left"), \(Clock.shortDay(saved)) \(Clock.time(saved))") }
            }
        }
        .font(.small).foregroundStyle(tone?.text ?? Look.quiet).frame(maxWidth: .infinity, alignment: .leading).transition(.opacity)
    }
}

/// What stands over the steps begins at the first circle and ends at the last one. Of two, the first is itself a circle
/// and the second begins over the second circle.
private struct OverSteps: Layout {
    static let side: CGFloat = 50, gap: CGFloat = 8

    private func places(_ width: CGFloat, _ count: Int) -> [(x: CGFloat, width: CGFloat)] {
        let column = (width + Self.gap) / 4, edge = max(0, (column - Self.gap - Self.side) / 2)
        return count == 1 ? [(edge, width - edge * 2)] : [(edge, Self.side), (edge + column, width - edge * 2 - column)]
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width.flatMap { $0.isFinite ? $0 : nil } ?? 320
        return CGSize(width: width, height: zip(subviews, places(width, subviews.count)).map { $0.sizeThatFits(.init(width: max(0, $1.width), height: nil)).height }.max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, place) in zip(subviews, places(bounds.width, subviews.count)) {
            view.place(at: CGPoint(x: bounds.minX + place.x, y: bounds.midY), anchor: .leading, proposal: .init(width: max(0, place.width), height: nil))
        }
    }
}

/// The line to the next step. While a video is on its way, a light in the colour of the done step runs along it; when the
/// video is finished it fills from left to right.
private struct StepLine: View {
    var light: Color?
    var done: Color?
    var place: Int
    @Environment(\.accessibilityReduceMotion) private var isCalm

    var body: some View {
        GeometryReader { space in
            // From the edge of this circle to the edge of the one in the next column.
            let start = (space.size.width + OverSteps.side) / 2 - 2
            ZStack {
                Capsule().fill(.white.opacity(0.14)).opacity(done == nil ? 1 : 0)
                if let light { if isCalm { Capsule().fill(light) } else { RunningLight(color: light).transition(.opacity) } }
                Capsule().fill(done ?? .clear).scaleEffect(x: done == nil ? 0 : 1, anchor: .leading)
                    .animation(isCalm ? nil : .easeOut(duration: 0.28).delay(done == nil ? 0 : Double(place) * 0.09), value: done == nil)
            }
            .frame(width: max(0, space.size.width + OverSteps.gap - OverSteps.side + 4), height: 5).offset(x: start, y: (OverSteps.side - 5) / 2)
        }
        .accessibilityHidden(true)
    }
}

/// Drawn by the system's own animator, so a page full of them costs the app nothing.
private struct RunningLight: UIViewRepresentable {
    var color: Color

    final class Strip: UIView {
        private let light = CAGradientLayer()
        var color = UIColor.clear { didSet { light.colors = [color.withAlphaComponent(0).cgColor, color.cgColor, color.withAlphaComponent(0).cgColor] } }

        override init(frame: CGRect) {
            super.init(frame: frame)
            (light.startPoint, light.endPoint, light.locations) = (CGPoint(x: 0, y: 0.5), CGPoint(x: 1, y: 0.5), [0, 0.48, 0.65])
            (layer.cornerRadius, layer.masksToBounds, isUserInteractionEnabled) = (2.5, true, false)
            layer.addSublayer(light)
        }
        required init?(coder: NSCoder) { nil }

        override func layoutSubviews() {
            super.layoutSubviews()
            run()
        }
        override func didMoveToWindow() {
            super.didMoveToWindow()
            run()
        }

        private func run() {
            light.removeAllAnimations()
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            light.frame = CGRect(x: 0, y: 0, width: bounds.width * 2, height: bounds.height)
            light.transform = CATransform3DMakeTranslation(-bounds.width * 2, 0, 0)
            CATransaction.commit()
            guard window != nil, bounds.width > 0 else { return }
            let run = CABasicAnimation(keyPath: "transform.translation.x")
            (run.fromValue, run.toValue, run.duration, run.repeatCount, run.isRemovedOnCompletion) = (-bounds.width * 2, bounds.width * 2, 1.8, .infinity, false)
            // All of them run together.
            run.timeOffset = CACurrentMediaTime().truncatingRemainder(dividingBy: 1.8)
            light.add(run, forKey: "run")
        }
    }

    func makeUIView(context: Context) -> Strip { Strip() }
    func updateUIView(_ strip: Strip, context: Context) { strip.color = UIColor(color) }
}

/// A circle jumps when its step changes. When the video is finished they jump one after the other, and the last one sends out a ring.
private struct Pop: ViewModifier {
    var isOn: Bool
    var isFinished: Bool
    var place: Int
    var ring: Color?
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        content
            .keyframeAnimator(initialValue: 1.0, trigger: isCalm ? 0 : (isOn ? 1 : 0) + (isFinished ? 2 : 0)) { view, size in
                view.scaleEffect(size)
            } keyframes: { _ in
                LinearKeyframe(1.0, duration: 0.01 + (isFinished ? Double(place) * 0.09 : 0))
                CubicKeyframe(0.88, duration: 0.08)
                SpringKeyframe(1.12, duration: 0.16, spring: .snappy)
                SpringKeyframe(1.0, duration: 0.3, spring: .bouncy)
            }
            .background {
                if let ring {
                    Circle().stroke(ring, lineWidth: 2)
                        .keyframeAnimator(initialValue: 1.0, trigger: isCalm ? false : isFinished) { view, left in
                            view.scaleEffect(1 + (1 - left) * 0.8).opacity(left < 1 ? left * 0.8 : 0)
                        } keyframes: { _ in
                            LinearKeyframe(1.0, duration: 0.35)
                            CubicKeyframe(0.0, duration: 0.6)
                            MoveKeyframe(1.0)
                        }
                }
            }
    }
}
