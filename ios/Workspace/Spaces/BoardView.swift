import SwiftUI
import WorkspaceCore

/// A board that is moved with one finger and made bigger with two.
struct BoardView: View {
    var id: Int
    var name: String
    @Environment(SignedIn.self) private var person
    @State private var model: BoardModel?

    var body: some View {
        Group { if let model { Board(model: model, name: name) } else { Color.clear } }
            .task(id: person.moves(of: ["space-content"])) {
                if model == nil { model = BoardModel(id: id, person: person) }
                if let model, model.pull == nil { await model.refresh() }
            }
            .navigationTitle(model?.board?.space.name ?? name).navigationBarTitleDisplayMode(.inline)
    }
}

private struct Board: View {
    @Bindable var model: BoardModel
    var name: String
    @Environment(SignedIn.self) private var person
    @State private var opened: Opened?
    @State private var cutting: SpaceBoard.Wire?
    /// How the board was seen when two fingers came down.
    @State private var pinch: SpaceMap.Look?
    @State private var pan: CGSize?

    enum Opened: Identifiable {
        case card(Int), task(Int?), library, writer
        var id: String {
            switch self {
            case .card(let id): "card-\(id)";
            case .task(let id): "task-\(id ?? 0)";
            case .library: "library";
            case .writer: "writer"
            }
        }
    }

    var body: some View {
        GeometryReader { room in
            ZStack(alignment: .topLeading) {
                Dots(look: model.look).contentShape(.rect)
                    .onTapGesture(coordinateSpace: .named("board")) { point in
                        if model.held != nil { model.held = nil } else if model.board?.canEdit == true { cutting = model.wire(at: point) }
                    }
                Wires(model: model).allowsHitTesting(false)
                ForEach(model.cards) { card in
                    if isSeen(card, in: room.size) { CardBox(model: model, card: card) { opened = card.kind == .task ? .task(card.id) : .card(card.id) } }
                }
                if model.board == nil {
                    waiting.frame(width: room.size.width, height: room.size.height)
                } else if model.cards.isEmpty {
                    Quiet(
                        icon: "square.on.square.dashed", title: "This space is ready",
                        words: model.board?.canEdit == true ? "Add text, files or links, then join them to a task." : "No ideas here yet."
                    ).frame(width: room.size.width, height: room.size.height).allowsHitTesting(false)
                }
            }
            .frame(width: room.size.width, height: room.size.height).clipped()
            .coordinateSpace(.named("board"))
            .gesture(panning).simultaneousGesture(zooming)
            .onChange(of: room.size, initial: true) { model.room = SpaceMap.Size(width: room.size.width, height: room.size.height) }
        }
        .ignoresSafeArea(edges: .bottom)
        .overlay(alignment: .bottom) { controls }
        .overlay(alignment: .top) { if model.held != nil { hint } }
        .toolbar {
            if model.board?.canEdit == true {
                ToolbarItem(placement: .topBarTrailing) { Button("Undo", systemImage: "arrow.uturn.backward") { model.play(back: true) }.disabled(!model.canUndo) }
                ToolbarItem(placement: .topBarTrailing) { Button("Redo", systemImage: "arrow.uturn.forward") { model.play(back: false) }.disabled(!model.canRedo) }
            }
        }
        .sheet(item: $opened) { one in
            switch one {
            case .card(let id): if let card = model.board?.card(id) { CardSheet(model: model, card: card) }
            case .task(let card): if let board = model.board { SpaceTaskSheet(model: model, board: board, card: card.flatMap(board.card)) }
            case .library: PieceList(model: model)
            case .writer: SpaceWriter(model: model)
            }
        }
        .confirmationDialog(
            "Cut this line?",
            isPresented: Binding {
                cutting != nil
            } set: {
                if !$0 { cutting = nil }
            }, titleVisibility: .visible, presenting: cutting
        ) { wire in Button("Cut the line", role: .destructive) { model.cut(wire) } }
    }

    private func isSeen(_ card: SpaceCard, in size: CGSize) -> Bool {
        let look = model.look, x = Double(card.place.x) * look.zoom + look.x, y = Double(card.place.y) * look.zoom + look.y
        return x + 330 * look.zoom > -40 && x - 60 * look.zoom < size.width + 40 && y + model.height(card.id) * look.zoom > -40 && y < size.height + 40
    }

    private var waiting: some View {
        Group {
            if let problem = model.remote.error {
                Quiet(icon: "wifi.slash", title: "This could not be loaded", words: problem, retry: model.remote.refreshSoon)
            } else {
                ProgressView().controlSize(.large)
            }
        }
    }

    private var panning: some Gesture {
        DragGesture(minimumDistance: 4).onChanged { drag in
            guard pinch == nil else { return }
            let last = pan ?? .zero
            model.look.x += drag.translation.width - last.width
            model.look.y += drag.translation.height - last.height
            pan = drag.translation
        }
        .onEnded { drag in
            guard pan != nil else { return }
            pan = nil
            // It glides on for a moment, as every list on the phone does.
            let far = CGSize(width: drag.predictedEndTranslation.width - drag.translation.width, height: drag.predictedEndTranslation.height - drag.translation.height)
            withAnimation(.smooth(duration: 0.5)) {
                model.look.x += far.width * 0.6; model.look.y += far.height * 0.6
            }
            model.keepLook()
        }
    }
    private var zooming: some Gesture {
        MagnifyGesture(minimumScaleDelta: 0.01).onChanged { fingers in
            let start = pinch ?? model.look
            if pinch == nil { (pinch, pan) = (start, nil) }
            let point = (Double(fingers.startLocation.x), Double(fingers.startLocation.y))
            model.look = start.pinched(by: fingers.magnification, from: point, to: point)
        }
        .onEnded { _ in
            pinch = nil; model.keepLook()
        }
    }

    private var hint: some View {
        HStack(spacing: 12) {
            Text("Press the card to join").font(.strong); Button("Cancel") { model.held = nil }.foregroundStyle(Look.cream)
        }
        .font(.strong).padding(.horizontal, 18).frame(height: 44).glassEffect(.regular, in: .capsule).padding(.top, 10).transition(.move(edge: .top).combined(with: .opacity))
    }

    private var controls: some View {
        HStack(spacing: 4) {
            if model.board?.canEdit == true {
                Menu("Add", systemImage: "plus") {
                    if model.board?.canCreateTask == true { Button("Calendar task", systemImage: "calendar.badge.plus") { opened = .task(nil) } }
                    ForEach([SpaceCard.Kind.text, .note, .comment, .list, .reference], id: \.self) { kind in Button(kind.title, systemImage: kind.icon) { add(kind) } }
                    Button("From the library", systemImage: "books.vertical") { opened = .library }
                    if person.access.canOpen(.assistant) { Button("Write with Viola AI", systemImage: "sparkles") { opened = .writer } }
                }
                .foregroundStyle(Look.onCream).frame(width: 46, height: 46).background(Look.cream, in: .circle)
                Button("Arrange", systemImage: "rectangle.grid.2x2") { model.arrange() }.frame(width: 46, height: 46).disabled(model.isBusy)
            }
            Button("Smaller", systemImage: "minus") { model.zoom(by: 1 / 1.3) }.frame(width: 42, height: 46)
            Button {
                model.fit()
            } label: {
                Text("\(Int((model.look.zoom * 100).rounded()))%").font(.small).monospacedDigit().contentTransition(.numericText())
            }.frame(width: 48, height: 46).accessibilityLabel("See everything")
            Button("Bigger", systemImage: "plus.magnifyingglass") { model.zoom(by: 1.3) }.frame(width: 42, height: 46)
        }
        .labelStyle(.iconOnly).font(.system(size: 17, weight: .medium)).foregroundStyle(.white).buttonStyle(.plain)
        .padding(8).glassEffect(.regular.interactive(), in: .capsule).padding(.bottom, 14)
    }

    private func add(_ kind: SpaceCard.Kind) {
        let place = model.middle, before = Set(model.board?.cards.map(\.id) ?? [])
        Task {
            guard await model.send(nil, { [id = model.id] in try await person.workspace.addCard(kind, at: place, in: id) }) else { return }
            if let new = model.board?.cards.first(where: { !before.contains($0.id) }) { opened = .card(new.id) }
        }
    }
}

extension SpaceCard.Kind {
    var icon: String {
        switch self {
        case .text: "textformat";
        case .note: "note.text";
        case .comment: "bubble.left";
        case .list: "list.bullet";
        case .reference: "photo";
        case .link: "link";
        case .file: "doc";
        case .task: "calendar"
        }
    }
}

/// The points behind the board. They move and grow with it.
private struct Dots: View {
    var look: SpaceMap.Look
    var body: some View {
        Canvas { canvas, size in
            var step = 36 * look.zoom
            while step < 18 { step *= 2 }
            let startX = look.x.truncatingRemainder(dividingBy: step), startY = look.y.truncatingRemainder(dividingBy: step)
            var points = Path()
            for x in stride(from: startX - step, to: size.width + step, by: step) {
                for y in stride(from: startY - step, to: size.height + step, by: step) { points.addEllipse(in: CGRect(x: x - 0.9, y: y - 0.9, width: 1.8, height: 1.8)) }
            }
            canvas.fill(points, with: .color(.white.opacity(0.13)))
        }
        .background(.black.opacity(0.25))
    }
}

private struct Wires: View {
    var model: BoardModel
    var body: some View {
        Canvas { canvas, _ in
            let look = model.look, places = Dictionary(uniqueKeysWithValues: model.cards.map { ($0.id, $0.place) })
            func path(_ curve: SpaceMap.Curve) -> Path {
                func at(_ x: Double, _ y: Double) -> CGPoint { CGPoint(x: x * look.zoom + look.x, y: y * look.zoom + look.y) }
                return Path {
                    $0.move(to: at(curve.x1, curve.y1)); $0.addCurve(to: at(curve.x4, curve.y4), control1: at(curve.x2, curve.y2), control2: at(curve.x3, curve.y3))
                }
            }
            for wire in model.wires {
                guard let from = places[wire.from], let to = places[wire.to] else { continue }
                let line = path(SpaceMap.Curve(from: from, to: to)), colour = Color(bio: wire.colour), isLit = model.glowing == wire.id
                if isLit { canvas.stroke(line, with: .color(colour.opacity(0.35)), style: StrokeStyle(lineWidth: 9, lineCap: .round)) }
                canvas.stroke(line, with: .color(colour.opacity(isLit ? 1 : 0.75)), style: StrokeStyle(lineWidth: max(1.4, 2.4 * min(1, look.zoom)), lineCap: .round))
            }
            if let pull = model.pull, let from = places[pull.from.card] {
                var curve = SpaceMap.Curve(from: from, to: from)
                let isLeft = pull.from.side == .left
                (curve.x1, curve.y1) = (Double(from.x) + (isLeft ? -32 : 292), Double(from.y) + 65)
                (curve.x4, curve.y4) = (pull.x, pull.y)
                let bend = max(40, abs(curve.x4 - curve.x1) * 0.45) * (isLeft ? -1 : 1)
                (curve.x2, curve.y2, curve.x3, curve.y3) = (curve.x1 + bend, curve.y1, curve.x4 - bend, curve.y4)
                canvas.stroke(path(curve), with: .color(Look.cream), style: StrokeStyle(lineWidth: 2.2, lineCap: .round, dash: [7, 6]))
            }
        }
        .accessibilityHidden(true)
    }
}

/// A card with a handle on both sides.
private struct CardBox: View {
    var model: BoardModel
    var card: SpaceCard
    var open: () -> Void
    @State private var start: SpacePoint?

    var body: some View {
        let look = model.look, canEdit = model.board?.canEdit == true, isTarget = model.held.map { $0.card != card.id } ?? false
        CardFace(model: model, card: card)
            .frame(width: SpaceMap.cardWidth).fixedSize(horizontal: false, vertical: true)
            .background(Look.raised, in: .rect(cornerRadius: 16))
            .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(isTarget ? Look.cream : model.held?.card == card.id ? Look.gold : Look.line, lineWidth: isTarget ? 1.6 : 1) }
            .onGeometryChange(for: Double.self) {
                $0.size.height
            } action: {
                model.heights[card.id] = $0
            }
            .contentShape(.rect(cornerRadius: 16))
            .onTapGesture { if let held = model.held { model.join(held, with: card.id) } else { open() } }
            .gesture(moving, including: canEdit && model.held == nil ? .all : .subviews)
            .overlay(alignment: .topLeading) { if canEdit { handle(.left).offset(x: -47, y: 50) } }
            .overlay(alignment: .topTrailing) { if canEdit { handle(.right).offset(x: 47, y: 50) } }
            .scaleEffect(look.zoom, anchor: .topLeading)
            .offset(x: Double(card.place.x) * look.zoom + look.x, y: Double(card.place.y) * look.zoom + look.y)
            .zIndex(start == nil ? 0 : 1)
            .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton).accessibilityAction(.default, open)
    }

    /// A finger that rests a moment lifts the card. Without that the board moves, so a full board can still be moved.
    private var moving: some Gesture {
        LongPressGesture(minimumDuration: 0.18).sequenced(before: DragGesture(minimumDistance: 0, coordinateSpace: .named("board")))
            .onChanged { value in
                guard case .second(true, let drag) = value else { return }
                if start == nil { start = card.place; UIImpactFeedbackGenerator(style: .light).impactOccurred() }
                guard let drag, let start else { return }
                model.drag(card.id, to: SpacePoint(Double(start.x) + drag.translation.width / model.look.zoom, Double(start.y) + drag.translation.height / model.look.zoom))
            }
            .onEnded { _ in
                guard let from = start else { return }
                start = nil
                model.drop(card, from: from)
            }
    }

    private func handle(_ side: BoardModel.Side) -> some View {
        let hold = BoardModel.Hold(card: card.id, side: side)
        return Image(systemName: card.kind.icon).font(.system(size: 12, weight: .medium)).foregroundStyle(model.held == hold ? Look.onCream : .white).frame(width: 30, height: 30)
            .background(model.held == hold ? Look.cream : Look.raised, in: .circle).overlay { Circle().strokeBorder(Color(bio: card.colour).opacity(0.8), lineWidth: 1.4) }
            .padding(7).contentShape(.circle)
            .onTapGesture { if let held = model.held, held.card != card.id { model.join(held, with: card.id) } else { model.held = model.held == hold ? nil : hold } }
            .highPriorityGesture(
                DragGesture(minimumDistance: 5, coordinateSpace: .named("board")).onChanged { drag in
                    let point = model.look.board(drag.location.x, drag.location.y)
                    (model.held, model.pull) = (nil, (hold, point.x, point.y))
                }
                .onEnded { drag in
                    let point = model.look.board(drag.location.x, drag.location.y)
                    model.pull = nil
                    if let other = model.card(at: point.x, point.y, not: card.id) { model.join(hold, with: other) }
                }
            )
            .accessibilityLabel("Join \(card.name)").accessibilityAddTraits(.isButton)
    }
}

/// A picture on a card. It fills its place.
struct AssetPicture: View {
    var address: String
    @State private var picture: UIImage?
    var body: some View {
        Look.inset.frame(maxWidth: .infinity).overlay { if let picture { Image(uiImage: picture).resizable().scaledToFill().transition(.opacity) } }.clipped()
            .animation(.smooth, value: picture == nil).task(id: address) { picture = await Pictures.shared.picture(address, side: 600) }
    }
}

/// What a card shows on the board.
private struct CardFace: View {
    var model: BoardModel
    var card: SpaceCard

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if card.kind == .task {
                if let task = model.board?.tasks.first(where: { $0.id == card.task }) { taskFace(task) }
            } else {
                HStack(spacing: 8) {
                    Image(systemName: card.kind.icon).font(.system(size: 13)).foregroundStyle(Color(bio: card.colour)); Words(card.name).font(.strong).lineLimit(1);
                    Spacer(minLength: 0)
                }
                if card.kind.isWritten {
                    if let text = card.content, !text.isEmpty {
                        Text(text.boardText).font(.note).foregroundStyle(.white.opacity(0.86)).lineLimit(14).multilineTextAlignment(text.readsFromRight ? .trailing : .leading)
                            .frame(maxWidth: .infinity, alignment: text.readsFromRight ? .trailing : .leading)
                    } else {
                        Text("Empty").font(.note).foregroundStyle(Look.faint)
                    }
                } else {
                    reference
                }
            }
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
    }

    private var reference: some View {
        VStack(alignment: .leading, spacing: 8) {
            let pictures = card.assets.filter(\.isPicture)
            if !pictures.isEmpty {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: pictures.count == 1 ? 1 : 2), spacing: 6) {
                    ForEach(pictures.prefix(4)) { one in AssetPicture(address: one.url).frame(height: pictures.count == 1 ? 150 : 82).clipShape(.rect(cornerRadius: 9)) }
                }
            }
            if let name = card.fileName { Label(name, systemImage: "doc").font(.small).lineLimit(1) }
            if let link = card.content, !link.isEmpty { Label(link, systemImage: "link").font(.small).lineLimit(1) }
            ForEach(card.assets.filter { !$0.isPicture }.prefix(4)) { one in
                Label(one.name, systemImage: one.isVideo ? "play.rectangle" : one.isFile ? "doc" : "link").font(.small).lineLimit(1)
            }
            if card.assets.count > 8 { Text("and more").font(.small).foregroundStyle(Look.faint) }
            if card.assets.isEmpty, card.fileName == nil, card.content?.isEmpty != false { Text("Add files or links").font(.note).foregroundStyle(Look.faint) }
        }
        .foregroundStyle(Look.quiet)
    }

    private func taskFace(_ task: SpaceTask) -> some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 10) {
                Logo(address: task.client?.logo, name: task.client?.name ?? "Client", size: 34);
                VStack(alignment: .leading, spacing: 1) {
                    Words(task.client?.name ?? "Client").font(.strong).lineLimit(1); Text(task.typeName).font(.small).foregroundStyle(Look.quiet)
                }
            }
            HStack(spacing: 8) {
                Portrait(address: task.user?.photo, name: task.user?.name ?? "?", size: 22); Words(task.user?.name ?? "Nobody yet").font(.small).lineLimit(1); Spacer();
                if let day = task.day { Text(Clock.shortDay(day.start)).font(.small).foregroundStyle(Look.cream) }
            }
        }
    }
}

extension String {
    /// Bold and leaning words as the website writes them: **so** and *so*.
    var boardText: AttributedString { (try? AttributedString(markdown: self, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(self) }
}
