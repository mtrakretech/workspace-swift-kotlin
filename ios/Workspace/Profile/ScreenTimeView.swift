import SwiftUI
import WorkspaceCore

/// How long people used the workspace. A manager and an administrator see the whole team, everybody else only themselves.
struct ScreenTimeView: View {
    enum Span: String, CaseIterable { case day = "Today", week = "This week", month = "This month" }
    @Environment(SignedIn.self) private var person
    @State private var span = Span.day

    var body: some View {
        Loaded {
            try await person.workspace.screenTime()
        } content: { page, _ in
            let people = page.items.sorted { seconds($0) > seconds($1) }
            let most = max(1, people.map(seconds).max() ?? 1), total = people.map(seconds).reduce(0, +)
            Choices(all: Span.allCases.map { ($0, $0.rawValue) }, chosen: $span)
            if people.count > 1 {
                HStack(spacing: 10) {
                    Figure(name: "Online now", value: "\(people.count(where: \.online))", tint: Look.done)
                    Figure(name: "People", value: "\(people.count { seconds($0) > 0 })")
                    Figure(name: "Together", value: Self.time(total), tint: Look.cream)
                }
            }
            ForEach(people) { one in
                Panel(padding: 14, radius: 18) {
                    HStack(spacing: 12) {
                        Portrait(address: one.avatar, name: one.name, size: 44).overlay(alignment: .bottomTrailing) {
                            if one.online { Circle().fill(Look.done).frame(width: 12, height: 12).overlay { Circle().stroke(Look.raised, lineWidth: 2) } }
                        }
                        VStack(alignment: .leading, spacing: 8) {
                            HStack(alignment: .firstTextBaseline) {
                                Words(one.name).font(.strong).lineLimit(1)
                                Spacer()
                                Text(Self.time(seconds(one))).font(.strong).monospacedDigit().contentTransition(.numericText())
                            }
                            GeometryReader { space in
                                Capsule().fill(Look.inset)
                                Capsule().fill(LinearGradient(colors: [Look.cream.opacity(0.6), Look.cream], startPoint: .leading, endPoint: .trailing)).frame(
                                    width: space.size.width * CGFloat(seconds(one)) / CGFloat(most))
                            }
                            .frame(height: 6)
                            HStack {
                                Text(one.role)
                                Spacer()
                                if one.online {
                                    Text("Online").foregroundStyle(Look.done)
                                } else if let last = one.lastActive {
                                    TimelineView(.everyMinute) { Text(Clock.distance(from: $0.date, to: last)) }
                                } else {
                                    Text("Not seen yet")
                                }
                            }
                            .font(.small).foregroundStyle(Look.quiet)
                        }
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
        .animation(.smooth(duration: 0.35), value: span)
        .navigationTitle("Screen Time").navigationBarTitleDisplayMode(.inline)
    }

    private func seconds(_ one: ScreenTime.Person) -> Int {
        switch span {
        case .day: one.daySeconds
        case .week: one.weekSeconds
        case .month: one.monthSeconds
        }
    }

    static func time(_ seconds: Int) -> String { seconds < 3600 ? "\(seconds / 60) min" : "\(seconds / 3600) h \(seconds / 60 % 60) min" }
}
