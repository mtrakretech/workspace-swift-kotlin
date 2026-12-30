import SwiftUI

/// A picture of our own site that is not in this repository.
struct SitePicture: View {
    var path: String
    var side: CGFloat
    /// A tall one fills its frame, as a story does.
    var fillsWhenTall = false
    @State private var picture: UIImage?
    @Environment(\.displayScale) private var scale

    var body: some View {
        ZStack { if let picture { Image(uiImage: picture).resizable().aspectRatio(contentMode: fillsWhenTall && picture.size.width / max(1, picture.size.height) < 0.8 ? .fill : .fit).transition(.opacity) } }
            .animation(.smooth, value: picture == nil)
            .task(id: path) { picture = await Pictures.shared.picture(path, side: side * scale) }
            .allowsHitTesting(false).accessibilityHidden(true)
    }
}
