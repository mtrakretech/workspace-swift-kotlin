import SwiftUI
import WorkspaceCore

/// What everybody says about working with Viola, and your own word, which you can change or take back.
struct FeedbackView: View {
    @Environment(SignedIn.self) private var person
    @State private var isWriting = false

    var body: some View {
        Loaded(areas: ["updates"], keeps: true) {
            try await person.workspace.feedback()
        } content: { wall, remote in
            let average = wall.items.isEmpty ? 0 : Double(wall.items.map(\.rating).reduce(0, +)) / Double(wall.items.count)
            Panel(padding: 22) {
                VStack(spacing: 10) {
                    Text(average, format: .number.precision(.fractionLength(1))).font(.viola(46, .semibold, .largeTitle)).foregroundStyle(Look.cream)
                    Stars(rating: average, size: 20)
                    Text(wall.items.count == 1 ? "1 opinion" : "\(wall.items.count) opinions").font(.note).foregroundStyle(Look.quiet)
                    MainButton(title: wall.hasSubmitted ? "Edit your rating" : "Share your rating", icon: "star") { isWriting = true }.padding(.top, 8)
                }
                .frame(maxWidth: .infinity)
            }
            if wall.items.isEmpty { Quiet(icon: "star", title: "Nobody wrote yet", words: "Be the first one.") }
            ForEach(Array(wall.items.enumerated()), id: \.offset) { index, one in
                Panel(padding: 16, radius: 18) {
                    HStack(spacing: 12) {
                        Portrait(address: one.authorImage, name: one.authorName, size: 42)
                        VStack(alignment: .leading, spacing: 4) {
                            Words(one.authorName).font(.strong); Stars(rating: one.rating, size: 12)
                        }
                        Spacer()
                        if let at = one.created { Text(Clock.shortDay(at)).font(.small).foregroundStyle(Look.faint) }
                    }
                    if !one.message.isEmpty { Paragraph(one.message).font(.text).foregroundStyle(Color(hex: 0xE4E4E7)).padding(.top, 12) }
                }
                .arriving(index)
            }
        }
        .beside { wall, remote in
            Color.clear.appSheet(isPresented: $isWriting, onDismiss: remote.refreshSoon) { FeedbackForm(own: wall.own, isNew: !wall.hasSubmitted) }
        }
        .navigationTitle("Feedback").navigationBarTitleDisplayMode(.inline)
        .task { await person.seen(.feedback) }
    }
}

struct Stars: View {
    var rating: Double
    var size: CGFloat
    init(rating: Double, size: CGFloat) { (self.rating, self.size) = (rating, size) }
    init(rating: Int, size: CGFloat) { self.init(rating: Double(rating), size: size) }

    var body: some View {
        HStack(spacing: size / 6) {
            ForEach(1 ... 5, id: \.self) { star in
                let part = rating - Double(star - 1)
                Image(systemName: part >= 0.75 ? "star.fill" : part >= 0.25 ? "star.leadinghalf.filled" : "star").foregroundStyle(part >= 0.25 ? Look.cream : Look.faint)
            }
        }.font(.system(size: size)).accessibilityElement().accessibilityLabel("\(rating.formatted(.number.precision(.fractionLength(0 ... 1)))) of 5 stars")
    }
}

private struct FeedbackForm: View {
    var own: FeedbackWall.Own?
    var isNew: Bool
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var rating = 5
    @State private var text = ""
    @State private var isPublic = true
    @State private var isBusy = false
    @State private var isAsking = false
    @State private var problem: String?

    var body: some View {
        FittedSheet {
            Text(isNew ? "Share your rating" : "Edit your rating").font(.heading)
            if let problem { Message(text: problem, isProblem: true) }
            VStack(spacing: 10) {
                HStack(spacing: 10) {
                    ForEach(1 ... 5, id: \.self) { star in
                        Button {
                            withAnimation(.snappy(duration: 0.3, extraBounce: 0.3)) { rating = star }
                        } label: {
                            Image(systemName: star <= rating ? "star.fill" : "star").font(.system(size: 34)).foregroundStyle(star <= rating ? Look.cream : Look.faint).scaleEffect(
                                star == rating ? 1.18 : 1
                            ).frame(width: 48, height: 48)
                        }
                        .buttonStyle(.plain).accessibilityLabel("\(star) stars").accessibilityAddTraits(star == rating ? .isSelected : [])
                    }
                }
                Text(["Poor", "Fair", "Good", "Great", "Excellent"][rating - 1]).font(.strong).foregroundStyle(Look.cream).contentTransition(.opacity)
            }
            .frame(maxWidth: .infinity).sensoryFeedback(.selection, trigger: rating)
            Field(label: "Your words") { TextField("What do you think?", text: $text, axis: .vertical).sided(like: text).lineLimit(3 ... 8).padding(.vertical, 14) }
            if isNew { Toggle("Everybody may read it", isOn: $isPublic).font(.text).tint(Look.done) }
            MainButton(title: "Send", icon: "paperplane", isBusy: isBusy) {
                Task { await work("Thank you!") { try await person.workspace.sendFeedback(rating, text.trimmingCharacters(in: .whitespacesAndNewlines), isPublic: isPublic) } }
            }.disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            if !isNew {
                Button("Take my feedback back", role: .destructive) { isAsking = true }.font(.strong).foregroundStyle(Look.late).frame(maxWidth: .infinity)
                    .confirmationDialog("Delete your feedback?", isPresented: $isAsking, titleVisibility: .visible) {
                        Button("Delete it", role: .destructive) { Task { await work("Your feedback is deleted.") { try await person.workspace.deleteFeedback() } } }
                    }
            }
        }
        .onAppear { if let own { (rating, text) = (min(5, max(1, own.rating)), own.message) } }
    }

    private func work(_ words: String, _ act: () async throws -> Void) async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            try await act()
            person.tell(words)
            dismiss()
        } catch { problem = error.localizedDescription }
    }
}
