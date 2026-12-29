import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// One picture from the phone's photos or files. A photo from the camera becomes a JPEG that websites can show.
struct PicturePick: ViewModifier {
    @Binding var isPhotos: Bool
    @Binding var isFiles: Bool
    var take: (Data, String, String) -> Void
    @State private var photo: PhotosPickerItem?

    func body(content: Content) -> some View {
        content
            .photosPicker(isPresented: $isPhotos, selection: $photo, matching: .images)
            .fileImporter(isPresented: $isFiles, allowedContentTypes: [.image]) { result in
                guard case .success(let place) = result else { return }
                let isOpen = place.startAccessingSecurityScopedResource()
                defer { if isOpen { place.stopAccessingSecurityScopedResource() } }
                if let data = try? Data(contentsOf: place) { hand(data, place.lastPathComponent, UTType(filenameExtension: place.pathExtension)) }
            }
            .onChange(of: photo) {
                guard let chosen = photo else { return }
                photo = nil
                Task {
                    if let data = try? await chosen.loadTransferable(type: Data.self) {
                        hand(data, "photo.\(chosen.supportedContentTypes.first?.preferredFilenameExtension ?? "jpg")", chosen.supportedContentTypes.first)
                    }
                }
            }
    }

    private func hand(_ data: Data, _ name: String, _ type: UTType?) {
        let plain: [UTType] = [.png, .jpeg, .webP, .gif, .svg]
        if let type, plain.contains(where: type.conforms(to:)), let mime = type.preferredMIMEType, data.count < 4 << 20 || type.conforms(to: .svg) { return take(data, name, mime) }
        guard let picture = UIImage(data: data) else { return }
        let most: CGFloat = 2400, scale = min(1, most / max(picture.size.width * picture.scale, picture.size.height * picture.scale)),
            size = CGSize(width: picture.size.width * picture.scale * scale, height: picture.size.height * picture.scale * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let small = UIGraphicsImageRenderer(size: size, format: format).image { _ in picture.draw(in: CGRect(origin: .zero, size: size)) }
        if let jpeg = small.jpegData(compressionQuality: 0.9) { take(jpeg, "photo.jpg", "image/jpeg") }
    }
}
