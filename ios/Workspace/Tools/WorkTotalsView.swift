import Charts
import SwiftUI
import WorkspaceCore

/// Each person's hours over a week, a month or any days, for a manager and an administrator.
struct WorkTotalsView: View {
    enum Span: String, CaseIterable { case week = "Week", month = "Month", other = "Dates" }
    /// The server gives one day at a time, so a year would be hundreds of questions.
    private static let most = 93

    @Environment(SignedIn.self) private var person
    @State private var span = Span.month
    @State private var range = DayRange(.now)
    @State private var isChoosing = false
    @State private var shelf: ClockShelf?
    @State private var opened: Opened?
    /// A pull asks for all days again, also those that are over.
    @State private var fresh = SponsorView.Fresh()

    private struct Opened: Identifiable { var id: String }
    private struct Page: Sendable { var totals: WorkTotals; var team: [TeamDay.Person] }

    var body: some View {
        let workspace = person.workspace, range = range
        Group {
            if let shelf {
                Loaded(0, areas: ["attendance"], keeps: true) {
                    async let team = try? workspace.teamDay()
                    let today = Day(at: .now)
                    // Only the server's own answer uses the wish up. What the phone kept stands there before it.
                    if Kept.mode != .replaying, fresh.take() { await shelf.clear() }
                    let books = try await shelf.read(from: range.from, to: range.to, today: today)
                    return Page(totals: WorkTotals(from: range.from, to: range.to, today: today, books: books), team: await team?.items ?? [])
                } pulled: {
                    fresh.isWanted = true
                } content: { page, _ in
                    if page.totals.people.isEmpty {
                        Quiet(icon: "calendar.badge.clock", title: "No hours in these days")
                    } else {
                        TotalsSummary(totals: page.totals)
                        SectionTitle(text: "Each person", count: page.totals.people.count).padding(.top, 10)
                        ForEach(page.totals.people) { one in
                            Button {
                                opened = .init(id: one.id)
                            } label: {
                                TotalsRow(one: one, photo: page.totals.photo(of: one, in: page.team))
                            }
                            .buttonStyle(.press).accessibilityHint("Shows every day")
                        }
                        SectionTitle(text: "Day by day").padding(.top, 10)
                        Panel(padding: 20) { HoursChart(lines: page.totals.lines) }
                        Text("Target: 8 hours a day, Saturday to Thursday. Paid leave counts, unpaid leave lowers it. Short is counted until today.")
                            .font(.small).foregroundStyle(Look.faint).padding(.horizontal, 4).padding(.top, 4)
                    }
                }
                .beside { page, _ in
                    Color.clear.appSheet(item: $opened) { who in
                        if let one = page.totals.people.first(where: { $0.id == who.id }) {
                            PersonTotalView(one: one, photo: page.totals.photo(of: one, in: page.team), today: page.totals.today, words: words)
                        }
                    }
                }
                // Other days begin empty, so nobody reads one month's hours under another month's name.
                .id(range)
            } else {
                // An empty group never appears, and the shelf is made when this does.
                Color.clear
            }
        }
        .safeAreaInset(edge: .top) { bar }
        .onAppear { if shelf == nil { shelf = Self.shelf(workspace) } }
        .appSheet(isPresented: $isChoosing) { DaysSheet(range: range, choose: choose) }
        .navigationTitle("Work totals").navigationBarTitleDisplayMode(.inline)
    }

    private static func shelf(_ workspace: Workspace) -> ClockShelf { ClockShelf { try await workspace.clockBook(on: $0) } }

    private var words: String { range.month.map { Clock.month($0.first.start) } ?? "\(Clock.shortDay(range.from.start)) – \(Clock.shortDay(range.to.start))" }

    // MARK: Which days

    private var bar: some View {
        GlassEffectContainer(spacing: 8) {
            VStack(spacing: 8) {
                HStack(spacing: 8) {
                    ForEach(Span.allCases, id: \.self) { one in
                        let isOn = span == one
                        Button {
                            press(one)
                        } label: {
                            Text(one.rawValue).font(.strong).foregroundStyle(isOn ? Look.onCream : .white).frame(maxWidth: .infinity, minHeight: 38).contentShape(.capsule)
                        }
                        .buttonStyle(.plain).glassEffect(isOn ? .regular.tint(Look.cream).interactive() : .regular.interactive(), in: .capsule)
                        .accessibilityAddTraits(isOn ? .isSelected : [])
                    }
                }
                HStack(spacing: 0) {
                    arrow("chevron.left", "Earlier", -1)
                    Button {
                        isChoosing = true
                    } label: {
                        Text(words).font(.title).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.7).contentTransition(.numericText())
                            .frame(maxWidth: .infinity, minHeight: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityHint("Chooses the days")
                    arrow("chevron.right", "Later", 1).disabled(range.to >= Day(at: .now)).opacity(range.to >= Day(at: .now) ? 0.3 : 1)
                }
                .glassEffect(.regular.interactive(), in: .capsule)
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 6).frame(maxWidth: 760).sensoryFeedback(.selection, trigger: range)
    }

    private func arrow(_ icon: String, _ name: String, _ steps: Int) -> some View {
        Button {
            step(steps)
        } label: {
            Image(systemName: icon).font(.system(size: 15, weight: .semibold)).frame(width: 52, height: 44).contentShape(.rect)
        }
        .buttonStyle(.plain).foregroundStyle(Look.cream).accessibilityLabel(name)
    }

    private func press(_ one: Span) {
        let today = Day(at: .now)
        withAnimation(.snappy(duration: 0.25)) {
            switch one {
            case .month: (span, range) = (one, DayRange(.now))
            case .week:
                // The week of the clock begins on Saturday.
                let first = today.adding(days: -(today.weekday % 7))
                (span, range) = (one, DayRange(first, first.adding(days: 6)))
            case .other: isChoosing = true
            }
        }
    }

    private func step(_ steps: Int) {
        let days = range.from.days(to: range.to) + 1
        withAnimation(.snappy(duration: 0.25)) {
            range = range.month != nil ? range.step(steps) : DayRange(range.from.adding(days: steps * days), range.to.adding(days: steps * days))
        }
    }

    private func choose(_ new: DayRange) {
        var new = new
        if new.from.days(to: new.to) >= Self.most {
            new = DayRange(new.to.adding(days: 1 - Self.most), new.to)
            person.tell("Three months at most. Showing the last \(Self.most) of these days.")
        }
        (span, range) = (new.month == nil ? .other : .month, new)
    }
}

/// The whole team on the big ring.
private struct TotalsSummary: View {
    var totals: WorkTotals

    var body: some View {
        Panel(padding: 20) {
            VStack(spacing: 20) {
                TotalsRing(worked: totals.worked, required: totals.required, part: totals.part)
                TotalsFigures(short: totals.short, credit: totals.credit, overtime: totals.overtime)
            }
        }
    }
}

private struct TotalsRing: View {
    var worked: Int
    var required: Int
    var part: Double

    var body: some View {
        Ring(part: part, color: part >= 1 ? Look.done : Look.cream, width: 12) {
            VStack(spacing: 5) {
                Text(WorkTotals.words(worked)).font(.viola(30, .light, .largeTitle)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                Text("of \(WorkTotals.words(required))").font(.note).foregroundStyle(Look.quiet)
                Text("\(Int(part * 100))%").font(.strong).foregroundStyle(part >= 1 ? Look.done : Look.cream)
            }
            .padding(.horizontal, 22)
        }
        .frame(width: 210, height: 210).frame(maxWidth: .infinity).accessibilityElement(children: .combine)
    }
}

private struct TotalsFigures: View {
    var short: Int
    var credit: Int
    var overtime: Int

    var body: some View {
        HStack(spacing: 10) {
            Figure(name: "Short", value: WorkTotals.words(short), tint: short > 0 ? Look.late : Look.done)
            Figure(name: "Paid leave", value: WorkTotals.words(credit))
            Figure(name: "Overtime", value: WorkTotals.words(overtime))
        }
    }
}

private struct TotalsRow: View {
    var one: WorkTotals.Person
    var photo: String?

    var body: some View {
        Panel(padding: 14, radius: 18) {
            VStack(spacing: 12) {
                HStack(spacing: 12) {
                    Portrait(address: photo, name: one.name, size: 42)
                    VStack(alignment: .leading, spacing: 4) {
                        Words(one.name).font(.strong).lineLimit(1)
                        Text(one.daysWorked == 1 ? "1 day" : "\(one.daysWorked) days").font(.small).foregroundStyle(Look.quiet)
                    }
                    Spacer(minLength: 0)
                    VStack(alignment: .trailing, spacing: 4) {
                        Text(WorkTotals.words(one.worked)).font(.title).monospacedDigit()
                        Text(one.short > 0 ? "\(WorkTotals.words(one.short)) short" : "Nothing missing").font(.small).foregroundStyle(one.short > 0 ? Look.late : Look.done)
                    }
                    Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Look.faint)
                }
                GeometryReader { room in
                    Capsule().fill(.white.opacity(0.08)).overlay(alignment: .leading) {
                        Capsule().fill(one.part >= 1 ? Look.done : Look.cream).frame(width: room.size.width * one.part)
                    }
                }
                .frame(height: 5).accessibilityHidden(true)
            }
            .foregroundStyle(.white)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Hours day by day against the target. A finger on it reads one day.
private struct HoursChart: View {
    var lines: [WorkTotals.Line]
    @State private var read: Date?

    var body: some View {
        let shown = read.flatMap { date in lines.last { $0.day.start <= date } ?? lines.first }
        let target = lines.map(\.required).max() ?? 0
        VStack(alignment: .leading, spacing: 10) {
            Text(
                shown.map { "\(Clock.weekday($0.day.start)) \(Clock.shortDay($0.day.start)): \(WorkTotals.words($0.worked)) of \(WorkTotals.words($0.required))" }
                    ?? "Hold a day to read it"
            )
            .font(.note).foregroundStyle(shown == nil ? Look.faint : .white)
            Chart {
                ForEach(lines) { one in
                    BarMark(x: .value("Day", one.day.start, unit: .day), y: .value("Hours", Double(one.worked) / 3600), width: .ratio(0.7))
                        .foregroundStyle(Look.cream.opacity(shown == nil || shown?.day == one.day ? 1 : 0.35)).cornerRadius(3)
                }
                if target > 0 {
                    RuleMark(y: .value("Target", Double(target) / 3600)).foregroundStyle(Look.quiet).lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                }
            }
            .chartXSelection(value: $read)
            .chartXAxis {
                AxisMarks(values: .automatic(desiredCount: 4)) { value in
                    AxisValueLabel { if let date = value.as(Date.self) { Text(Clock.shortDay(date)).font(.small).foregroundStyle(Look.faint) } }
                }
            }
            .chartYAxis {
                AxisMarks(position: .leading, values: .automatic(desiredCount: 3)) { value in
                    AxisGridLine().foregroundStyle(.white.opacity(0.08))
                    AxisValueLabel { if let hours = value.as(Double.self) { Text("\(Int(hours))h").font(.small).foregroundStyle(Look.faint) } }
                }
            }
            .frame(height: 140).environment(\.timeZone, ErbilTime.zone).environment(\.calendar, ErbilTime.calendar).sensoryFeedback(.selection, trigger: shown?.day)
        }
    }
}

/// One person's days, the newest first.
private struct PersonTotalView: View {
    var one: WorkTotals.Person
    var photo: String?
    var today: Day
    var words: String
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 12) {
                        Portrait(address: photo, name: one.name, size: 52)
                        VStack(alignment: .leading, spacing: 3) {
                            Words(one.name).font(.heading)
                            Text(words).font(.note).foregroundStyle(Look.quiet)
                        }
                    }
                    .padding(.bottom, 6)
                    Panel(padding: 20) {
                        VStack(spacing: 20) {
                            TotalsRing(worked: one.worked, required: one.required, part: one.part)
                            TotalsFigures(short: one.short, credit: one.credit, overtime: one.overtime)
                            HoursChart(lines: one.lines)
                        }
                    }
                    SectionTitle(text: "Every day").padding(.top, 10)
                    ForEach(one.lines.reversed().filter { $0.day <= today }) { row($0) }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
            }
            .background(Look.night).navigationTitle("Work time").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .cancel) { dismiss() } } }
        }
        .presentationDetents([.large]).presentationDragIndicator(.visible)
    }

    private func row(_ line: WorkTotals.Line) -> some View {
        let isOff = line.isFriday && line.worked == 0
        return Inset {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(Clock.weekday(line.day.start)), \(Clock.shortDay(line.day.start))").font(.strong)
                    Text(line.leave ?? (isOff ? "Friday off" : line.status.isEmpty ? "No record" : line.status)).font(.small).foregroundStyle(
                        line.leave == nil ? Look.quiet : Look.cream)
                }
                Spacer(minLength: 0)
                VStack(alignment: .trailing, spacing: 4) {
                    Text(isOff ? "–" : WorkTotals.words(line.worked)).font(.strong).monospacedDigit().foregroundStyle(isOff ? Look.faint : line.missing > 0 ? Look.late : .white)
                    if line.arrival != nil || line.departure != nil {
                        HStack(spacing: 6) {
                            Text(ErbilTime.moment(line.arrival).map(Clock.time) ?? "–").foregroundStyle(Look.done)
                            Text(ErbilTime.moment(line.departure).map(Clock.time) ?? "–").foregroundStyle(Color(hex: 0xFF8790))
                        }
                        .font(.small)
                    }
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}
