import SwiftUI
import WorkspaceCore

/// The team's conversation with the manager: what people wrote, and their requests for time off or a missing punch.
struct TalkView: View {
    @Environment(SignedIn.self) private var person
    @State private var chat: [StaffChat.Message] = []
    @State private var members: [StaffChat.Member] = []
    @State private var requests: [TimeRequest] = []
    @State private var isReviewer = false
    @State private var hasOlderChat = false
    @State private var pages = 1
    @State private var page = 1
    @State private var isReady = false
    @State private var problem: String?
    @State private var text = ""
    @State private var isSending = false
    @State private var isAsking = false
    @State private var opened: TimeRequest?

    var body: some View {
        let timeline = TalkEntry.timeline(chat, requests)
        ScrollView {
            LazyVStack(spacing: 10) {
                if hasOlderChat || page < pages { Button("Older messages") { Task { await older() } }.font(.strong).buttonStyle(.glass).padding(.vertical, 8) }
                ForEach(Array(timeline.enumerated()), id: \.element.id) { index, entry in
                    let day = Day(at: entry.at)
                    if index == 0 || Day(at: timeline[index - 1].at) != day {
                        Text(ActivityLogView.name(of: day)).font(.small).foregroundStyle(Look.quiet).padding(.horizontal, 12).padding(.vertical, 5).background(
                            Look.inset, in: .capsule
                        ).padding(.top, 8)
                    }
                    switch entry {
                    case .message(let one): bubble(one)
                    case .request(let one):
                        RequestCard(
                            one: one, avatar: members.first { $0.id == one.userId }?.avatar, canDecide: isReviewer && one.userId != person.account.id, open: { opened = one }
                        ) { await decide(one, $0) }
                    }
                }
                if isReady, timeline.isEmpty {
                    Quiet(icon: "bubble.left.and.bubble.right", title: "Nothing here yet", words: "Write to the team, or ask for time off.").padding(.top, 80)
                }
                if !isReady {
                    if let problem {
                        Quiet(icon: "wifi.slash", title: "The conversation could not be loaded", words: problem) { Task { await load() } }
                    } else {
                        ProgressView().controlSize(.large).frame(minHeight: 300)
                    }
                }
            }
            .padding(.horizontal, 14).padding(.vertical, 10).frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.bottom).scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom) { composer }
        .navigationTitle("Talk with Manager").navigationBarTitleDisplayMode(.inline)
        .task(id: person.moves(of: ["attendance"])) {
            while !Task.isCancelled {
                await load()
                try? await Task.sleep(for: .seconds(15))
            }
        }
        .sheet(isPresented: $isAsking) { AskSheet { await load() } }
        .sheet(item: $opened) { RequestSheet(one: $0) }
    }

    private var composer: some View {
        GlassEffectContainer(spacing: 8) {
            HStack(alignment: .bottom, spacing: 8) {
                Button("New request", systemImage: "calendar.badge.plus") { isAsking = true }.labelStyle(.iconOnly).font(.system(size: 19)).foregroundStyle(Look.cream).frame(
                    width: 50, height: 50
                ).contentShape(.circle).buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
                WriteField(prompt: "Write to the team…", text: $text, isBusy: isSending) { Task { await send() } }
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 8)
    }

    private func bubble(_ one: StaffChat.Message) -> some View {
        let isMine = one.userId == person.account.id
        return HStack(alignment: .bottom, spacing: 8) {
            if isMine { Spacer(minLength: 50) } else { Portrait(address: one.avatar, name: one.name, size: 32) }
            VStack(alignment: .leading, spacing: 3) {
                if !isMine { Words(one.name).font(.small).foregroundStyle(Look.cream) }
                Words(one.body).font(.text).textSelection(.enabled)
                Text(Clock.time(one.created)).font(.viola(10, .regular, .caption2)).foregroundStyle(isMine ? Look.onCream.opacity(0.6) : Look.faint).frame(
                    maxWidth: .infinity, alignment: .trailing)
            }
            .fixedSize(horizontal: false, vertical: true)
            .foregroundStyle(isMine ? Look.onCream : .white).padding(.horizontal, 14).padding(.vertical, 10).background(
                isMine ? Look.cream : Look.raised, in: .rect(cornerRadius: 20))
            if !isMine { Spacer(minLength: 40) }
        }
    }

    private func load() async {
        do {
            async let talk = person.workspace.staffChat()
            async let asked = person.workspace.timeRequests()
            let (fresh, first) = try await (talk, asked)
            merge(fresh.messages)
            merge(first.list)
            if !isReady { hasOlderChat = fresh.hasOlder }
            if !fresh.members.isEmpty { members = fresh.members }
            (isReviewer, pages, isReady, problem) = (first.reviewer, first.pages, true, nil)
        } catch is CancellationError {} catch { if !Task.isCancelled { problem = error.localizedDescription } }
    }

    private func merge(_ new: [StaffChat.Message]) {
        let ids = Set(new.map(\.id))
        chat = chat.filter { !ids.contains($0.id) } + new
    }

    private func merge(_ new: [TimeRequest]) {
        let ids = Set(new.map(\.id))
        requests = requests.filter { !ids.contains($0.id) } + new
    }

    private func older() async {
        do {
            if hasOlderChat, let first = chat.map(\.id).min() {
                let more = try await person.workspace.staffChat(before: first)
                merge(more.messages)
                hasOlderChat = more.hasOlder
            }
            if page < pages {
                merge(try await person.workspace.timeRequests(page: page + 1).list)
                page += 1
            }
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }

    private func send() async {
        let words = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !words.isEmpty, !isSending else { return }
        isSending = true
        defer { isSending = false }
        do {
            try await person.workspace.write(toStaff: String(words.prefix(2000)))
            text = ""
            await load()
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }

    private func decide(_ one: TimeRequest, _ approve: Bool) async {
        do {
            try await person.workspace.decide(request: one.id, approve: approve)
            person.tell(approve ? "Accepted." : "Declined.")
        } catch { person.tell(error.localizedDescription, isProblem: true) }
        await load()
    }
}

/// One line to write in, with its send button. Every conversation in the app uses it.
struct WriteField: View {
    var prompt: String
    @Binding var text: String
    var isBusy = false
    var send: () -> Void

    var body: some View {
        let isEmpty = text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        HStack(alignment: .bottom, spacing: 6) {
            TextField(prompt, text: $text, axis: .vertical).sided(like: text).lineLimit(1 ... 5).font(.text).padding(.leading, 18).padding(.vertical, 14)
            Button(action: send) {
                ZStack { if isBusy { ProgressView().tint(Look.onCream) } else { Image(systemName: "arrow.up").font(.system(size: 16, weight: .bold)) } }
                    .foregroundStyle(isEmpty ? Look.quiet : Look.onCream).frame(width: 38, height: 38).background(
                        isEmpty ? AnyShapeStyle(Look.inset) : AnyShapeStyle(Look.cream), in: .circle)
            }
            .buttonStyle(.press).disabled(isEmpty || isBusy).padding(6).accessibilityLabel("Send")
        }
        .glassEffect(.regular, in: .rect(cornerRadius: 25)).animation(.smooth(duration: 0.2), value: isEmpty)
    }
}

private struct RequestCard: View {
    var one: TimeRequest
    var avatar: String?
    var canDecide: Bool
    var open: () -> Void
    var decide: (Bool) async -> Void
    @State private var isBusy = false

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Portrait(address: avatar, name: one.name, size: 32)
            Panel(padding: 14, radius: 20, line: one.isOpen ? Look.cream.opacity(0.35) : nil) {
                Button(action: open) {
                    VStack(alignment: .leading, spacing: 6) {
                        Words(one.name).font(.small).foregroundStyle(Look.cream)
                        Paragraph(one.kind.title).font(.strong)
                        Label(when, systemImage: one.kind == .timeOff ? "calendar" : "clock").labelStyle(TightLabel()).font(.note).foregroundStyle(Look.quiet)
                        if one.hasPhoto {
                            SitePicture(path: Workspace.proofPath(one.id), side: 260).frame(maxWidth: .infinity).frame(height: 170).background(Look.inset).clipShape(
                                .rect(cornerRadius: 14))
                        }
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain).foregroundStyle(.white)
                foot.padding(.top, 10)
            }
        }
    }

    private var when: String {
        if let punch = one.punch { return "\(Clock.shortDay(punch)), \(Clock.time(punch))" }
        func name(_ text: String) -> String { Day(text).map { Clock.shortDay($0.start) } ?? text }
        return one.endDate.map { $0 == one.startDate ? name($0) : "\(name(one.startDate)) to \(name($0))" } ?? name(one.startDate)
    }

    @ViewBuilder private var foot: some View {
        switch one.status {
        case .pending, .recording:
            if canDecide {
                HStack(spacing: 8) {
                    small(one.status == .recording ? "Record it again" : "Accept", one.status == .recording ? "arrow.clockwise" : "checkmark", Look.done, true)
                    if one.status == .pending { small("Decline", "xmark", Look.late, false) }
                }
            } else {
                Label(one.status == .recording ? "The punch is being recorded" : "Waits for the manager", systemImage: "hourglass").labelStyle(TightLabel()).font(.small)
                    .foregroundStyle(Look.cream)
            }
        case .conflict:
            VStack(alignment: .leading, spacing: 8) {
                Text("The clock did not take this punch. Look at the punches of that day first.").font(.small).foregroundStyle(Look.late)
                if canDecide { small("Decline", "xmark", Look.late, false) }
            }
        case .approved:
            HStack(spacing: 8) {
                if let who = one.approval {
                    Portrait(address: who.avatar, name: who.name, size: 24)
                    Text("Accepted by \(who.name)\(who.time.map { ", \(Clock.shortDay($0)) \(Clock.time($0))" } ?? "")").lineLimit(2)
                } else {
                    Label("Accepted", systemImage: "checkmark").labelStyle(TightLabel())
                }
            }
            .font(.small).foregroundStyle(Look.done)
        case .declined: Label("Declined", systemImage: "xmark").labelStyle(TightLabel()).font(.small).foregroundStyle(Look.late)
        }
    }

    private func small(_ title: String, _ icon: String, _ tint: Color, _ approve: Bool) -> some View {
        Button {
            Task {
                isBusy = true; await decide(approve); isBusy = false
            }
        } label: {
            Label(title, systemImage: icon).labelStyle(TightLabel()).font(.strong).foregroundStyle(tint).frame(maxWidth: .infinity, minHeight: 40).background(
                tint.opacity(0.13), in: .capsule)
        }
        .buttonStyle(.press).disabled(isBusy)
    }
}

/// One request with its photo and what was written about it.
private struct RequestSheet: View {
    var one: TimeRequest
    @Environment(SignedIn.self) private var person
    @State private var thread: RequestThread?
    @State private var problem: String?
    @State private var text = ""
    @State private var isSending = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    Paragraph(one.kind.title).font(.title)
                    if one.hasPhoto { SitePicture(path: Workspace.proofPath(one.id), side: 700).frame(maxWidth: .infinity).clipShape(.rect(cornerRadius: 18)) }
                    if let thread {
                        ForEach(thread.messages) { message in
                            Inset {
                                Words(message.name).font(.small).foregroundStyle(Look.cream)
                                Paragraph(message.body).font(.text).textSelection(.enabled)
                            }
                        }
                    } else if let problem {
                        Message(text: problem, isProblem: true)
                    } else {
                        ProgressView().frame(maxWidth: .infinity, minHeight: 80)
                    }
                }
                .padding(18)
            }
            .safeAreaInset(edge: .bottom) { WriteField(prompt: "Answer…", text: $text, isBusy: isSending) { Task { await send() } }.padding(14) }
            .navigationTitle(one.name).navigationBarTitleDisplayMode(.inline)
        }
        .presentationDetents([.medium, .large]).presentationDragIndicator(.visible)
        .task { await load() }
    }

    private func load() async { do { thread = try await person.workspace.requestThread(one.id) } catch { problem = error.localizedDescription } }

    private func send() async {
        isSending = true
        defer { isSending = false }
        do {
            try await person.workspace.answer(request: one.id, text.trimmingCharacters(in: .whitespacesAndNewlines))
            text = ""
            await load()
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}

/// Asks for time off, or for a punch outside the office with a photo taken now.
private struct AskSheet: View {
    var sent: () async -> Void
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var kind = TimeRequest.Kind.timeOff
    @State private var first = Day(at: .now)
    @State private var last = Day(at: .now)
    @State private var note = ""
    @State private var photo: UIImage?
    @State private var isTaking = false
    @State private var isBusy = false
    @State private var problem: String?

    var body: some View {
        FittedSheet {
            Text("New request").font(.heading)
            if let problem { Message(text: problem, isProblem: true) }
            VStack(spacing: 8) {
                ForEach(TimeRequest.Kind.offered, id: \.self) { one in
                    let isOn = kind == one
                    Button {
                        withAnimation(.snappy(duration: 0.25)) { kind = one }
                    } label: {
                        HStack {
                            Image(systemName: isOn ? "checkmark.circle.fill" : "circle").foregroundStyle(isOn ? Look.cream : Look.faint); Paragraph(one.title).font(.strong)
                        }
                        .padding(.horizontal, 16).frame(minHeight: 50).background(isOn ? Look.cream.opacity(0.12) : Look.inset, in: .rect(cornerRadius: 16)).overlay {
                            RoundedRectangle(cornerRadius: 16).strokeBorder(isOn ? Look.cream.opacity(0.5) : .clear)
                        }
                    }
                    .buttonStyle(.press).foregroundStyle(.white).accessibilityAddTraits(isOn ? .isSelected : [])
                }
            }
            if kind == .timeOff {
                HStack(spacing: 12) {
                    day("First day", $first).onChange(of: first) { if last < first { last = first } }
                    day("Last day", $last, from: first)
                }
            } else {
                Button {
                    if UIImagePickerController.isSourceTypeAvailable(.camera) { isTaking = true } else { problem = "This phone has no camera." }
                } label: {
                    ZStack {
                        RoundedRectangle(cornerRadius: 18).fill(Look.inset)
                        if let photo {
                            Image(uiImage: photo).resizable().scaledToFill()
                        } else {
                            VStack(spacing: 8) {
                                Image(systemName: "camera").font(.system(size: 26)).foregroundStyle(Look.cream);
                                Text("Take a photo as proof").font(.note).foregroundStyle(Look.quiet)
                            }
                        }
                    }
                    .frame(height: 180).clipShape(.rect(cornerRadius: 18))
                }
                .buttonStyle(.press)
            }
            Field(label: "Note") { TextField("Say why", text: $note, axis: .vertical).sided(like: note).lineLimit(1 ... 4).padding(.vertical, 14) }
            MainButton(title: "Send request", icon: "paperplane", isBusy: isBusy) { Task { await send() } }.disabled(
                note.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || (kind.needsPhoto && photo == nil))
        }
        .fullScreenCover(isPresented: $isTaking) {
            CameraView { picture in
                isTaking = false; if let picture { photo = picture }
            }.ignoresSafeArea()
        }
    }

    private func day(_ name: String, _ value: Binding<Day>, from: Day? = nil) -> some View {
        Field(label: name) {
            DatePicker(
                name,
                selection: Binding {
                    value.wrappedValue.start
                } set: {
                    value.wrappedValue = Day(at: $0)
                }, in: (from ?? Day(at: .now)).start..., displayedComponents: .date
            ).labelsHidden().environment(\.timeZone, ErbilTime.zone).frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private func send() async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            let picture = photo.flatMap { $0.fitted(1600).jpegData(compressionQuality: 0.85) }
            try await person.workspace.askForTime(kind, from: first, until: last, note: note.trimmingCharacters(in: .whitespacesAndNewlines), photo: picture)
            person.tell("Your request is sent.")
            dismiss()
            await sent()
        } catch { problem = error.localizedDescription }
    }
}

extension UIImage {
    /// The same picture with its longer side at most this long, and upright.
    func fitted(_ side: CGFloat) -> UIImage {
        let share = min(1, side / max(size.width, size.height)), room = CGSize(width: size.width * share, height: size.height * share)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: room, format: format).image { _ in draw(in: CGRect(origin: .zero, size: room)) }
    }
}
