import SwiftUI
import WorkspaceCore

/// The person's own day at the fingerprint clock. In Sorani, so it reads from the right.
struct AttendanceCard: View {
    var attendance: Attendance?

    var body: some View {
        Panel {
            HStack(spacing: 12) {
                Image(systemName: "touchid").font(.system(size: 24)).foregroundStyle(Look.onCream).frame(width: 48, height: 48).background(Look.cream, in: .circle).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(AttendanceWords.headline(attendance)).font(.title)
                    if let day = Day(attendance?.date) { Text(AttendanceWords.day(day)).font(.note).foregroundStyle(Look.quiet) }
                }
            }
            if let attendance, attendance.state == .ready {
                HStack(spacing: 10) {
                    mark(AttendanceWords.arrival, attendance.arrival, Look.done)
                    mark(AttendanceWords.departure, attendance.departure, Look.late)
                }
                .padding(.top, 14)
                Label("\(AttendanceWords.shift): \(AttendanceWords.from) – \(AttendanceWords.until)", systemImage: "clock").labelStyle(TightLabel()).font(.note).foregroundStyle(Look.quiet).padding(.top, 10)
            }
        }
        .environment(\.layoutDirection, .rightToLeft)
    }

    private func mark(_ name: String, _ time: String?, _ color: Color) -> some View {
        Inset {
            Text(name).font(.note).foregroundStyle(Look.quiet)
            Text(AttendanceWords.time(time)).font(.title).foregroundStyle(time == nil ? Look.quiet : color)
        }
        .accessibilityElement(children: .combine)
    }
}

extension Sky {
    func icon(_ daylight: Bool) -> String {
        switch self {
        case .clear: daylight ? "sun.max.fill" : "moon.stars.fill"
        case .partlyCloudy: daylight ? "cloud.sun.fill" : "cloud.moon.fill"
        case .cloudy: "cloud.fill"
        case .fog: "cloud.fog.fill"
        case .drizzle: "cloud.drizzle.fill"
        case .rain: "cloud.rain.fill"
        case .thunder: "cloud.bolt.rain.fill"
        case .snow: "cloud.snow.fill"
        case .wind: "wind"
        }
    }
}

struct WeatherCard: View {
    var weather: Weather
    @Environment(SignedIn.self) private var person

    var body: some View {
        @Bindable var person = person
        let today = Day(at: .now)
        let chance = weather.days.first { $0.day == today }?.precipitationChance.map { Int(($0 * 100).rounded()) } ?? 0
        Panel {
            HStack(spacing: 14) {
                Image(systemName: Sky(weather.current.conditionCode).icon(weather.current.daylight ?? true)).symbolRenderingMode(.multicolor).font(.system(size: 36)).accessibilityHidden(true)
                Text("\(Int(weather.current.temperature.rounded()))°").font(.viola(42, .semibold, .largeTitle)).contentTransition(.numericText())
                VStack(alignment: .leading, spacing: 2) {
                    Text(Sky.words(weather.current.conditionCode)).font(.strong).lineLimit(2)
                    Text(chance > 0 ? "\(chance)% chance of rain" : "No rain today").font(.small).foregroundStyle(Look.quiet)
                }
                Spacer(minLength: 0)
                Menu {
                    Picker("City", selection: $person.city) { ForEach(City.allCases, id: \.self) { Text($0.rawValue).tag($0) } }
                } label: {
                    HStack(spacing: 4) { Text(person.city.rawValue); Image(systemName: "chevron.down").imageScale(.small) }
                        .font(.small).foregroundStyle(.white).padding(.horizontal, 12).padding(.vertical, 8).background(Look.inset, in: .capsule)
                }
                .onChange(of: person.city) { person.weather.refreshSoon() }
            }
            HStack(spacing: 0) { ForEach(weather.days.prefix(7)) { forecast($0, isToday: $0.day == today).frame(maxWidth: .infinity) } }.padding(.top, 16)
            // Apple asks for its name and this link wherever its weather is shown.
            if let legal = weather.attribution?.legal, legal.hasPrefix("https://"), let link = URL(string: legal) {
                Link(destination: link) { Label("Weather", systemImage: "apple.logo").labelStyle(TightLabel()).font(.system(size: 11)) }
                    .foregroundStyle(Look.faint).frame(maxWidth: .infinity, alignment: .trailing).padding(.top, 12)
            }
        }
    }

    private func forecast(_ day: Weather.DayForecast, isToday: Bool) -> some View {
        let name = isToday ? "Today" : day.day.map { Clock.weekday($0.start) } ?? ""
        return VStack(spacing: 6) {
            Text(name).font(.small).foregroundStyle(isToday ? Look.cream : Look.quiet)
            Image(systemName: Sky(day.conditionCode).icon(true)).symbolRenderingMode(.multicolor).font(.system(size: 17)).frame(height: 22)
            Text("\(Int(day.temperatureMax.rounded()))°").font(.small)
            Text("\(Int(day.temperatureMin.rounded()))°").font(.small).foregroundStyle(Look.faint)
        }
        .lineLimit(1).minimumScaleFactor(0.7)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(name), \(Sky.words(day.conditionCode)), \(Int(day.temperatureMax.rounded())) to \(Int(day.temperatureMin.rounded())) degrees")
    }
}
