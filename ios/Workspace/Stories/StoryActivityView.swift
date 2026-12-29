import SwiftUI
import WorkspaceCore

/// Who watched your story, what they wrote and how they voted.
struct StoryActivityView: View {
    var player: StoryPlayer
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var isSaving = false
    @State private var note: String?
    @State private var activity: StoryActivity?
    @State private var problem: String?
    @State private var isAsking = false

    var body: some View {
        let now = player.now
        NavigationStack {
            List {
                if let who = player.who, who.stories.count > 1 { thumbs(who).listRowBackground(Color.clear).listRowInsets(EdgeInsets()).listRowSeparator(.hidden) }
                Section {
                    HStack {
                        count("Views", activity?.viewers.count ?? now?.views, "eye")
                        count("Replies", activity?.replies.count ?? now?.replies, "bubble.left")
                        count("Likes", activity?.viewers.count { $0.emoji != nil }, "heart")
                    }
                }
                .listRowBackground(Look.raised)
                if let problem { Text(problem).font(.note).foregroundStyle(Look.late).listRowBackground(Look.raised) }
                if let activity { lists(activity, now) } else if problem == nil { ProgressView().frame(maxWidth: .infinity).listRowBackground(Color.clear) }
            }
            .scrollContentBackground(.hidden).background(Color(hex: 0x0B0F12))
            .navigationTitle("Story insights").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } }
                if let now, now.status == .ready {
                    ToolbarItem(placement: .topBarTrailing) {
                        if isSaving {
                            ProgressView()
                        } else {
                            Button("Save to your photos", systemImage: "square.and.arrow.down") {
                                isSaving = true
                                Task {
                                    do { try await StorySaver.save(now, picture: player.picture, person.workspace); note = "Saved to your photos." } catch {
                                        note = error.localizedDescription
                                    }; isSaving = false
                                }
                            }
                        }
                    }
                }
                if now?.canManage == true {
                    ToolbarItem(placement: .topBarTrailing) { Button("Delete story", systemImage: "trash", role: .destructive) { isAsking = true }.tint(Look.late) }
                }
            }
            .confirmationDialog(
                player.isArchive ? "Delete this story from your archive? This cannot be undone." : "Delete this story for everyone? This cannot be undone.", isPresented: $isAsking,
                titleVisibility: .visible
            ) {
                Button("Delete story", role: .destructive) {
                    Task {
                        await player.delete(); dismiss()
                    }
                }
            }
        }
        .alert(
            note ?? "",
            isPresented: Binding {
                note != nil
            } set: {
                if !$0 { note = nil }
            }
        ) { Button("OK") {} }
        .presentationDetents([.medium, .large])
        .task(id: now?.id) {
            guard let id = now?.id else { return }
            (activity, problem) = (nil, nil)
            do {
                activity = try await person.workspace.activity(of: id)
                player.seenReplies(id)
            } catch { problem = error.localizedDescription }
        }
    }

    private func thumbs(_ who: StoryPerson) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(Array(who.stories.enumerated()), id: \.element.id) { index, story in
                    let isShown = index == player.story
                    Button {
                        player.show(story: index)
                    } label: {
                        StoryBack(story: story).frame(width: 54, height: 92).clipShape(.rect(cornerRadius: 10))
                            .overlay {
                                if story.kind == .text { Words(story.caption ?? "").font(.system(size: 7, weight: .semibold)).foregroundStyle(.white).lineLimit(5).padding(4) }
                            }
                            .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(isShown ? .white : .clear, lineWidth: 2) }.opacity(isShown ? 1 : 0.6)
                    }
                    .buttonStyle(.press).accessibilityLabel("Story \(index + 1), \(story.views) views").accessibilityAddTraits(isShown ? .isSelected : [])
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8)
        }
        .scrollIndicators(.hidden)
    }

    private func count(_ name: String, _ value: Int?, _ icon: String) -> some View {
        VStack(spacing: 4) {
            Image(systemName: icon).foregroundStyle(Look.quiet)
            Text(value.map(String.init) ?? "–").font(.title)
            Text(name).font(.small).foregroundStyle(Look.quiet)
        }
        .frame(maxWidth: .infinity).accessibilityElement(children: .combine)
    }

    @ViewBuilder private func lists(_ activity: StoryActivity, _ now: Story?) -> some View {
        ForEach(Array((now?.extras.stickers ?? []).filter { $0.id != nil }.enumerated()), id: \.offset) { _, sticker in
            results(sticker, activity.answers.filter { $0.sticker == sticker.id })
        }
        if !activity.replies.isEmpty {
            Section("Replies") {
                ForEach(activity.replies) { one in row(one.avatar, one.name, one.body, one.at) }
            }
            .listRowBackground(Look.raised)
        }
        Section("Viewers") {
            if activity.viewers.isEmpty { Text("Nobody yet.").font(.note).foregroundStyle(Look.quiet) }
            ForEach(activity.viewers.sorted { ($0.emoji != nil ? 0 : 1) < ($1.emoji != nil ? 0 : 1) }) { one in
                HStack(spacing: 12) {
                    Portrait(address: one.avatar, name: one.name, size: 44)
                    Words(one.name).font(.strong)
                    Spacer()
                    if let emoji = one.emoji { Text(emoji).font(.system(size: 22)) }
                    if let at = one.at { Text(Clock.distance(from: .now, to: at)).font(.small).foregroundStyle(Look.quiet) }
                }
            }
        }
        .listRowBackground(Look.raised)
    }

    private func row(_ avatar: String?, _ name: String, _ words: String, _ at: Date?) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Portrait(address: avatar, name: name, size: 44)
            VStack(alignment: .leading, spacing: 2) {
                Words(name).font(.strong)
                Paragraph(words).font(.note).textSelection(.enabled)
            }
            if let at { Text(Clock.distance(from: .now, to: at)).font(.small).foregroundStyle(Look.quiet) }
        }
    }

    private func results(_ sticker: StoryExtras.Sticker, _ answers: [StoryActivity.Answer]) -> some View {
        Section(sticker.text.isEmpty ? "Poll" : sticker.text) {
            if sticker.type == "poll" {
                ForEach(Array(sticker.options.enumerated()), id: \.offset) { index, option in
                    let voters = answers.filter { $0.choice == index }
                    let share = answers.isEmpty ? 0 : Double(voters.count) / Double(answers.count)
                    VStack(alignment: .leading, spacing: 7) {
                        HStack {
                            Words(option).font(.strong)
                            Spacer()
                            Faces(people: voters.map { ($0.name, $0.avatar) })
                            Text("\(Int((share * 100).rounded()))%").font(.strong).monospacedDigit()
                        }
                        ProgressView(value: share).tint(Look.cream)
                    }
                }
            } else if answers.isEmpty {
                Text("No answers yet.").font(.note).foregroundStyle(Look.quiet)
            } else {
                ForEach(answers) { one in row(one.avatar, one.name, one.body ?? "", nil) }
            }
        }
        .listRowBackground(Look.raised)
    }
}
