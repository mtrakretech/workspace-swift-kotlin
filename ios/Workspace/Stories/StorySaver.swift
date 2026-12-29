import Photos
import SwiftUI
import WorkspaceCore

/// Puts a finished story into the person's photos, 1080 by 1920, with everything that lies on it.
enum StorySaver {
    static func save(_ story: Story, picture: UIImage?, _ workspace: Workspace) async throws {
        guard await PHPhotoLibrary.requestAuthorization(for: .addOnly) == .authorized else { throw Trouble("Viola may not add to your photos. You can allow it in Settings.") }
        if story.kind == .video, let media = story.media {
            let isBare = story.extras.stickers.isEmpty && story.extras.lines.isEmpty && (story.caption ?? "").isEmpty
            let address: URL
            if isBare {
                address = StoryPlayer.address(media)
            } else {
                // The server lays the words and stickers over the video.
                guard let over = draw(story, back: nil, isWhole: false)?.pngData() else { throw Trouble("The video could not be made.") }
                try await workspace.makeStoryFilm(story.id, over: over)
                address = StoryPlayer.address("stories/\(story.id)/film")
            }
            let file = try await film(address)
            try await PHPhotoLibrary.shared().performChanges { PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: file) }
            try? FileManager.default.removeItem(at: file)
        } else {
            guard let data = draw(story, back: picture, isWhole: true)?.jpegData(compressionQuality: 0.92) else { throw Trouble("The picture could not be made.") }
            try await PHPhotoLibrary.shared().performChanges { PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil) }
        }
    }

    /// While the server still makes the video, it answers with 202.
    private static func film(_ address: URL) async throws -> URL {
        for _ in 0 ..< 60 {
            var request = URLRequest(url: address)
            request.setValue(Browser.userAgent, forHTTPHeaderField: "User-Agent")
            let (place, answer) = try await URLSession.shared.download(for: request)
            let status = (answer as? HTTPURLResponse)?.statusCode
            if status == 202 { try await Task.sleep(for: .seconds(2)); continue }
            guard status == 200, answer.mimeType?.hasPrefix("video/") == true else { break }
            let file = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
            try FileManager.default.moveItem(at: place, to: file)
            return file
        }
        throw Trouble("The video could not be made. Try again later.")
    }

    private static func draw(_ story: Story, back: UIImage?, isWhole: Bool) -> UIImage? {
        let drawn = ImageRenderer(
            content: ZStack {
                if isWhole { Color(hex: 0x111111); StoryBack(story: story, picture: back) }
                StoryTop(story: story, isLive: false)
                if story.words == nil, let caption = story.caption, !caption.isEmpty { StoryCaption(text: caption, isWhole: story.kind == .text) }
            }.frame(width: 360, height: 640).clipped().foregroundStyle(.white))
        drawn.scale = 3
        return drawn.uiImage
    }
}
