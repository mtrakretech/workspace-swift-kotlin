import PhotosUI
import SwiftUI
import WorkspaceCore

/// The steps before a person is in: sign in, a new account with its code and photo, and a forgotten password.
@Observable
final class StartModel {
    enum Step: String { case welcome, signIn, signUp, signUpCode, forgot, forgotCode }

    private(set) var step: Step
    var name = ""
    var email = ""
    var password = ""
    var repeated = ""
    var code = ""
    private(set) var photo: UIImage?
    private(set) var isBusy = false
    private(set) var problem: String?
    private(set) var notice: String?
    @ObservationIgnored private let app: AppModel

    init(_ app: AppModel) {
        self.app = app
        step = app.hasUsedAccount ? .signIn : .welcome
    }

    func go(_ next: Step) {
        step = next
        (problem, notice, code) = (nil, nil, "")
        if next == .signIn || next == .forgot { repeated = "" }
        // The new password of a forgotten one is a different password.
        if next == .forgot { password = "" }
    }

    func back() {
        switch step {
        case .welcome, .signIn: break
        case .signUp, .forgot: go(.signIn)
        case .signUpCode: go(.signUp)
        case .forgotCode: go(.forgot)
        }
    }

    func signIn() async {
        await run(missing: email.contains("@") && !password.isEmpty ? nil : "Enter your email and password.") {
            try await app.signIn(email: email, password: password)
            password = ""
        }
    }

    func signUp() async {
        let missing: String? =
            if photo == nil { "Choose a profile photo to continue." } else if name.isEmpty || !email.contains("@") || password.isEmpty {
                "Fill in your name, email and password."
            } else if password != repeated { "The two passwords are not the same." } else { nil }
        await run(missing: missing) {
            try await app.workspace.signUp(name: name, email: email, password: password)
            go(.signUpCode)
        }
    }

    func sendCodeAgain() async {
        await run(missing: nil) {
            try await app.workspace.signUp(name: name, email: email, password: password)
            code = ""
            notice = "A new code is on its way to \(email)."
        }
    }

    func confirmSignUp() async {
        await run(missing: code.count == 4 ? nil : "Enter the four digits from the email.") {
            guard let data = photo?.jpegData(compressionQuality: 0.9) else { return }
            try await app.workspace.confirmSignUp(code: code, photo: data)
            (password, repeated) = ("", "")
            await app.checkNow()
        }
    }

    func forgot() async {
        await run(missing: email.contains("@") ? nil : "Enter your email.") {
            try await app.workspace.startRecovery(email: email)
            go(.forgotCode)
        }
    }

    func reset() async {
        let missing: String? =
            if code.count != 4 { "Enter the four digits from the email." } else if password.isEmpty { "Choose a new password." } else if password != repeated {
                "The two passwords are not the same."
            } else { nil }
        await run(missing: missing) {
            try await app.workspace.resetPassword(code: code, password: password)
            password = ""
            go(.signIn)
            notice = "Your password is changed. Sign in with the new one."
        }
    }

    /// The middle square of the chosen picture, at most 1080 points wide.
    func choose(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let picture = UIImage(data: data), picture.size.width > 0 else {
            problem = "This picture could not be opened. Try another one."
            return
        }
        let side = min(1080, min(picture.size.width, picture.size.height))
        let scale = side / min(picture.size.width, picture.size.height)
        let size = CGSize(width: picture.size.width * scale, height: picture.size.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        photo = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            picture.draw(in: CGRect(origin: CGPoint(x: (side - size.width) / 2, y: (side - size.height) / 2), size: size))
        }
        problem = nil
    }

    private func run(missing: String?, _ work: () async throws -> Void) async {
        guard !isBusy else { return }
        (problem, notice) = (missing, nil)
        guard missing == nil else { return }
        isBusy = true
        defer { isBusy = false }
        do { try await work() } catch is CancellationError {} catch { problem = error.localizedDescription }
    }
}

struct StartView: View {
    var notice: String?
    @Environment(AppModel.self) private var app
    @State private var model: StartModel?

    var body: some View {
        ZStack {
            Glow()
            if let model {
                if model.step == .welcome { WelcomeView(model: model).transition(.opacity) } else { StartForm(model: model, notice: notice).transition(.opacity) }
            }
        }
        .animation(.smooth(duration: 0.3), value: model?.step)
        .onAppear { if model == nil { model = StartModel(app) } }
        #if DEBUG
        .task { await Demo.tour { if let step = StartModel.Step(rawValue: $0) { model?.go(step) } } }
        #endif
    }
}

/// A soft cream light that wanders behind the first screens.
private struct Glow: View {
    @State private var moves = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        GeometryReader { place in
            Circle().fill(RadialGradient(colors: [Look.cream.opacity(0.1), .clear], center: .center, startRadius: 0, endRadius: place.size.width * 0.8))
                .frame(width: place.size.width * 1.6).position(x: place.size.width * (moves ? 0.85 : 0.15), y: place.size.height * (moves ? 0.28 : 0.06))
        }
        .ignoresSafeArea().accessibilityHidden(true)
        .onAppear { if !still { withAnimation(.easeInOut(duration: 13).repeatForever(autoreverses: true)) { moves = true } } }
    }
}

struct StartForm: View {
    @Bindable var model: StartModel
    var notice: String?
    @State private var chosen: PhotosPickerItem?
    @FocusState private var focus: Place?
    enum Place { case name, email, password, repeated, code }

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                brand
                VStack(spacing: 8) {
                    if let title = heading.title { Text(title).font(.viola(29, .semibold, .largeTitle)).tracking(-0.6) }
                    Text(heading.words).font(.note).foregroundStyle(Color(hex: 0xA5A8B2))
                }
                .multilineTextAlignment(.center)
                if let problem = model.problem {
                    Message(text: problem, isProblem: true)
                } else if let good = model.notice ?? (model.step == .signIn ? notice : nil) {
                    Message(text: good, isProblem: false)
                }
                fields
            }
            .padding(24).frame(maxWidth: 440).frame(maxWidth: .infinity)
            .id(model.step).modifier(Entering())
        }
        // In the middle while there is room, as on the website.
        .defaultScrollAnchor(.center, for: .alignment)
        .safeAreaInset(edge: .top, alignment: .leading) {
            if model.step != .signIn {
                Button("Back", systemImage: "chevron.left") { model.back() }.labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                    .padding(.horizontal, 20)
            }
        }
        .scrollDismissesKeyboard(.interactively).scrollBounceBehavior(.basedOnSize)
        .animation(.smooth(duration: 0.25), value: model.problem)
        .sensoryFeedback(.error, trigger: model.problem) { _, now in now != nil }
    }

    private var brand: some View {
        VStack(spacing: 10) {
            ViolaLogo().fill(Look.cream).frame(width: 44, height: 44)
            Text("VIOLA WORKSPACE").font(.viola(10, .semibold, .caption2)).tracking(2).foregroundStyle(Look.cream)
        }
        .padding(.bottom, 4).accessibilityElement(children: .ignore).accessibilityLabel("Viola Workspace")
    }

    private var heading: (title: String?, words: String) {
        switch model.step {
        case .welcome, .signIn: ("Sign in to Viola", "Sign in to continue to your workspace.")
        case .signUp: (nil, "Create an account to access your workspace.")
        case .signUpCode: ("Check your email", "We sent four digits to \(model.email).")
        case .forgot: ("Forgot your password?", "We send four digits to your email.")
        case .forgotCode: ("Choose a new password", "Enter the four digits from the email first.")
        }
    }

    private func act(_ work: @escaping () async -> Void) -> () -> Void {
        {
            focus = nil; Task { await work() }
        }
    }

    @ViewBuilder private var fields: some View {
        switch model.step {
        case .welcome, .signIn:
            emailField(.username, then: .password)
            secret("Password", $model.password, .password, .password, done: act(model.signIn))
            Button {
                model.go(.forgot)
            } label: {
                Text("Forgot password?").font(.viola(13, .regular, .footnote)).foregroundStyle(Color(hex: 0xB4B0BB)).frame(minHeight: 44).contentShape(.rect)
            }
            .frame(maxWidth: .infinity, alignment: .trailing).padding(.vertical, -14)
            MainButton(title: "Sign in", isBusy: model.isBusy, action: act(model.signIn))
            QuietButton(title: "Create an account", tint: Look.cream) { model.go(.signUp) }
        case .signUp:
            photoPicker
            Field(label: "Name", radius: 12) {
                TextField("First and last name", text: $model.name).textContentType(.name).focused($focus, equals: .name).submitLabel(.next).onSubmit { focus = .email }
            }
            emailField(.username, then: .password)
            secret("Password", $model.password, .newPassword, .password) { focus = .repeated }
            secret("Password again", $model.repeated, .newPassword, .repeated, done: act(model.signUp))
            MainButton(title: "Continue", isBusy: model.isBusy, action: act(model.signUp))
            QuietButton(title: "Back to sign in", tint: Look.cream) { model.go(.signIn) }
        case .signUpCode:
            CodeBoxes(code: $model.code).onChange(of: model.code) { if model.code.count == 4 { act(model.confirmSignUp)() } }
            MainButton(title: "Confirm", isBusy: model.isBusy, action: act(model.confirmSignUp))
            Button("Send a new code", action: act(model.sendCodeAgain)).font(.strong).foregroundStyle(Look.cream).frame(maxWidth: .infinity)
        case .forgot:
            emailField(.username, then: nil, done: act(model.forgot))
            MainButton(title: "Send the code", isBusy: model.isBusy, action: act(model.forgot))
        case .forgotCode:
            CodeBoxes(code: $model.code)
            secret("New password", $model.password, .newPassword, .password) { focus = .repeated }
            secret("New password again", $model.repeated, .newPassword, .repeated, done: act(model.reset))
            MainButton(title: "Change password", isBusy: model.isBusy, action: act(model.reset))
        }
    }

    private func emailField(_ type: UITextContentType, then next: Place?, done: @escaping () -> Void = {}) -> some View {
        Field(label: "Email", radius: 12) {
            TextField("you@example.com", text: $model.email).textContentType(type).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focus, equals: .email).submitLabel(next == nil ? .go : .next).onSubmit { if let next { focus = next } else { done() } }
        }
    }

    private func secret(_ label: String, _ text: Binding<String>, _ type: UITextContentType, _ place: Place, done: @escaping () -> Void) -> some View {
        Field(label: label, radius: 12) {
            SecretInput(text: text, prompt: label == "Password" ? "Enter your password" : "").textContentType(type).focused($focus, equals: place).submitLabel(.go).onSubmit(done)
        }
    }

    private var photoPicker: some View {
        let photo = model.photo
        return PhotosPicker(selection: $chosen, matching: .images) {
            PhotoCircle(photo: photo)
        }
        .accessibilityLabel("Profile photo").frame(maxWidth: .infinity)
        .onChange(of: chosen) { if let chosen { Task { await model.choose(chosen) } } }
    }
}

/// Rises into its place once, as the website's sign-in does.
private struct Entering: ViewModifier {
    @State private var isHere = false
    @Environment(\.accessibilityReduceMotion) private var isCalm

    func body(content: Content) -> some View {
        content.opacity(isHere ? 1 : 0).scaleEffect(isHere || isCalm ? 1 : 0.97).offset(y: isHere || isCalm ? 0 : 12)
            .onAppear { withAnimation(.timingCurve(0.16, 1, 0.3, 1, duration: 0.32)) { isHere = true } }
    }
}

extension EnvironmentValues {
    /// What a field is filled with. On a glass sheet the dark one of the screens looks like a hole.
    @Entry var fieldFill = Color(hex: 0x141517)
}

/// A field with its name above it, as on the website.
struct Field<Input: View>: View {
    var label: String
    var radius: CGFloat = 18
    @ViewBuilder var input: Input
    @Environment(\.fieldFill) private var fill

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(label).font(.small).foregroundStyle(Look.quiet)
            input.font(.text).padding(.horizontal, 16).frame(minHeight: 54).background(fill, in: .rect(cornerRadius: radius))
                .overlay { RoundedRectangle(cornerRadius: radius).strokeBorder(Look.line) }
        }
    }
}

struct SecretInput: View {
    @Binding var text: String
    var prompt = ""
    @State private var isShown = false

    var body: some View {
        HStack {
            Group { if isShown { TextField(prompt, text: $text) } else { SecureField(prompt, text: $text) } }.textInputAutocapitalization(.never).autocorrectionDisabled()
            Button(isShown ? "Hide password" : "Show password", systemImage: isShown ? "eye.slash" : "eye") { isShown.toggle() }.labelStyle(.iconOnly).foregroundStyle(Look.quiet)
        }
    }
}

struct Message: View {
    var text: String
    var isProblem: Bool

    var body: some View {
        let color = isProblem ? Look.late : Look.cream
        HStack(spacing: 10) {
            Image(systemName: isProblem ? "exclamationmark.circle" : "checkmark.circle").foregroundStyle(color)
            Paragraph(text).font(.note)
        }
        .padding(14).background(color.opacity(0.12), in: .rect(cornerRadius: 16)).transition(.opacity)
    }
}

/// A box for each digit over one field, so pasting and filling in from the email work.
struct CodeBoxes: View {
    @Binding var code: String
    var count = 4
    @FocusState private var isActive: Bool

    var body: some View {
        ZStack {
            TextField("", text: $code).keyboardType(.numberPad).textContentType(.oneTimeCode).focused($isActive).opacity(0.02).accessibilityLabel("Code of \(count) digits")
                .onChange(of: code) { code = String(code.filter(\.isNumber).prefix(count)) }
            HStack(spacing: count > 4 ? 8 : 12) {
                ForEach(0 ..< count, id: \.self) { place in
                    let digits = Array(code)
                    Text(place < digits.count ? String(digits[place]) : "").font(.hero).frame(maxWidth: .infinity, minHeight: count > 4 ? 58 : 72)
                        .background(Color(hex: 0x141517), in: .rect(cornerRadius: 20))
                        .overlay {
                            RoundedRectangle(cornerRadius: 20).strokeBorder(
                                place == digits.count && isActive ? Look.cream : Look.line, lineWidth: place == digits.count && isActive ? 2 : 1)
                        }
                }
            }
            .allowsHitTesting(false).accessibilityHidden(true)
        }
        .contentShape(.rect).onTapGesture { isActive = true }.onAppear { isActive = true }
    }
}

/// The account is made. It asks every five seconds and goes on by itself.
struct ApprovalView: View {
    var session: Session
    @Environment(AppModel.self) private var app

    var body: some View {
        VStack(spacing: 20) {
            Transfer(person: session.pendingUser, administrator: session.administrator)
            Rectangle().fill(.white.opacity(0.06)).frame(height: 1)
            VStack(spacing: 6) {
                Text("Waiting for approval").font(.viola(21, .semibold, .title2)).tracking(-0.4).accessibilityAddTraits(.isHeader)
                Text("Your email is verified. An administrator will review your account, and this opens by itself.").font(.note).foregroundStyle(Color(hex: 0xA5A8B2))
            }
            .multilineTextAlignment(.center)
            QuietButton(title: "Sign out", action: app.signOut)
        }
        .padding(.horizontal, 18).padding(.vertical, 24).background(Color(hex: 0x101418), in: .rect(cornerRadius: 20))
        .overlay { RoundedRectangle(cornerRadius: 20).strokeBorder(Color(hex: 0x2B3037)) }
        .modifier(Entering()).frame(maxWidth: 390).padding(24)
        #if DEBUG
        .task { await Demo.tour { _ in } }
        #endif
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                await app.checkNow()
            }
        }
    }
}

/// The new person and the administrator, with a light that runs round both photos and three signs that travel between them.
private struct Transfer: View {
    var person: PersonCard?
    var administrator: PersonCard?
    @Environment(\.accessibilityReduceMotion) private var still
    private static let side: CGFloat = 60
    private static let icons = ["message", "folder", "gearshape"]
    private static let ease = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.4, y: 0), endControlPoint: UnitPoint(x: 0.6, y: 1))

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            one(person, "Your account", "Viola New User")
            Color.clear.frame(width: 96, height: Self.side)
            one(administrator, "Viola", "Administrator")
        }
        .overlay(alignment: .top) {
            GeometryReader { place in
                let first = (place.size.width - 96) / 4
                let road = first ... place.size.width - first
                Path { path in
                    path.move(to: CGPoint(x: road.lowerBound + Self.side / 2, y: Self.side / 2)); path.addLine(to: CGPoint(x: road.upperBound - Self.side / 2, y: Self.side / 2))
                }
                .stroke(.white.opacity(0.15))
                TimelineView(.animation(paused: still)) { time in
                    let now = time.date.timeIntervalSinceReferenceDate
                    ZStack {
                        if still {
                            tile(Self.icons[1]).position(x: place.size.width / 2, y: Self.side / 2)
                        } else {
                            ForEach(0 ..< 2, id: \.self) { light(road, part: (now / 5 + Double($0) / 2).truncatingRemainder(dividingBy: 1)) }
                            ForEach(0 ..< 3, id: \.self) { index in
                                let part = (now / 4.8 + Double(index) / 3).truncatingRemainder(dividingBy: 1)
                                let start = place.size.width / 2 - 48
                                tile(Self.icons[index]).opacity(Self.between([(0, 0), (0.09, 1), (0.56, 1), (0.66, 0), (1, 0)], part))
                                    .position(x: start + 96 * Self.ease.value(at: min(1, part / 0.66)), y: Self.side / 2)
                            }
                        }
                    }
                }
            }
            .frame(height: Self.side).accessibilityHidden(true)
        }
        .frame(maxWidth: 460)
    }

    private func one(_ person: PersonCard?, _ other: String, _ role: String) -> some View {
        let name = person?.name.isEmpty == false ? person!.name : other
        return VStack(spacing: 6) {
            if role == "Administrator", person?.avatarUrl?.isEmpty != false {
                ViolaLogo().fill(Look.cream).frame(width: Self.side * 0.48, height: Self.side * 0.48).frame(width: Self.side, height: Self.side)
                    .background(Color(hex: 0x202425), in: .circle).overlay { Circle().strokeBorder(.white.opacity(0.11)) }.accessibilityHidden(true)
            } else {
                Portrait(address: person?.avatarUrl, name: name, size: Self.side, ring: .white.opacity(0.11)).accessibilityHidden(true)
            }
            Words(name).font(.strong).lineLimit(1)
            Text(role).font(.viola(11, .regular, .caption2)).foregroundStyle(Color(hex: 0x96949B))
        }
        .frame(maxWidth: .infinity).accessibilityElement(children: .combine)
    }

    private func tile(_ icon: String) -> some View {
        Image(systemName: icon).font(.system(size: 13)).foregroundStyle(Color(hex: 0xF4F2EC)).frame(width: 28, height: 28)
            .background(Color(hex: 0x141617), in: .rect(cornerRadius: 9)).overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(.white.opacity(0.14)) }
    }

    private func light(_ road: ClosedRange<CGFloat>, part: Double) -> some View {
        Trail(road: road, radius: Self.side / 2).trim(from: max(0, part - 0.052), to: part)
            .stroke(Look.cream, style: StrokeStyle(lineWidth: 2.5, lineCap: .round)).shadow(color: Look.cream.opacity(0.67), radius: 3)
            .opacity(Self.between([(0, 0), (0.1, 0.8), (0.76, 0.8), (0.9, 0.4), (1, 0)], part))
    }

    private static func between(_ steps: [(at: Double, value: Double)], _ part: Double) -> Double {
        guard let next = steps.firstIndex(where: { $0.at > part }), next > 0 else { return steps.last?.value ?? 0 }
        let (a, b) = (steps[next - 1], steps[next])
        return a.value + (b.value - a.value) * (part - a.at) / (b.at - a.at)
    }

    /// Once round the first photo, over to the second and once round that.
    private nonisolated struct Trail: Shape {
        var road: ClosedRange<CGFloat>
        var radius: CGFloat

        func path(in place: CGRect) -> Path {
            Path { path in
                path.addArc(center: CGPoint(x: road.lowerBound, y: radius), radius: radius, startAngle: .zero, endAngle: .degrees(-360), clockwise: true)
                path.addLine(to: CGPoint(x: road.upperBound - radius, y: radius))
                path.addArc(center: CGPoint(x: road.upperBound, y: radius), radius: radius, startAngle: .degrees(180), endAngle: .degrees(540), clockwise: false)
            }
        }
    }
}

/// Holds the card about a new version in a window of its own, over every sheet, story and keyboard. Nothing under it can be used.
@MainActor
final class UpdateCover {
    static let shared = UpdateCover()
    private var window: UIWindow?

    func show(_ isOut: Bool) {
        guard isOut else {
            window?.isHidden = true
            return window = nil
        }
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard window == nil, let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first else { return }
        scene.windows.forEach { $0.endEditing(true) }
        let cover = UIWindow(windowScene: scene), page = UIHostingController(rootView: UpdateView().font(.text).tint(Look.cream).preferredColorScheme(.dark))
        page.view.backgroundColor = .clear
        (cover.windowLevel, cover.rootViewController, cover.alpha) = (.alert + 1, page, 0)
        cover.makeKeyAndVisible()
        UIView.animate(withDuration: 0.3) { cover.alpha = 1 }
        window = cover
    }
}

/// A newer version is out: a card over the app. It stays until the new version is on the phone.
struct UpdateView: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        ZStack {
            Color.black.opacity(0.72).ignoresSafeArea()
            VStack(spacing: 10) {
                ViolaLogo().fill(Look.cream).frame(width: 64, height: 64).padding(.bottom, 10).accessibilityHidden(true)
                Text("Update Viola").font(.heading)
                Text("New version of the app is ready.").font(.text).foregroundStyle(Look.quiet).multilineTextAlignment(.center).padding(.bottom, 14)
                MainButton(title: "Update now", icon: "arrow.down.circle") {
                    if let link = URL(string: "itms-beta://beta.itunes.apple.com/v1/app/6838056416") {
                        // A phone without TestFlight cannot open that link, so it gets TestFlight first.
                        openURL(link) { isOpen in if !isOpen, let shop = URL(string: "https://apps.apple.com/app/testflight/id899247664") { openURL(shop) } }
                    }
                }
            }
            .padding(24).frame(maxWidth: 360)
            .background(Look.raised, in: .rect(cornerRadius: 30)).overlay { RoundedRectangle(cornerRadius: 30).strokeBorder(.white.opacity(0.1)) }
            .padding(24).accessibilityElement(children: .contain).accessibilityAddTraits(.isModal)
        }
    }
}

/// The chosen photo, or where to press for one, on the website's banner.
private struct PhotoCircle: View {
    var photo: UIImage?
    var body: some View {
        ZStack {
            Circle().fill(Color(hex: 0x252727))
            if let photo {
                Image(uiImage: photo).resizable().scaledToFill()
            } else {
                Image(systemName: "camera").font(.system(size: 22)).foregroundStyle(Color(hex: 0xC9C6BD))
            }
        }
        .frame(width: 70, height: 70).clipShape(.circle).padding(3).overlay { Circle().strokeBorder(Look.cream.opacity(photo == nil ? 0.27 : 1)) }
        .frame(maxWidth: .infinity, minHeight: 96).background(Color(hex: 0x101010), in: .rect(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(Color(hex: 0x242424)) }.contentShape(.rect)
    }
}
