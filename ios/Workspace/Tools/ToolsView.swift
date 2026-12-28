import SwiftUI
import WorkspaceCore

extension Tool {
    var icon: String {
        switch self {
        case .workTimer: "timer"
        case .inspiration: "lightbulb"
        case .passwords: "key"
        case .monthlyReport: "chart.bar"
        case .clientAssets: "externaldrive"
        case .notes: "note.text"
        case .logoBrief: "sparkles"
        case .socialBrief: "doc.text"
        case .services: "square.stack.3d.up"
        case .packages: "crown"
        case .support: "headphones"
        case .feedback: "star"
        case .liveSponsor: "megaphone"
        case .brandingPresentation: "rectangle.on.rectangle.angled"
        case .fontStudio: "textformat"
        case .bioLink: "link"
        case .portfolio: "photo.on.rectangle"
        case .team: "person.3"
        case .jobs: "briefcase"
        }
    }
}

extension ToolGroup {
    var title: String? {
        switch self {
        case .workspace: nil
        case .clients: "Clients"
        case .admin: "Super Admin"
        case .comingSoon: "Coming soon"
        }
    }
}

struct ToolsView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator

    var body: some View {
        ScrollView {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], alignment: .leading, spacing: 12) {
                ForEach(Tool.visible(to: person.access, sharedOrder: person.toolOrder.value ?? []), id: \.group) { group, tools in
                    Section {
                        ForEach(tools) { tool in card(tool) }
                    } header: {
                        if let title = group.title { SectionTitle(text: title).padding(.top, 14).frame(maxWidth: .infinity, alignment: .leading) }
                    }
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8)
        }
        .refreshable { await person.refreshAll() }
        .navigationTitle("Tools")
        .toolbar { TopItems() }
    }

    @ViewBuilder private func card(_ tool: Tool) -> some View {
        let unread = person.updates.value?.unread(tool) ?? 0
        Button { if let area = tool.area { navigator.open(area, person.access) } } label: {
            Panel {
                if tool == .workTimer { WorkTimer() } else {
                    Image(systemName: tool.icon).font(.system(size: 20, weight: .medium)).foregroundStyle(Look.cream).frame(width: 46, height: 46).background(Look.cream.opacity(0.1), in: .rect(cornerRadius: 16))
                    Spacer(minLength: 12)
                    Text(tool.title).font(.title).foregroundStyle(.white).lineLimit(2).multilineTextAlignment(.leading)
                }
            }
            .frame(height: 148)
            .overlay(alignment: .topTrailing) { Unread(count: unread).padding(14) }
        }
        .buttonStyle(.press).disabled(tool.area == nil).opacity(tool.area == nil ? 0.45 : 1)
    }
}

/// Today's time at work on an eight hour ring. It goes on counting between two answers while the person is there.
private struct WorkTimer: View {
    @Environment(SignedIn.self) private var person

    var body: some View {
        let base = person.attendance.value.flatMap { $0.state == .ready ? $0 : nil }
        TimelineView(.periodic(from: .now, by: 1)) { time in
            let counts = base?.estimated == true ? person.attendanceAt.map { max(0, Int(time.date.timeIntervalSince($0))) } ?? 0 : 0
            let seconds = (base?.seconds ?? 0) + counts
            let isOver = Double(seconds) >= 8.5 * 3600
            VStack(alignment: .leading, spacing: 0) {
                Ring(part: Double(seconds) / (8 * 3600), color: isOver ? Look.reel : Look.cream, width: 4) { Image(systemName: "timer").font(.system(size: 17, weight: .medium)).foregroundStyle(isOver ? Look.reel : Look.cream) }.frame(width: 46, height: 46)
                Spacer(minLength: 12)
                if base != nil {
                    Text(Duration.seconds(seconds), format: .time(pattern: .hourMinuteSecond)).font(.heading).monospacedDigit().foregroundStyle(isOver ? Look.reel : .white)
                    Text("Work Timer").font(.note).foregroundStyle(Look.quiet)
                } else {
                    Text("Work Timer").font(.title).foregroundStyle(.white)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        }
    }
}
