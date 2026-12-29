import SwiftUI
import WorkspaceCore

/// The person's own day at the fingerprint clock. In Sorani, so it reads from the right.
struct AttendanceCard: View {
    var attendance: Attendance?

    var body: some View {
        Panel(snow: 0) {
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

/// The weather now, and beside it the week.
struct WeatherCards: View {
    var weather: Weather
    @Environment(SignedIn.self) private var person

    var body: some View {
        let today = Day(at: .now)
        Grid(horizontalSpacing: 12) {
            GridRow {
                now(today)
                week(today)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func now(_ today: Day) -> some View {
        let chance = weather.days.first { $0.day == today }?.precipitationChance.map { Int(($0 * 100).rounded()) }
        return Panel(padding: 14, snow: 1) {
            WeatherGlyph(sky: Sky(weather.current.conditionCode), isDay: weather.current.daylight ?? true, size: 54)
            HStack(alignment: .top, spacing: 3) {
                Text("\(Int(weather.current.temperature.rounded()))").font(.viola(38, .medium, .largeTitle)).contentTransition(.numericText())
                Text("°C").font(.small).padding(.top, 7)
            }
            .padding(.top, 2)
            Text(Sky.words(weather.current.conditionCode) + (chance.map { " · \($0)% chance of precipitation today" } ?? "")).font(.small).foregroundStyle(Look.quiet).fixedSize(
                horizontal: false, vertical: true)
            Spacer(minLength: 10)
            Menu {
                Picker(
                    "City",
                    selection: Binding {
                        person.city
                    } set: {
                        person.choose($0)
                    }
                ) { ForEach(City.allCases, id: \.self) { Text($0.rawValue) } }
            } label: {
                HStack(spacing: 7) {
                    Image(systemName: "mappin.and.ellipse").font(.system(size: 12)).foregroundStyle(Look.quiet)
                    Text(person.city.rawValue).font(.small).foregroundStyle(.white)
                    Image(systemName: "chevron.down").font(.system(size: 9, weight: .semibold)).foregroundStyle(Look.quiet)
                }
                .frame(minHeight: 30).contentShape(.rect)
            }
            TimelineView(.periodic(from: .now, by: 15)) { time in
                HStack(spacing: 7) {
                    Image(systemName: "calendar").font(.system(size: 12)).foregroundStyle(Look.quiet)
                    Text("\(Text(Clock.shortDay(time.date)).foregroundStyle(Look.quiet)) \(Text(Clock.time(time.date)).foregroundStyle(.white))")
                }
                .font(.small).lineLimit(1).minimumScaleFactor(0.8)
            }
        }
        .frame(maxHeight: .infinity)
    }

    private func week(_ today: Day) -> some View {
        Panel(padding: 14, snow: 2) {
            Text("\(person.city.rawValue) Weekly Weather").font(.viola(13, .semibold, .footnote)).lineLimit(1).minimumScaleFactor(0.75)
            Spacer(minLength: 8)
            VStack(spacing: 7) {
                ForEach(weather.days.prefix(7)) { day in
                    let isToday = day.day == today
                    let name = isToday ? "Today" : day.day.map { Clock.weekday($0.start) } ?? ""
                    HStack(spacing: 0) {
                        Text(name).foregroundStyle(isToday ? Look.cream : Look.quiet).frame(maxWidth: .infinity, alignment: .leading)
                        WeatherGlyph(sky: Sky(day.conditionCode), size: 20)
                        Text(
                            "\(Text("\(Int(day.temperatureMax.rounded()))°").foregroundStyle(.white)) \(Text("\(Int(day.temperatureMin.rounded()))°").foregroundStyle(Look.faint))"
                        ).frame(maxWidth: .infinity, alignment: .trailing)
                    }
                    .font(.small).lineLimit(1).minimumScaleFactor(0.7)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(name), \(Sky.words(day.conditionCode)), \(Int(day.temperatureMax.rounded())) to \(Int(day.temperatureMin.rounded())) degrees")
                }
            }
            Spacer(minLength: 0)
            // Apple asks for its name and this link wherever its weather is shown.
            if let legal = weather.attribution?.legal, legal.hasPrefix("https://"), let link = URL(string: legal) {
                Link(destination: link) { Label("Weather", systemImage: "apple.logo").labelStyle(TightLabel()).font(.system(size: 9)) }
                    .foregroundStyle(Look.faint).frame(maxWidth: .infinity, alignment: .trailing).padding(.top, 6)
            }
        }
        .frame(maxHeight: .infinity)
    }
}

/// Today's four numbers.
struct NumberTiles: View {
    var stats: DashboardStats

    var body: some View {
        Grid(horizontalSpacing: 12, verticalSpacing: 12) {
            GridRow {
                tile("Today's designs", stats.designsToday, Look.design, 0)
                tile("Today's reels", stats.reelsToday, Look.reel, 1)
            }
            GridRow {
                tile("Designs completed", stats.designsDone, Look.done, 2)
                tile("Reels completed", stats.reelsDone, Look.done, 0)
            }
        }
    }

    private func tile(_ name: String, _ count: Int, _ color: Color, _ place: Int) -> some View { NumberTile(name: name, count: count, color: color, place: place) }
}

private struct NumberTile: View {
    var name: String
    var count: Int
    var color: Color
    var place: Int
    @Environment(\.isWinter) private var isWinter

    var body: some View {
        Panel(padding: 14, snow: place, fill: isWinter ? nil : AnyShapeStyle(color.opacity(0.08)), line: isWinter ? nil : color.opacity(0.25)) {
            VStack(spacing: 4) {
                Text("\(count)").font(.viola(36, .bold, .largeTitle)).foregroundStyle(isWinter ? Winter.text : .white).contentTransition(.numericText())
                Text(name.uppercased()).font(.viola(11, .medium, .caption2)).tracking(0.6).foregroundStyle(isWinter ? Winter.quiet : Look.quiet).lineLimit(1).minimumScaleFactor(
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
    var place: Int
    var showsPeople: Bool
    var open: (WorkspaceTask) -> Void

    var body: some View {
        Panel(padding: 14, snow: place, line: isToday ? Look.gold.opacity(0.75) : nil) {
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
        @Environment(\.isWinter) private var isWinter

        var body: some View {
            let kind = task.workType?.kind ?? .other
            Button(action: open) {
                HStack(spacing: 12) {
                    Logo(address: task.client?.mainLogoUrl, name: task.clientName, size: 34)
                    VStack(alignment: .leading, spacing: 5) {
                        Words(task.clientName).font(.viola(14, .semibold, .subheadline)).strikethrough(task.isDone).foregroundStyle(task.isDone ? Look.quiet : .white).lineLimit(1)
                        if showsPeople, !task.people.isEmpty {
                            HStack(spacing: 7) {
                                Faces(people: task.people.map { ($0.name, $0.avatarUrl) }, size: 24)
                                if task.people.count == 1 { Words(task.people[0].name).font(.note).foregroundStyle(Look.quiet).lineLimit(1) }
                            }
                        }
                    }
                    Spacer(minLength: 0)
                    if task.isDone { Image(systemName: "checkmark.circle.fill").font(.system(size: 19)).foregroundStyle(Look.done).accessibilityLabel("Done") }
                    Image(systemName: kind.icon).font(.system(size: 14)).foregroundStyle(kind.color).frame(width: 32, height: 32)
                        .background(kind.color.opacity(0.12), in: .circle).overlay { Circle().strokeBorder(kind.color.opacity(0.35)) }.accessibilityLabel(
                            task.workType?.shownName ?? "Task")
                }
                .padding(.horizontal, 12).padding(.vertical, 11)
                .background(isWinter ? Color.black.opacity(0.2) : Color(hex: 0x1D1D1D), in: .rect(cornerRadius: 16))
                .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(.white.opacity(0.06)) }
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
