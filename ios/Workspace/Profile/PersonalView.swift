import PhotosUI
import SwiftUI
import WorkspaceCore

/// Name, username, phone, job and the photo. The email has its own way in Security.
struct PersonalView: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @State private var name = ""
    @State private var username = ""
    @State private var phone = ""
    @State private var job = ""
    @State private var isFree: Bool?
    @State private var isBusy = false
    @State private var problem: String?
    @State private var isFilled = false

    var body: some View {
        let account = person.account
        let wanted = username.trimmingCharacters(in: ["@", " "])
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                PhotoButton().frame(maxWidth: .infinity).padding(.bottom, 6)
                if let problem { Message(text: problem, isProblem: true) }
                Field(label: "Name") { TextField("First and last name", text: $name).textContentType(.name) }
                VStack(alignment: .leading, spacing: 8) {
                    Field(label: "Username") {
                        HStack {
                            TextField("Username", text: $username).textContentType(.username).textInputAutocapitalization(.never).autocorrectionDisabled()
                            if let isFree { Image(systemName: isFree ? "checkmark.circle.fill" : "xmark.circle.fill").foregroundStyle(isFree ? Look.done : Look.late) }
                        }
                    }
                    Text(hint(wanted)).font(.small).foregroundStyle(isFree == false ? Look.late : Look.quiet)
                }
                Field(label: "Phone") { TextField("0750 000 0000", text: $phone).textContentType(.telephoneNumber).keyboardType(.phonePad) }
                Field(label: "Job title") { TextField("What you do", text: $job).textContentType(.jobTitle) }
                Field(label: "Email") {
                    HStack {
                        Text(account.email).foregroundStyle(Look.quiet); Spacer(); Button("Change") { navigator.open(.security) }.font(.strong).foregroundStyle(Look.cream)
                    }
                }
                MainButton(title: "Save", icon: "checkmark", isBusy: isBusy) { Task { await save(wanted) } }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || isFree == false || (!wanted.isEmpty && !Self.fits(wanted)))
            }
            .padding(.horizontal, 20).padding(.vertical, 12).frame(maxWidth: 560).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle("Personal Information").navigationBarTitleDisplayMode(.inline)
        .onAppear {
            guard !isFilled else { return }
            (name, username, phone, job, isFilled) = (account.name, account.username ?? "", account.phone ?? "", account.jobTitle ?? "", true)
        }
        .task(id: wanted) {
            isFree = nil
            guard Self.fits(wanted), wanted.lowercased() != account.username?.lowercased() else { return }
            try? await Task.sleep(for: .milliseconds(400))
            if !Task.isCancelled { isFree = try? await person.workspace.isFree(username: wanted) }
        }
    }

    private static func fits(_ name: String) -> Bool { (4 ... 40).contains(name.count) && name.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || "_.-".contains($0)) } }

    private func hint(_ wanted: String) -> String {
        if isFree == false { return "Somebody else has this username." }
        return !wanted.isEmpty && !Self.fits(wanted) ? "4 to 40 letters, numbers, dots, dashes or underscores." : "Your colleagues find you by it."
    }

    private func save(_ username: String) async {
        (isBusy, problem) = (true, nil)
        defer { isBusy = false }
        do {
            try await person.workspace.saveProfile(name: name, email: person.account.email, username: username, phone: phone, job: job)
            await person.app.checkNow()
            person.tell("Your profile is saved.")
            navigator.back()
        } catch { problem = error.localizedDescription }
    }
}

/// The photo with everything that can be done to it: take one, choose one, cut it to the circle, or take it away.
struct PhotoButton: View {
    @Environment(SignedIn.self) private var person
    @State private var isAsking = false
    @State private var isChoosing = false
    @State private var isTaking = false
    @State private var chosen: PhotosPickerItem?
    @State private var cutting: Cutting?
    @State private var isBusy = false

    private struct Cutting: Identifiable {
        let id = UUID()
        var picture: UIImage
    }

    var body: some View {
        let account = person.account
        Button {
            isAsking = true
        } label: {
            Portrait(address: account.avatarUrl, name: account.name, size: 128, ring: .clear)
                .overlay(alignment: .bottom) {
                    Image(systemName: "pencil").font(.system(size: 15, weight: .medium)).foregroundStyle(.white).frame(maxWidth: .infinity).frame(height: 32).background(
                        .black.opacity(0.45))
                }
                .clipShape(.circle).overlay { if isBusy { Circle().fill(.black.opacity(0.5)).overlay { ProgressView().controlSize(.large) } } }
        }
        .buttonStyle(.press).disabled(isBusy).accessibilityLabel("Change your photo")
        .confirmationDialog("Your photo", isPresented: $isAsking) {
            if UIImagePickerController.isSourceTypeAvailable(.camera) { Button("Take a photo") { isTaking = true } }
            Button("Choose a photo") { isChoosing = true }
            if account.avatarUrl != nil {
                Button("Remove the photo", role: .destructive) { Task { await send("Your photo is removed.") { try await person.workspace.removePhoto() } } }
            }
        }
        .photosPicker(isPresented: $isChoosing, selection: $chosen, matching: .images)
        .onChange(of: chosen) {
            guard let chosen else { return }
            self.chosen = nil
            Task {
                if let data = try? await chosen.loadTransferable(type: Data.self), let picture = UIImage(data: data) {
                    cutting = Cutting(picture: picture)
                } else {
                    person.tell("This photo could not be opened.", isProblem: true)
                }
            }
        }
        .appCover(isPresented: $isTaking) {
            CameraView { picture in
                isTaking = false; if let picture { cutting = Cutting(picture: picture) }
            }.ignoresSafeArea().swipesBack { isTaking = false }
        }
        .appCover(item: $cutting) { one in
            CircleCut(picture: one.picture) { jpeg in
                cutting = nil
                if let jpeg { Task { await send("Your new photo is saved.") { try await person.workspace.savePhoto(jpeg) } } }
            }
        }
    }

    private func send(_ words: String, _ work: () async throws -> Void) async {
        isBusy = true
        defer { isBusy = false }
        do {
            try await work()
            await person.app.checkNow()
            person.tell(words)
        } catch { person.tell(error.localizedDescription, isProblem: true) }
    }
}

/// The phone's own camera for one photo.
struct CameraView: UIViewControllerRepresentable {
    var finish: (UIImage?) -> Void

    final class Helper: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        var finish: (UIImage?) -> Void
        init(_ finish: @escaping (UIImage?) -> Void) { self.finish = finish }
        func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
            finish(info[.originalImage] as? UIImage)
        }
        func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { finish(nil) }
    }

    func makeCoordinator() -> Helper { Helper(finish) }
    func makeUIViewController(context: Context) -> UIImagePickerController {
        let camera = UIImagePickerController()
        camera.sourceType = .camera
        camera.delegate = context.coordinator
        return camera
    }
    func updateUIViewController(_ camera: UIImagePickerController, context: Context) {}
}

/// Move and pinch the photo until the circle holds the right part of it.
struct CircleCut: View {
    var picture: UIImage
    var finish: (Data?) -> Void
    @State private var zoom = 1.0
    @State private var place = CGSize.zero
    @GestureState private var pinch = 1.0
    @GestureState private var drag = CGSize.zero

    var body: some View {
        GeometryReader { space in
            let side = min(space.size.width, space.size.height) - 48
            let base = side / min(picture.size.width, picture.size.height)
            let scale = max(1, zoom * pinch)
            let at = held(CGSize(width: place.width + drag.width, height: place.height + drag.height), side, base * scale)
            ZStack {
                Color.black.ignoresSafeArea()
                Image(uiImage: picture).resizable().frame(width: picture.size.width * base * scale, height: picture.size.height * base * scale).offset(at)
                Rectangle().fill(.black.opacity(0.6)).mask { Rectangle().overlay { Circle().frame(width: side, height: side).blendMode(.destinationOut) }.compositingGroup() }
                    // As far on every side, so its middle stays the middle of the circle that is cut.
                    .padding(-200).allowsHitTesting(false)
                Circle().strokeBorder(.white.opacity(0.7)).frame(width: side, height: side).allowsHitTesting(false)
            }
            .frame(width: space.size.width, height: space.size.height).contentShape(.rect)
            .gesture(
                DragGesture().updating($drag) { value, state, _ in state = value.translation }.onEnded { value in
                    place = held(CGSize(width: place.width + value.translation.width, height: place.height + value.translation.height), side, base * zoom)
                }.simultaneously(
                    with: MagnifyGesture().updating($pinch) { value, state, _ in state = value.magnification }.onEnded { value in
                        zoom = min(6, max(1, zoom * value.magnification))
                        place = held(place, side, base * zoom)
                    })
            )
            .overlay(alignment: .bottom) {
                GlassEffectContainer {
                    HStack(spacing: 12) {
                        QuietButton(title: "Cancel") { finish(nil) }
                        MainButton(title: "Use photo", icon: "checkmark") { finish(cut(side, base)) }
                    }
                }
                .padding(24)
            }
        }
        .background(.black).statusBarHidden().swipesBack { finish(nil) }
    }

    /// The photo always covers the whole circle.
    private func held(_ place: CGSize, _ side: CGFloat, _ scale: CGFloat) -> CGSize {
        let across = max(0, (picture.size.width * scale - side) / 2), down = max(0, (picture.size.height * scale - side) / 2)
        return CGSize(width: min(across, max(-across, place.width)), height: min(down, max(-down, place.height)))
    }

    private func cut(_ side: CGFloat, _ base: CGFloat) -> Data? {
        let scale = base * zoom, output: CGFloat = 1024
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: output, height: output), format: format).jpegData(withCompressionQuality: 0.9) { _ in
            let size = CGSize(width: picture.size.width * scale * output / side, height: picture.size.height * scale * output / side)
            picture.draw(
                in: CGRect(
                    x: (output - size.width) / 2 + place.width * output / side, y: (output - size.height) / 2 + place.height * output / side, width: size.width, height: size.height
                ))
        }
    }
}
