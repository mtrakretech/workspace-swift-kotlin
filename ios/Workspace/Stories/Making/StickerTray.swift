import CoreLocation
import MapKit
import SwiftUI
import WorkspaceCore

/// Widgets, badges and emojis for a story. Also used to change a poll, a question, a countdown, a place or a link.
struct StickerTray: View {
    enum Page: String, Hashable {
        case mention, poll, question, countdown, weather, place, link
        var title: String {
            switch self {
            case .mention: "Mention";
            case .poll: "Poll";
            case .question: "Question";
            case .countdown: "Countdown";
            case .weather: "Weather";
            case .place: "Location";
            case .link: "Link"
            }
        }
    }
    enum Part: Hashable { case widgets, badges, emojis }
    var model: StoryEditorModel
    @Environment(\.dismiss) private var dismiss
    @State private var path: [Page] = []
    @State private var part = Part.widgets
    @State private var move = "beat"

    var body: some View {
        if let page = model.changing.flatMap({ Page(rawValue: $0.sticker.type) }) {
            NavigationStack { form(page).toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } } }
                .presentationDetents([.large])
        } else {
            NavigationStack(path: $path) {
                ScrollView {
                    VStack(spacing: 18) {
                        if model.canAdd {
                            Choices(all: [(.widgets, "Widgets"), (.badges, "Stickers"), (.emojis, "Emojis")], chosen: $part)
                            switch part {
                            case .widgets: widgets;
                            case .badges: badges;
                            case .emojis: emojis
                            }
                        } else {
                            Quiet(icon: "square.on.square", title: "This story is full", words: "It already has 20 stickers. Remove one first.")
                        }
                    }
                    .padding(.horizontal, 18).padding(.bottom, 24)
                }
                .navigationTitle("Stickers").navigationBarTitleDisplayMode(.inline).navigationDestination(for: Page.self, destination: form)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark", role: .close) { dismiss() } } }
            }
            .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
        }
    }

    private var widgets: some View {
        let time = Date.now.formatted(
            Date.FormatStyle(locale: Locale(identifier: "en_GB"), calendar: ErbilTime.calendar, timeZone: ErbilTime.zone).hour(.twoDigits(amPM: .omitted)).minute(.twoDigits))
        return LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 10)], spacing: 10) {
            widget("Location", "mappin.and.ellipse") { path = [.place] }
            widget("Mention", "at") { path = [.mention] }
            widget("Poll", "chart.bar.fill") { path = [.poll] }
            widget("Question", "questionmark.bubble") { path = [.question] }
            widget("Countdown", "hourglass") { path = [.countdown] }
            widget("Link", "link") { path = [.link] }
            widget("Weather", "cloud.sun") { path = [.weather] }
            widget("Today", "calendar") { model.add(.init("date", Day(at: .now).description)) }
            widget(time, "clock") { model.add(.init("time", time)) }
        }
    }
    private func widget(_ name: String, _ icon: String, press: @escaping () -> Void) -> some View {
        Button(action: press) {
            VStack(spacing: 9) {
                Image(systemName: icon).font(.system(size: 22, weight: .medium)).foregroundStyle(Look.cream).frame(height: 26); Text(name).font(.note)
            }.frame(maxWidth: .infinity, minHeight: 84).background(Look.inset, in: .rect(cornerRadius: 18))
        }.buttonStyle(.press)
    }
    private var badges: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
            ForEach(StoryExtras.badges, id: \.text) { badge in
                let one = StoryExtras.Sticker("badge", badge.text, move: badge.move, look: badge.look)
                Button {
                    model.add(one)
                } label: {
                    StickerView(sticker: one, unit: 15).frame(maxWidth: .infinity, minHeight: 66).background(Look.inset, in: .rect(cornerRadius: 18))
                }.buttonStyle(.press).accessibilityLabel("Add \(badge.text)")
            }
        }
    }
    private var emojis: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("They move like this. Tap one on the story to change it.").font(.note).foregroundStyle(Look.quiet)
            Choices(all: [("", "Still")] + StoryExtras.moves.map { ($0, $0.capitalized) }, chosen: $move)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 48), spacing: 6)], spacing: 6) {
                ForEach(StoryExtras.emojis, id: \.self) { emoji in
                    Button {
                        model.add(.init("emoji", emoji, move: move.isEmpty ? nil : move))
                    } label: {
                        Text(emoji).font(.system(size: 32)).frame(maxWidth: .infinity, minHeight: 48)
                    }.buttonStyle(.press).accessibilityLabel("Add \(emoji)")
                }
            }
        }
    }

    private func form(_ page: Page) -> some View { StickerForm(page: page, model: model).navigationTitle(page.title).navigationBarTitleDisplayMode(.inline) }
}

private struct StickerForm: View {
    var page: StickerTray.Page
    var model: StoryEditorModel
    @Environment(SignedIn.self) private var person
    @State private var text = ""
    @State private var address = ""
    @State private var options = ["", ""]
    @State private var until = Date.now.addingTimeInterval(25 * 3600)
    @State private var search = ""
    @State private var problem: String?
    @State private var busy: String?

    var body: some View {
        Group {
            switch page {
            case .place: PlacePicker(before: model.changing?.sticker) { name, place in model.add(.init("place", name, lat: place.latitude, lng: place.longitude)) }
            case .mention:
                List {
                    let found = StoryTags.matching(search, model.people)
                    if found.isEmpty { Text(model.people.isEmpty ? "Nobody to mention yet" : "No matches").foregroundStyle(Look.quiet) }
                    ForEach(found) { one in
                        Button {
                            model.add(.init("mention", one.name, user: one.id))
                        } label: {
                            HStack(spacing: 12) {
                                Portrait(address: one.avatar, name: one.name, size: 38); Words(one.name)
                            }
                        }.foregroundStyle(.white)
                    }
                }
                .searchable(text: $search, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search the team")
            default:
                Form {
                    fields; if let problem { Text(problem).foregroundStyle(Look.late) }
                }.scrollDismissesKeyboard(.interactively)
            }
        }
        .font(.text)
        .toolbar {
            if ![.place, .mention, .weather].contains(page) {
                ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark", role: .confirm, action: done).disabled(page == .poll && chosen.count < 2) }
            }
        }
        .onAppear {
            guard let before = model.changing?.sticker else { return }
            (text, address) = (before.text, before.url ?? "")
            if before.options.count > 1 { options = before.options }
            if let time = ErbilTime.moment(before.until) { until = time }
        }
    }
    private var chosen: [String] { options.map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty } }

    @ViewBuilder private var fields: some View {
        switch page {
        case .poll:
            Section { TextField("Ask a question, or leave it empty", text: $text.limited(to: 120)) }
            Section("Answers") {
                ForEach(options.indices, id: \.self) { place in TextField("Answer \(place + 1)", text: $options.row(place, or: "").limited(to: 40)) }
                if options.count < 4 { Button("Add an answer", systemImage: "plus") { options.append("") } }
            }
        case .question:
            Section {
                TextField("Ask me a question", text: $text.limited(to: 120))
            } footer: {
                Text("Only you see the answers.")
            }
        case .countdown:
            Section { TextField("What are you waiting for?", text: $text.limited(to: 60)) }
            Section { DatePicker("Ends", selection: $until, in: Date.now...).environment(\.timeZone, ErbilTime.zone) }
        case .link:
            Section {
                TextField("example.com", text: $address.limited(to: 500)).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
            } header: {
                Text("Web address")
            }
            Section {
                TextField("Words on the sticker", text: $text.limited(to: 60))
            } footer: {
                Text("Without words it shows the address.")
            }
        case .weather:
            Section {
                ForEach(City.allCases, id: \.self) { city in
                    Button {
                        weather(city)
                    } label: {
                        HStack {
                            Text(city.rawValue); Spacer(); if busy == city.rawValue { ProgressView() }
                        }
                    }.foregroundStyle(.white).disabled(busy != nil)
                }
            } footer: {
                Text("The story keeps the weather of this moment.")
            }
        case .place, .mention: EmptyView()
        }
    }
    private func done() {
        let words = text.trimmingCharacters(in: .whitespacesAndNewlines)
        switch page {
        case .poll: model.add(.init("poll", words, options: chosen))
        case .question: model.add(.init("question", words.isEmpty ? "Ask me a question" : words))
        case .countdown: if until > .now { model.add(.init("countdown", words, until: until)) } else { problem = "Choose a time that is still to come." }
        case .link:
            guard let url = webAddress(address), let host = url.host() else { problem = "This is not a web address."; return }
            model.add(.init("link", words.isEmpty ? String(host.replacing(#/^www\./#, with: "").prefix(60)) : words, url: url.absoluteString))
        default: break
        }
    }
    private func weather(_ city: City) {
        (busy, problem) = (city.rawValue, nil)
        Task {
            do {
                let now = try await person.workspace.weather(in: city).current;
                model.add(.init("weather", city.rawValue, temp: Int(now.temperature.rounded()), icon: skyEmoji(now.conditionCode, isDay: now.daylight != false)))
            } catch { problem = "The weather is not available now. Try again later." }
            busy = nil
        }
    }
}

/// Move the map under the pin, or search. The name on the story can be anything.
private struct PlacePicker: View {
    var before: StoryExtras.Sticker?
    var choose: (String, CLLocationCoordinate2D) -> Void
    @Environment(SignedIn.self) private var person
    @State private var camera: MapCameraPosition = .region(
        MKCoordinateRegion(center: CLLocationCoordinate2D(latitude: 36.1911, longitude: 44.0092), latitudinalMeters: 6000, longitudinalMeters: 6000))
    @State private var middle = CLLocationCoordinate2D(latitude: 36.1911, longitude: 44.0092)
    @State private var words = ""
    @State private var name = ""
    @State private var isTyped = false
    @State private var found: [StoryPlace]?
    @State private var problem: String?
    @State private var isBusy = false
    @AppStorage("viola-story-place") private var last = ""

    var body: some View {
        Map(position: $camera) { UserAnnotation() }
            .mapControls { MapCompass() }
            .onMapCameraChange(frequency: .onEnd) { middle = $0.region.center }
            .overlay {
                Image(systemName: "mappin").font(.system(size: 38, weight: .bold)).foregroundStyle(Color(hex: 0xED4956)).shadow(radius: 3).offset(y: -19).allowsHitTesting(false)
            }
            .overlay(alignment: .bottomTrailing) { Button("My position", systemImage: "location.fill", action: locate).modifier(CameraKnob()).padding(14) }
            .overlay(alignment: .top) {
                if let found { results(found) }
            }
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 10) {
                    if let problem { Message(text: problem, isProblem: true) }
                    Field(label: "Name on the story") {
                        TextField("Leave empty for the name of this point", text: $name.limited(to: 60)).onChange(of: name) { isTyped = !name.isEmpty }
                    }
                    MainButton(title: "Add this place", icon: "mappin", isBusy: isBusy, action: done)
                }
                .padding(16).background(Look.night)
            }
            .searchable(text: $words, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search for a place")
            .onSubmit(of: .search) { run { found = try await person.workspace.storyPlaces(words.trimmingCharacters(in: .whitespaces)) } }
            .onChange(of: words) { if words.isEmpty { found = nil } }
            .onAppear {
                if let before, before.type == "place", let lat = before.lat, let lng = before.lng {
                    name = before.text; look(at: lat, lng, 900)
                } else {
                    let parts = last.split(separator: ",").compactMap { Double($0) }
                    if parts.count == 2 { look(at: parts[0], parts[1], 4000) }
                }
            }
    }
    private func look(at lat: Double, _ lng: Double, _ meters: Double) {
        middle = CLLocationCoordinate2D(latitude: lat, longitude: lng)
        withAnimation(.smooth) { camera = .region(MKCoordinateRegion(center: middle, latitudinalMeters: meters, longitudinalMeters: meters)) }
    }
    private func results(_ places: [StoryPlace]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            if places.isEmpty { Text("Nothing found. Try another name, or move the map.").font(.note).padding(14) }
            ForEach(0 ..< min(6, places.count), id: \.self) { number in
                Button {
                    show(places[number])
                } label: {
                    row(places[number])
                }.buttonStyle(.press)
            }
        }
        .background(Look.raised, in: .rect(cornerRadius: 18)).padding(12)
    }
    private func row(_ place: StoryPlace) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Words(place.name).font(.strong)
            if let about = place.about, !about.isEmpty { Text(about).font(.small).foregroundStyle(Look.quiet).lineLimit(1) }
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 14).padding(.vertical, 10).contentShape(.rect)
    }
    private func show(_ place: StoryPlace) { (found, name) = (nil, place.name); look(at: place.lat, place.lng, 900) }
    private func locate() {
        run {
            CLLocationManager().requestWhenInUseAuthorization()
            for try await update in CLLocationUpdate.liveUpdates() {
                if update.authorizationDenied { throw Trouble("Your position is not available. Allow it in Settings, or move the map.") }
                if let place = update.location?.coordinate { look(at: place.latitude, place.longitude, 700); return }
            }
        }
    }
    private func done() {
        run {
            var label = name.trimmingCharacters(in: .whitespaces)
            if label.isEmpty { label = try await person.workspace.storyPlace(lat: middle.latitude, lng: middle.longitude)?.name ?? "" }
            guard !label.isEmpty else { throw Trouble("This point has no name. Type one.") }
            last = "\(middle.latitude),\(middle.longitude)"
            choose(String(label.prefix(60)), middle)
        }
    }
    private func run(_ work: @escaping () async throws -> Void) {
        guard !isBusy else { return }
        (isBusy, problem) = (true, nil)
        Task {
            do { try await work() } catch is CancellationError {} catch { problem = error.localizedDescription }; isBusy = false
        }
    }
}
