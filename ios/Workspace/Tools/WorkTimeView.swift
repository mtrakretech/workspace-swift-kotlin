import SwiftUI
import WorkspaceCore

/// Your own day at work on the big ring, and the whole team's for those who look after it.
struct WorkTimeView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var came = Date.now

    var body: some View {
        if person.access.canOpen(.teamAttendance) {
            Loaded(areas: ["attendance"]) {
                let day = try await person.workspace.teamDay()
                came = .now
                return day
            } content: { day, _ in
                own
                HStack {
                    Text("Team work time").font(.heading).accessibilityAddTraits(.isHeader)
                    Spacer()
                    Button("Manage") { navigator.open(.clock) }.font(.strong).buttonStyle(.glass).tint(Look.cream)
                }
                .padding(.top, 10).padding(.horizontal, 4)
                Button { navigator.open(.workTotals) } label: { totals }.buttonStyle(.press)
                if day.items.isEmpty { Quiet(icon: "person.2.slash", title: "Nobody is linked to the clock yet") }
                ForEach(Array(day.items.enumerated()), id: \.element.id) { index, one in row(one, index) }
            }
            .navigationTitle("Work Timer").navigationBarTitleDisplayMode(.inline)
            .task { await person.refreshAttendance() }
        } else {
            ScrollView { VStack(spacing: 14) { own }.padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 760).frame(maxWidth: .infinity) }
                .refreshable { await person.refreshAttendance() }
                .task { await person.refreshAttendance() }
                .navigationTitle("Work Timer").navigationBarTitleDisplayMode(.inline)
        }
    }

    @ViewBuilder private var own: some View {
        let mine = person.attendance.value
        if person.access.hasAttendance {
            TimelineView(.periodic(from: .now, by: 1)) { time in
                let counts = mine?.estimated == true ? person.attendanceAt.map { max(0, Int(time.date.timeIntervalSince($0))) } ?? 0 : 0
                let seconds = (mine?.seconds ?? 0) + counts, isOver = Double(seconds) >= 8.5 * 3600
                Panel(padding: 24) {
                    VStack(spacing: 22) {
                        Ring(part: Double(seconds) / (8 * 3600), color: isOver ? Look.reel : Look.cream, width: 12) {
                            VStack(spacing: 6) {
                                Text(Duration.seconds(seconds), format: .time(pattern: .hourMinuteSecond)).font(.viola(36, .light, .largeTitle)).monospacedDigit()
                                    .contentTransition(.numericText())
                                Text(isOver ? "Overtime" : seconds >= 8 * 3600 ? "Eight hours done" : "of 8 hours").font(.note).foregroundStyle(isOver ? Look.reel : Look.quiet)
                            }
                        }
                        .frame(width: 220, height: 220)
                        HStack(spacing: 10) {
                            Figure(name: "Arrival", value: ErbilTime.moment(mine?.arrival).map(Clock.time) ?? "–", tint: Look.done)
                            Figure(name: "Departure", value: ErbilTime.moment(mine?.departure).map(Clock.time) ?? "–", tint: Color(hex: 0xFF8790))
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
        } else if !person.access.canOpen(.teamAttendance) {
            Quiet(icon: "stopwatch", title: "Your account is not linked to the clock", words: "Ask your manager to link it.")
        }
        if person.access.canOpen(.attendanceRequests) || person.access.canOpen(.teamAttendance) {
            QuietButton(title: "Talk with Manager", icon: "bubble.left.and.bubble.right", tint: Look.cream) { navigator.open(.attendanceRequests) }
        }
    }

    private var totals: some View {
        Panel(padding: 14, radius: 18) {
            HStack(spacing: 12) {
                Image(systemName: "chart.bar.xaxis").font(.system(size: 17, weight: .semibold)).foregroundStyle(Look.cream).frame(width: 42, height: 42)
                    .background(Look.cream.opacity(0.12), in: .circle)
                VStack(alignment: .leading, spacing: 4) {
                    Text("Work totals").font(.strong).foregroundStyle(.white)
                    Text("Each person by week, month or dates").font(.small).foregroundStyle(Look.quiet)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func row(_ one: TeamDay.Person, _ index: Int) -> some View {
        Panel(padding: 14, radius: 18) {
            HStack(spacing: 12) {
                Portrait(address: one.avatar, name: one.name, size: 42)
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 8) {
                        Words(one.name).font(.strong).lineLimit(1)
                        if one.onLeave {
                            Text("پشوو").font(.small).foregroundStyle(Look.cream).padding(.horizontal, 9).padding(.vertical, 3).background(Look.cream.opacity(0.12), in: .capsule)
                        }
                    }
                    if one.hasRecord {
                        HStack(spacing: 14) {
                            if let came = one.came { Label(Clock.time(came), systemImage: "arrow.right.to.line").foregroundStyle(Look.done) }
                            if let left = one.left { Label(Clock.time(left), systemImage: "arrow.left.to.line").foregroundStyle(Color(hex: 0xFF8790)) }
                        }
                        .labelStyle(TightLabel()).font(.small)
                    } else if !one.onLeave {
                        Text("هیچ کاتی کار تۆمار نەکراوە").font(.small).foregroundStyle(Look.faint)
                    }
                }
                Spacer(minLength: 0)
                TimelineView(.periodic(from: .now, by: 1)) { time in
                    if let seconds = one.worked(since: came, now: time.date) {
                        Text(Duration.seconds(seconds), format: .time(pattern: .hourMinuteSecond)).font(.title).monospacedDigit().foregroundStyle(
                            Double(seconds) >= 8.5 * 3600 ? Look.reel : .white)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}
