import PhotosUI
import SwiftUI
import WorkspaceCore

/// The steps before a person is in: sign in, a new account with its code and photo, and a forgotten password.
@Observable
final class StartModel {
    enum Step { case welcome, signIn, signUp, signUpCode, forgot, forgotCode }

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
    }
}

/// A soft cream light that wanders behind the first screens.
private struct Glow: View {
    @State private var moves = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        GeometryReader { place in
            Circle().fill(RadialGradient(colors: [Look.cream.opacity(0.18), .clear], center: .center, startRadius: 0, endRadius: place.size.width * 0.8))
                .frame(width: place.size.width * 1.6).position(x: place.size.width * (moves ? 0.85 : 0.15), y: place.size.height * (moves ? 0.28 : 0.06))
            Circle().fill(RadialGradient(colors: [Look.reel.opacity(0.13), .clear], center: .center, startRadius: 0, endRadius: place.size.width * 0.7))
                .frame(width: place.size.width * 1.4).position(x: place.size.width * (moves ? 0.1 : 0.9), y: place.size.height * (moves ? 0.7 : 0.88))
        }
        .ignoresSafeArea().accessibilityHidden(true)
        .onAppear { if !still { withAnimation(.easeInOut(duration: 13).repeatForever(autoreverses: true)) { moves = true } } }
    }
}

struct WelcomeView: View {
    var model: StartModel
    @State private var lifted = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        VStack(spacing: 12) {
            Spacer()
            ViolaFace().fill(Look.cream).frame(width: 78, height: 78).padding(28).glassEffect(.regular, in: .rect(cornerRadius: 42))
                .offset(y: lifted ? -6 : 6).padding(.bottom, 24).accessibilityHidden(true)
            Text("Your whole workspace,\nin your hand").font(.hero).multilineTextAlignment(.center)
            Text("Tasks, clients, reports and your team, live.").font(.text).foregroundStyle(Look.quiet).multilineTextAlignment(.center)
            Spacer()
            Spacer()
            MainButton(title: "Open workspace") { model.go(.signIn) }
            QuietButton(title: "Create account") { model.go(.signUp) }
        }
        .padding(24).frame(maxWidth: 480)
        .onAppear { if !still { withAnimation(.easeInOut(duration: 2.6).repeatForever(autoreverses: true)) { lifted = true } } }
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
            VStack(alignment: .leading, spacing: 18) {
                if model.step != .signIn {
                    Button("Back", systemImage: "chevron.left") { model.back() }.labelStyle(.iconOnly).buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
                } else {
                    Color.clear.frame(height: 44)
                }
                Image(.wordmark).resizable().scaledToFit().frame(height: 26).accessibilityLabel("Viola")
                VStack(alignment: .leading, spacing: 6) {
                    Text(heading.title).font(.hero)
                    Text(heading.words).font(.text).foregroundStyle(Look.quiet)
                }
                if let problem = model.problem {
                    Message(text: problem, isProblem: true)
                } else if let good = model.notice ?? (model.step == .signIn ? notice : nil) {
                    Message(text: good, isProblem: false)
                }
                fields
            }
            .padding(24).frame(maxWidth: 480).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively).scrollBounceBehavior(.basedOnSize)
        .animation(.smooth(duration: 0.25), value: model.problem)
        .sensoryFeedback(.error, trigger: model.problem) { _, now in now != nil }
    }

    private var heading: (title: String, words: String) {
        switch model.step {
        case .welcome, .signIn: ("Welcome back", "Sign in to your workspace.")
        case .signUp: ("Create your account", "An administrator says yes before you can come in.")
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
            Button("Forgot password?") { model.go(.forgot) }.font(.strong).foregroundStyle(Look.cream).frame(maxWidth: .infinity, alignment: .trailing)
            MainButton(title: "Sign in", isBusy: model.isBusy, action: act(model.signIn))
            Button("Create an account") { model.go(.signUp) }.font(.strong).foregroundStyle(Look.quiet).frame(maxWidth: .infinity)
        case .signUp:
            photoPicker
            Field(label: "Name") {
                TextField("First and last name", text: $model.name).textContentType(.name).focused($focus, equals: .name).submitLabel(.next).onSubmit { focus = .email }
            }
            emailField(.username, then: .password)
            secret("Password", $model.password, .newPassword, .password) { focus = .repeated }
            secret("Password again", $model.repeated, .newPassword, .repeated, done: act(model.signUp))
            MainButton(title: "Continue", isBusy: model.isBusy, action: act(model.signUp))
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
        Field(label: "Email") {
            TextField("you@example.com", text: $model.email).textContentType(type).keyboardType(.emailAddress).textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focus, equals: .email).submitLabel(next == nil ? .go : .next).onSubmit { if let next { focus = next } else { done() } }
        }
    }

    private func secret(_ label: String, _ text: Binding<String>, _ type: UITextContentType, _ place: Place, done: @escaping () -> Void) -> some View {
        Field(label: label) { SecretInput(text: text).textContentType(type).focused($focus, equals: place).submitLabel(.go).onSubmit(done) }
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

/// A field with its name above it, as on the website.
struct Field<Input: View>: View {
    var label: String
    @ViewBuilder var input: Input

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(label).font(.small).foregroundStyle(Look.quiet)
            input.font(.text).padding(.horizontal, 16).frame(minHeight: 54).background(Color(hex: 0x141517), in: .rect(cornerRadius: 18))
                .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(Look.line) }
        }
    }
}

struct SecretInput: View {
    @Binding var text: String
    @State private var isShown = false

    var body: some View {
        HStack {
            Group { if isShown { TextField("", text: $text) } else { SecureField("", text: $text) } }.textInputAutocapitalization(.never).autocorrectionDisabled()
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
        Panel(padding: 24) {
            HStack(spacing: 14) {
                person(session.pendingUser, "You")
                ProgressView().controlSize(.large).tint(Look.cream)
                person(session.administrator, "Administrator")
            }
            .frame(maxWidth: .infinity).padding(.bottom, 24)
            VStack(spacing: 8) {
                Text("Waiting for approval").font(.heading)
                Text("Your email is confirmed. An administrator will look at your account, and this opens by itself.").font(.note).foregroundStyle(Look.quiet)
            }
            .multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.bottom, 20)
            QuietButton(title: "Sign out", action: app.signOut)
        }
        .frame(maxWidth: 440).padding(24)
        .task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(5))
                await app.checkNow()
            }
        }
    }

    private func person(_ person: PersonCard?, _ role: String) -> some View {
        let name = person?.name.isEmpty == false ? person!.name : "Viola"
        return VStack(spacing: 6) {
            Portrait(address: person?.avatarUrl, name: name, size: 68, ring: Look.cream)
            Words(name).font(.strong).lineLimit(1)
            Text(role).font(.small).foregroundStyle(Look.quiet)
        }
        .frame(width: 100)
    }
}

/// This build is too old for the server.
struct UpdateView: View {
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(spacing: 12) {
            ViolaFace().fill(Look.cream).frame(width: 84, height: 84).padding(.bottom, 20).accessibilityHidden(true)
            Text("Update Viola").font(.hero)
            Text("A newer version is ready. This one can no longer be used.").font(.text).foregroundStyle(Look.quiet).multilineTextAlignment(.center).padding(.bottom, 20)
            MainButton(title: "Open TestFlight", icon: "arrow.down.circle") {
                if let link = URL(string: "itms-beta://beta.itunes.apple.com/v1/app/6838056416") { openURL(link) }
            }
        }
        .padding(24).frame(maxWidth: 440)
    }
}

/// The chosen photo, or where to press for one.
private struct PhotoCircle: View {
    var photo: UIImage?
    var body: some View {
        ZStack {
            Circle().fill(Look.raised)
            if let photo {
                Image(uiImage: photo).resizable().scaledToFill()
            } else {
                VStack(spacing: 4) {
                    Image(systemName: "camera").font(.system(size: 24)).foregroundStyle(Look.cream)
                    Text("Add photo").font(.small).foregroundStyle(Look.quiet)
                }
            }
        }
        .frame(width: 104, height: 104).clipShape(.circle).overlay { Circle().strokeBorder(photo == nil ? Look.line : Look.cream) }
    }
}
