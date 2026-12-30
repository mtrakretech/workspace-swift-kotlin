import SwiftUI
import WorkspaceCore

/// The person's own day at the fingerprint clock. In Sorani, so it reads from the right.
struct AttendanceCard: View {
    var attendance: Attendance?

    var body: some View {
        Panel {
            HStack(spacing: 12) {
                Image(systemName: "touchid").font(.system(size: 22)).foregroundStyle(Look.onCream).frame(width: 44, height: 44).background(Look.cream, in: .circle)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(AttendanceWords.headline(attendance)).font(.title)
                    if let day = Day(attendance?.date) { Text(AttendanceWords.day(day)).font(.small).foregroundStyle(Look.quiet) }
                }
            }
            if let attendance, attendance.state == .ready {
                VStack(spacing: 10) {
                    box(AttendanceWords.shift, "\(AttendanceWords.from) – \(AttendanceWords.until)", "clock", Look.cream)
                    HStack(spacing: 10) {
                        box(AttendanceWords.arrival, AttendanceWords.time(attendance.arrival), "touchid", Look.done)
                        box(AttendanceWords.departure, AttendanceWords.time(attendance.departure), "touchid", Look.reel)
                    }
                }
                .padding(.top, 14)
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }

    private func box(_ name: String, _ words: String, _ icon: String, _ color: Color) -> some View {
        Inset(radius: 14) {
            Text(name).font(.small).foregroundStyle(Look.quiet)
            HStack(spacing: 8) {
                Image(systemName: icon).font(.system(size: 15)).foregroundStyle(color)
                Text(words).font(.strong).lineLimit(1).minimumScaleFactor(0.7)
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// The weather now, and beside it the week. The icons rest while nobody sees them.
struct WeatherCards: View {
    var weather: Weather
    /// Something else fills the screen.
    var isCovered = false
    @State private var isSeen = false
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.scenePhase) private var phase
    private var isMoving: Bool { isSeen && !isCovered && phase == .active && navigator.tab == .home }

    var body: some View {
        TimelineView(.everyMinute) { time in
            Grid(horizontalSpacing: 12) {
                GridRow {
                    now(time.date).rising(duration: 0.28, from: 16)
                    week(Day(at: time.date)).rising(after: 0.08, duration: 0.28, from: 16)
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
        .onScrollVisibilityChange(threshold: 0.02) { isSeen = $0 }
    }

    private func now(_ time: Date) -> some View {
        let current = weather.current, words = Sky.words(current.conditionCode)
        let chance = weather.days.first { $0.day == Day(at: time) }?.precipitationChance.map { " · \(Int(($0 * 100).rounded()))% chance of precipitation today" } ?? ""
        return Panel(padding: 14) {
            WeatherGlyph(sky: Sky(current.conditionCode), isDay: current.daylight ?? true, size: 60, isMoving: isMoving, drift: 1.6).padding(.leading, -4)
            HStack(alignment: .top, spacing: 3) {
                Text("\(Int(current.temperature.rounded()))").font(.viola(40, .medium, .largeTitle)).contentTransition(.numericText())
                Text("°C").font(.viola(14, .medium, .footnote)).padding(.top, 7)
            }
            .padding(.top, 2).accessibilityElement(children: .combine)
            Text(words + chance).font(.viola(11, .regular, .caption2)).foregroundStyle(Look.quiet).fixedSize(horizontal: false, vertical: true).padding(.top, 2)
            Spacer(minLength: 10)
            Rectangle().fill(.white.opacity(0.06)).frame(height: 1).padding(.bottom, 4)
            HStack(spacing: 7) {
                Image(systemName: "mappin.and.ellipse").font(.system(size: 12)).foregroundStyle(Look.cream).frame(width: 16).accessibilityHidden(true)
                city
            }
            HStack(spacing: 7) {
                Image(systemName: "calendar").font(.system(size: 12)).foregroundStyle(Look.cream).frame(width: 16).accessibilityHidden(true)
                Text("\(Text("\(Clock.shortDay(time)) \(String(Day(at: time).year))").foregroundStyle(Look.quiet)) \(Text(Clock.time(time)).foregroundStyle(.white))")
            }
            .font(.small).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(maxHeight: .infinity)
    }

    private var city: some View {
        Menu {
            Picker(
                "City",
                selection: Binding {
                    person.city
                } set: {
                    person.choose($0)
                }
            ) { ForEach(City.allCases, id: \.self) { Text($0.rawValue) } }
            // Apple asks for its name and this link where its weather is used. The cards stay free of it.
            if let legal = weather.attribution?.legal, legal.hasPrefix("https://"), let link = URL(string: legal) {
                Divider()
                Link("Data from Apple Weather", destination: link)
            }
        } label: {
            HStack(spacing: 8) {
                Text(person.city.rawValue).font(.small).foregroundStyle(.white)
                Image(systemName: "chevron.down").font(.system(size: 9, weight: .semibold)).foregroundStyle(Look.quiet)
            }
            .padding(.horizontal, 12).frame(minHeight: 30).background(.white.opacity(0.05), in: .capsule).overlay { Capsule().strokeBorder(.white.opacity(0.15)) }
            .frame(minHeight: 44).contentShape(.rect)
        }
        .accessibilityLabel("City").accessibilityValue(person.city.rawValue)
    }

    /// Saturday to Friday. A day the forecast does not have keeps its place.
    private func week(_ today: Day) -> some View {
        let first = today.adding(days: -(today.weekday % 7))
        return Panel(padding: 14) {
            Text("\(person.city.rawValue) Weekly Weather").font(.viola(13, .semibold, .footnote)).lineLimit(1).minimumScaleFactor(0.75)
            Spacer(minLength: 8)
            VStack(spacing: 5) {
                ForEach(0 ..< 7, id: \.self) { place in
                    let day = first.adding(days: place)
                    row(day, weather.days.first { $0.day == day }, isToday: day == today).rising(after: 0.12 + Double(place) * 0.04, duration: 0.6, from: 6)
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxHeight: .infinity)
    }

    private func row(_ day: Day, _ forecast: Weather.DayForecast?, isToday: Bool) -> some View {
        let name = isToday ? "Today" : Clock.weekday(day.start), code = isToday ? weather.current.conditionCode : forecast?.conditionCode ?? ""
        return HStack(spacing: 0) {
            Text(name).foregroundStyle(isToday ? Look.cream : Look.quiet).fontWeight(isToday ? .semibold : nil).frame(maxWidth: .infinity, alignment: .leading)
            if let forecast {
                WeatherGlyph(sky: Sky(code), isDay: !isToday || weather.current.daylight ?? true, size: 24, isMoving: isMoving)
                Text(
                    "\(Text("\(Int(forecast.temperatureMax.rounded()))°").foregroundStyle(.white)) \(Text("\(Int(forecast.temperatureMin.rounded()))°").foregroundStyle(Look.faint))"
                ).frame(maxWidth: .infinity, alignment: .trailing)
            } else {
                Text("—").foregroundStyle(Look.faint).frame(width: 24, height: 24)
                Text("—").foregroundStyle(Look.faint).frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
        .font(.small).lineLimit(1).minimumScaleFactor(0.7)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            forecast.map { "\(name), \(Sky.words(code)), \(Int($0.temperatureMax.rounded())) to \(Int($0.temperatureMin.rounded())) degrees" } ?? "\(name), no forecast")
    }
}

/// Today's four numbers.
struct NumberTiles: View {
    var stats: DashboardStats

    var body: some View {
        Grid(horizontalSpacing: 12, verticalSpacing: 12) {
            GridRow {
                tile("Today's designs", stats.designsToday, Look.design)
                tile("Today's reels", stats.reelsToday, Look.reel)
            }
            GridRow {
                tile("Designs completed", stats.designsDone, Look.done)
                tile("Reels completed", stats.reelsDone, Look.done)
            }
        }
    }

    private func tile(_ name: String, _ count: Int, _ color: Color) -> some View { NumberTile(name: name, count: count, color: color) }
}

private struct NumberTile: View {
    var name: String
    var count: Int
    var color: Color

    var body: some View {
        let isDone = color == Look.done
        Panel(
            padding: 14,
            fill: isDone
                ? AnyShapeStyle(LinearGradient(colors: [Color(hex: 0x111B18), Color(hex: 0x111111)], startPoint: .topLeading, endPoint: .bottomTrailing))
                : AnyShapeStyle(color.opacity(0.08)),
            line: isDone ? Color(hex: 0x53735E).opacity(0.4) : color.opacity(0.25)
        ) {
            VStack(spacing: 4) {
                CountOnce(value: count).font(.viola(36, .bold, .largeTitle)).foregroundStyle(isDone ? Color(hex: 0xC6E6CE) : color)
                Text(name.uppercased()).font(.viola(11, .medium, .caption2)).tracking(0.6).foregroundStyle(Look.quiet).lineLimit(1).minimumScaleFactor(
                    0.7)
            }
            .frame(maxWidth: .infinity, minHeight: 68)
        }
        .accessibilityElement(children: .ignore).accessibilityLabel("\(name): \(count)")
    }
}

/// Yesterday, today or tomorrow with everything planned for it.
struct DayCard: View {
    var title: String
    var tasks: [WorkspaceTask]
    var emptyWords: String
    var isToday: Bool
    var showsPeople: Bool
    var open: (WorkspaceTask) -> Void

    var body: some View {
        Panel(padding: 14) {
            HStack {
                Text(title).font(.viola(20, .semibold, .title3)).foregroundStyle(isToday ? Look.cream : .white).accessibilityAddTraits(.isHeader)
                Spacer()
                GoldCount(count: tasks.count)
            }
            VStack(spacing: 8) {
                if tasks.isEmpty { Text(emptyWords).font(.note).foregroundStyle(Look.quiet).frame(maxWidth: .infinity, minHeight: 44, alignment: .leading) }
                ForEach(Array(tasks.enumerated()), id: \.element.id) { index, task in DayRow(task: task, showsPeople: showsPeople) { open(task) }.arriving(index) }
            }
            .padding(.top, 12)
        }
    }

    private struct DayRow: View {
        var task: WorkspaceTask
        var showsPeople: Bool
        var open: () -> Void

        var body: some View {
            let accent = task.workType?.accent ?? Look.quiet, state = task.state()
            Button(action: open) {
                HStack(spacing: 12) {
                    Logo(address: task.client?.mainLogoUrl, name: task.clientName, size: 34)
                    VStack(alignment: .leading, spacing: 5) {
                        Words(task.clientName).font(.viola(14, .semibold, .subheadline)).foregroundStyle(.white).lineLimit(1)
                        if showsPeople, !task.people.isEmpty {
                            HStack(spacing: 7) {
                                Faces(people: task.people.map { ($0.name, $0.avatarUrl) }, size: 24)
                                if task.people.count == 1 { Words(task.people[0].name).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                            }
                        }
                    }
                    Spacer(minLength: 0)
                    Image(systemName: task.workType?.icon ?? "briefcase").font(.system(size: 14)).foregroundStyle(accent).frame(width: 32, height: 32)
                        .background(accent.opacity(0.08), in: .circle).overlay { Circle().strokeBorder(accent.opacity(0.25)) }.accessibilityLabel(
                            task.workType?.shownName ?? "Task")
                }
                .padding(.horizontal, 12).padding(.vertical, 11).surface(of: state).accessibilityValue(state.words)
                .contentShape(.rect(cornerRadius: 16))
            }
            .buttonStyle(.press)
        }
    }
}

/// Slides a row in a moment after the one before it, once.
private struct Arriving: ViewModifier {
    var place: Int
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        content.opacity(isHere ? 1 : 0).offset(x: isHere || isCalm ? 0 : 18)
            .onAppear { withAnimation(.smooth(duration: 0.35).delay(isCalm ? 0 : Double(min(place, 8)) * 0.045)) { isHere = true } }
    }
}

extension View {
    func arriving(_ place: Int) -> some View { modifier(Arriving(place: place)) }
}
