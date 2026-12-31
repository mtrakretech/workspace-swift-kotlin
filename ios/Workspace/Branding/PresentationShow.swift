import AVFoundation
import PDFKit
import SwiftUI
import WorkspaceCore

/// The presentation as a client sees it: page under page over the whole screen, with its music.
struct PresentationShow: View {
    var page: PresentationPage
    @Environment(SignedIn.self) private var person
    @Environment(\.dismiss) private var dismiss
    @State private var sound = ShowSound()
    @State private var zoomed: PictureViewer.Picture?

    var body: some View {
        GeometryReader { room in
            ScrollView {
                LazyVStack(spacing: 14) {
                    VStack(spacing: 6) {
                        Words(page.presentation.title).font(.heading);
                        if !page.presentation.client.isEmpty { Words(page.presentation.client).font(.note).foregroundStyle(Look.quiet) }
                    }.multilineTextAlignment(.center).padding(.top, 60).padding(.bottom, 12)
                    ForEach(page.shown) { file in
                        if file.kind == .pdf {
                            PDFPages(address: person.workspace.presentationFile(file), name: file.name, room: room.size) { zoomed = .image($0) }
                        } else {
                            ShowPicture(address: person.workspace.presentationFile(file).absoluteString, room: room.size) { zoomed = .image($0) }
                        }
                    }
                }
                .padding(.horizontal, 10).padding(.bottom, 90).frame(maxWidth: .infinity)
            }
        }
        .background(Color(hex: 0x080B0E).ignoresSafeArea())
        .overlay(alignment: .topTrailing) {
            HStack(spacing: 4) {
                if sound.isReady {
                    Button(sound.isPlaying ? "Stop the music" : "Play the music", systemImage: sound.isPlaying ? "speaker.wave.2.fill" : "speaker.slash.fill") { sound.turn() }
                        .frame(width: 44, height: 44)
                }
                Button("Close", systemImage: "xmark") { dismiss() }.frame(width: 44, height: 44)
            }
            .labelStyle(.iconOnly).font(.system(size: 17, weight: .semibold)).foregroundStyle(.white).glassEffect(.regular.interactive(), in: .capsule).padding(12)
        }
        .swipesBack { dismiss() }.preferredColorScheme(.dark)
        .appCover(
            isPresented: Binding {
                zoomed != nil
            } set: {
                if !$0 { zoomed = nil }
            }
        ) { if let zoomed { PictureViewer(pictures: [zoomed], shown: 0) } }
        .task {
            if let id = page.presentation.soundId, let file = page.sounds.first(where: { $0.id == id }) { await sound.load(person.workspace.presentationFile(file), file.name) }
        }
        .onDisappear { sound.stop() }
    }
}

@Observable
private final class ShowSound {
    private(set) var isPlaying = false
    private(set) var isReady = false
    @ObservationIgnored private var player: AVAudioPlayer?

    func load(_ address: URL, _ name: String) async {
        guard let file = try? await Downloads.file(address, named: name), let made = try? AVAudioPlayer(contentsOf: file) else { return }
        made.numberOfLoops = -1
        (player, isReady) = (made, true)
        turn()
    }
    func turn() {
        guard let player else { return }
        if isPlaying {
            player.pause()
        } else {
            try? AVAudioSession.sharedInstance().setCategory(.ambient)
            player.play()
        }
        isPlaying.toggle()
    }
    func stop() { player?.stop(); isPlaying = false }
}

private struct ShowPicture: View {
    var address: String
    var room: CGSize
    var press: (UIImage) -> Void
    @State private var picture: UIImage?
    @State private var isMissing = false

    var body: some View {
        Group {
            if let picture {
                Button {
                    press(picture)
                } label: {
                    Image(uiImage: picture).resizable().scaledToFit()
                }.buttonStyle(.plain)
            } else {
                RoundedRectangle(cornerRadius: 6).fill(Look.inset).aspectRatio(1.6, contentMode: .fit).overlay {
                    if isMissing { Text("This page could not be loaded.").font(.note).foregroundStyle(Look.quiet) } else { ProgressView() }
                }
            }
        }
        .clipShape(.rect(cornerRadius: 6)).frame(maxWidth: 1100, maxHeight: room.height * 0.95)
        .task {
            picture = await Pictures.shared.picture(address, side: 2000); isMissing = picture == nil
        }
    }
}

/// The pages of a PDF, each drawn when it comes near the screen.
private struct PDFPages: View {
    var address: URL
    var name: String
    var room: CGSize
    var press: (UIImage) -> Void
    @State private var document: PDFDocument?
    @State private var problem: String?

    var body: some View {
        if let document {
            ForEach(0 ..< document.pageCount, id: \.self) { number in PDFPageView(document: document, number: number, room: room, press: press) }
        } else {
            Group { if let problem { Text(problem).font(.note).foregroundStyle(Look.quiet) } else { ProgressView("Opening \(name)").font(.note) } }.frame(
                maxWidth: .infinity, minHeight: 220
            )
            .task {
                do {
                    let file = try await Downloads.file(address, named: name)
                    guard let made = PDFDocument(url: file), made.pageCount > 0 else { problem = "This PDF could not be opened."; return }
                    if made.isLocked { problem = "This PDF has a password, so it cannot be shown." } else { document = made }
                } catch { problem = "This PDF could not be loaded." }
            }
        }
    }
}

private struct PDFPageView: View {
    var document: PDFDocument
    var number: Int
    var room: CGSize
    var press: (UIImage) -> Void
    @Environment(\.displayScale) private var scale
    @State private var picture: UIImage?

    var body: some View {
        let page = document.page(at: number), box = page?.bounds(for: .cropBox) ?? CGRect(x: 0, y: 0, width: 4, height: 3), isTurned = (page?.rotation ?? 0) % 180 != 0,
            size = isTurned ? CGSize(width: box.height, height: box.width) : box.size
        let fit = min(room.width - 20, 1100) / max(1, size.width), shown = CGSize(width: size.width * fit, height: size.height * fit)
        Button {
            if let picture { press(picture) }
        } label: {
            ZStack {
                Color.white.opacity(0.06); if let picture { Image(uiImage: picture).resizable() }
            }
        }.buttonStyle(.plain)
            .frame(width: max(1, shown.width), height: max(1, shown.height)).clipShape(.rect(cornerRadius: 6)).accessibilityLabel("Page \(number + 1)")
            .task { picture = page?.thumbnail(of: CGSize(width: shown.width * scale, height: shown.height * scale), for: .cropBox) }
            .onDisappear { picture = nil }
    }
}
