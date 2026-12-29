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
    @Environment(\.dynamicTypeSize) private var textSize
    @State private var target: Tool?

    var body: some View {
        let groups = Tool.visible(to: person.access, sharedOrder: person.toolOrder.value ?? [])
        let most: CGFloat = textSize.isAccessibilitySize ? 300 : 150
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                ForEach(groups, id: \.group) { group, tools in
                    if let title = group.title {
                        Text(title).font(.title).foregroundStyle(group == .admin ? Self.adminInk : .white).padding(.top, 18).padding(.horizontal, 4).accessibilityAddTraits(
                            .isHeader)
                    }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: most, maximum: 260), spacing: 12)], alignment: .leading, spacing: 12) {
                        ForEach(Array(tools.enumerated()), id: \.element.id) { index, tool in movable(tool, group, index) }
                    }
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1080).frame(maxWidth: .infinity)
        }
        .refreshable { await person.refreshAll() }
        .navigationTitle("Tools")
    }

    static let adminInk = Color(hex: 0xE7A4B1)

    /// Only an administrator moves the cards, for everybody. The administrator's own ones stay where they are.
    @ViewBuilder private func movable(_ tool: Tool, _ group: ToolGroup, _ index: Int) -> some View {
        if person.access.isAdmin, group == .workspace || group == .clients {
            card(tool, group, index)
                .overlay { if target == tool { RoundedRectangle(cornerRadius: 18).strokeBorder(Look.cream, lineWidth: 2) } }
                .draggable(tool.id)
                .dropDestination(for: String.self) { items, _ in
                    guard let moved = items.first.flatMap(Tool.init(rawValue:)), moved != tool, moved.group == tool.group else { return false }
                    person.move(moved, to: tool)
                    return true
                } isTargeted: { isOver in
                    if isOver { target = tool } else if target == tool { target = nil }
                }
        } else {
            card(tool, group, index)
        }
    }

    private func card(_ tool: Tool, _ group: ToolGroup, _ index: Int) -> some View {
        let isLater = tool.area == nil, isAdmin = group == .admin
        return Button {
            if let area = tool.area { navigator.open(area) }
        } label: {
            Panel(
                padding: 12, radius: 18, snow: index,
                fill: isAdmin ? AnyShapeStyle(LinearGradient(colors: [Color(hex: 0x321B22), Color(hex: 0x211519)], startPoint: .topLeading, endPoint: .bottomTrailing)) : nil,
                line: isAdmin ? Color(hex: 0xA34B57).opacity(0.3) : nil
            ) {
                VStack(spacing: 14) {
                    if tool == .workTimer {
                        WorkTimer()
                    } else {
                        ToolTile(
                            icon: tool.icon, tint: isAdmin ? Self.adminInk : isLater ? Look.quiet : tool == .inspiration ? Color(hex: 0xFFC2CB) : Color(hex: 0xC9E5EE),
                            back: isAdmin || tool == .inspiration ? Color(hex: 0x7A2430) : Color(hex: 0x2B5561))
                        Text(tool.title).font(.strong).foregroundStyle(isLater ? Look.quiet : .white).lineLimit(2).multilineTextAlignment(.center).minimumScaleFactor(0.8)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .aspectRatio(1, contentMode: .fit)
        }
        .buttonStyle(.press).disabled(isLater).opacity(isLater ? 0.62 : 1)
        .overlay(alignment: .topTrailing) {
            if tool == .workTimer { talk } else { Unread(count: person.updates.value?.unread(tool) ?? 0).padding(12) }
        }
    }

    /// Talk with Manager has its own small door in the corner of the timer.
    @ViewBuilder private var talk: some View {
        if person.access.canOpen(.attendanceRequests) || person.access.canOpen(.teamAttendance) {
            Button {
                navigator.open(.attendanceRequests)
            } label: {
                Image(systemName: "bubble.left.and.bubble.right").font(.system(size: 11, weight: .medium)).foregroundStyle(Look.cream).frame(width: 28, height: 28)
                    .background(Look.cream.opacity(0.12), in: .circle).overlay { Circle().strokeBorder(Look.cream.opacity(0.3)) }.padding(8).contentShape(.circle)
            }
            .buttonStyle(.press).accessibilityLabel("Talk with Manager")
        }
    }
}

/// The small square with an icon in the middle of a card.
struct ToolTile: View {
    var icon: String
    var tint = Color(hex: 0xC9E5EE)
    var back = Color(hex: 0x2B5561)
    var size: CGFloat = 44

    var body: some View {
        Image(systemName: icon).font(.system(size: size * 0.44, weight: .regular)).foregroundStyle(tint).frame(width: size, height: size)
            .background(back.opacity(0.34), in: .rect(cornerRadius: 12)).overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(back.opacity(0.5)) }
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
            VStack(spacing: 10) {
                Ring(part: Double(seconds) / (8 * 3600), color: isOver ? Look.reel : Look.cream, width: 6) {
                    Image(systemName: "stopwatch").font(.system(size: 18, weight: .medium)).foregroundStyle(isOver ? Look.reel : Look.cream)
                }.frame(width: 54, height: 54)
                VStack(spacing: 3) {
                    Text(Duration.seconds(seconds), format: .time(pattern: .hourMinuteSecond)).font(.viola(23, .light, .title2)).monospacedDigit().foregroundStyle(.white)
                        .lineLimit(1).minimumScaleFactor(0.7)
                    Text("Work Timer").font(.strong).foregroundStyle(.white)
                }
            }
        }
    }
}
