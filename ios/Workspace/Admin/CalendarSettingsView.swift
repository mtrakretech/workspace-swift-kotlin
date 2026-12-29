import SwiftUI
import WorkspaceCore

/// Calendar settings: its words and its colours, on the website and on both phones.
struct CalendarSettingsView: View {
    @Environment(SignedIn.self) private var person
    @State private var page: CalendarSettingsPage?
    @State private var saved: [String: String] = [:]
    @State private var problem: String?
    @State private var isBusy = false
    @State private var isResetting = false

    var body: some View {
        Form {
            if let problem { Label(problem, systemImage: "exclamationmark.circle").font(.note).foregroundStyle(Look.late) }
            if let page {
                Section {
                    CalendarSample(values: page.values).listRowInsets(EdgeInsets()).listRowBackground(Color.clear)
                } footer: {
                    Text("Colours of the days show in the apps too. The others are the website's.")
                }
                Section("Words") {
                    ForEach(page.words) { one in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(one.title).font(.small).foregroundStyle(Look.quiet); TextField(page.standard[one.id] ?? "", text: value(one.id).limited(to: 255))
                        }.accessibilityElement(children: .contain)
                    }
                }
                ForEach(page.colours) { group in
                    Section(group.id) {
                        ForEach(group.items) { one in ColourRow(title: one.title, colour: value(one.id)) }
                        if group.items.contains(where: { $0.id == "calendar_weekday_bg_color" }) {
                            VStack(alignment: .leading) {
                                Text("Weekday background \(page.opacity)%");
                                Slider(
                                    value: Binding {
                                        Double(page.opacity)
                                    } set: {
                                        self.page?.opacity = Int($0)
                                    }, in: 0 ... 100, step: 1
                                ).tint(Look.gold)
                            }
                        }
                    }
                }
                Section {
                    Button("Go back to the usual look", role: .destructive) { isResetting = true }
                } footer: {
                    Text("Nothing changes for others until you press Save.")
                }
            } else if problem == nil {
                ProgressView().frame(maxWidth: .infinity)
            }
        }
        .font(.text).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
        .navigationTitle("Calendar settings").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .confirmationAction) { if isBusy { ProgressView() } else { Button("Save") { save() }.disabled(page == nil || page?.values == saved) } } }
        .confirmationDialog("Use the usual words and colours?", isPresented: $isResetting, titleVisibility: .visible) {
            Button("Use the usual look", role: .destructive) { if let standard = page?.standard { withAnimation { page?.values = standard } } }
        }
        .task { if page == nil { do { page = try await person.workspace.calendarSettings(); saved = page?.values ?? [:] } catch { problem = error.localizedDescription } } }
    }

    private func value(_ key: String) -> Binding<String> {
        Binding {
            page?.values[key] ?? ""
        } set: {
            page?.values[key] = $0
        }
    }

    private func save() {
        guard let values = page?.values else { return }
        if values.contains(where: { $0.key.contains("color") && !CalendarSettingsPage.isColour($0.value) }) { problem = "One of the colours is not complete."; return }
        if page?.words.contains(where: { values[$0.id]?.trimmingCharacters(in: .whitespaces).isEmpty != false }) == true { problem = "A word can't be empty."; return }
        (isBusy, problem) = (true, nil)
        Task {
            if await person.change("The calendar has its new look.", { try await person.workspace.saveCalendarSettings(values, old: saved) }) {
                saved = values; await person.calendar.refresh()
            }
            isBusy = false
        }
    }
}

/// A small month with the chosen colours.
private struct CalendarSample: View {
    var values: [String: String]
    private func colour(_ key: String) -> Color { Color(bio: values[key] ?? "#000000") }

    var body: some View {
        VStack(spacing: 8) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text("12").font(.viola(24, .medium, .title2)).foregroundStyle(colour("calendar_month_number_color"))
                Text("December").font(.title).foregroundStyle(colour("calendar_month_name_color"))
                Text("2026").font(.note).foregroundStyle(colour("calendar_year_color"))
                Spacer()
                Text(values["calendar_add_task_text"] ?? "").font(.small).foregroundStyle(colour("calendar_action_button_text_color")).padding(.horizontal, 10).frame(height: 28)
                    .background(colour("calendar_action_button_bg_color"), in: .capsule)
            }
            .padding(12).background(colour("calendar_header_bg_color"), in: .rect(cornerRadius: 14)).overlay {
                RoundedRectangle(cornerRadius: 14).strokeBorder(colour("calendar_header_border_color"))
            }
            HStack(spacing: 4) {
                ForEach(Array(["day_color_prepare", "day_color_post", "day_color_production", "day_color_cgi", ""].enumerated()), id: \.offset) { place, key in
                    VStack(spacing: 6) {
                        Text("\(place + 7)").font(.small).foregroundStyle(colour(place == 1 ? "calendar_today_badge_text_color" : "calendar_date_badge_text_color")).frame(
                            width: 24, height: 24
                        ).background(colour(place == 1 ? "calendar_today_badge_bg_color" : "calendar_date_badge_bg_color"), in: .circle)
                        RoundedRectangle(cornerRadius: 6).fill(key.isEmpty ? .clear : colour(key)).frame(height: 26)
                    }
                    .padding(5).frame(maxWidth: .infinity).background(colour(place == 1 ? "calendar_today_bg_color" : "calendar_day_bg_color"), in: .rect(cornerRadius: 9))
                }
            }
            .padding(6).background(colour("calendar_grid_bg_color"), in: .rect(cornerRadius: 14))
        }
        .accessibilityHidden(true)
    }
}
