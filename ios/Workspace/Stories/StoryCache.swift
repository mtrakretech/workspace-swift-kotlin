import AVFoundation
import ImageIO
import UIKit

/// Makes pictures small and ready to be drawn, away from the main thread, so nothing on the screen waits for it.
nonisolated enum StoryImage {
    @concurrent static func read(_ data: Data, side: CGFloat) async -> UIImage? { CGImageSourceCreateWithData(data as CFData, nil).flatMap { small($0, side) } }
    @concurrent static func read(file: URL, side: CGFloat) async -> UIImage? { CGImageSourceCreateWithURL(file as CFURL, nil).flatMap { small($0, side) } }
    @concurrent static func jpeg(_ picture: UIImage) async -> Data? { picture.jpegData(compressionQuality: 0.9) }

    private static func small(_ source: CGImageSource, _ side: CGFloat) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: side
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary).map { UIImage(cgImage: $0) }
    }
}

/// The pictures of stories that are on the screen or come next. What is here is shown in the same moment.
enum StoryCache {
    private static let kept: NSCache<NSString, UIImage> = {
        let kept = NSCache<NSString, UIImage>()
        kept.totalCostLimit = 90 << 20
        return kept
    }()

    static func known(_ path: String?) -> UIImage? { path.flatMap { kept.object(forKey: $0 as NSString) } }

    /// What came ahead of time is read from the phone.
    static func picture(_ path: String) async -> UIImage? {
        if let known = known(path) { return known }
        var found: UIImage?
        if let file = await StoriesAhead.find(path) { found = await StoryImage.read(file: file, side: 1920) }
        if found == nil { found = await Pictures.shared.picture(StoryPlayer.address(path).absoluteString, side: 1920) }
        if let found { kept.setObject(found, forKey: path as NSString, cost: found.cgImage.map { $0.bytesPerRow * $0.height } ?? 0) }
        return found
    }

    static func clear() { kept.removeAllObjects() }
}

nonisolated enum StoryAudio {
    /// Stories are heard beside the person's own music. Asking the system for it takes a moment, so it is done off the main thread.
    @concurrent static func begin() async {
        let session = AVAudioSession.sharedInstance()
        if session.category != .playback || !session.categoryOptions.contains(.mixWithOthers) {
            try? session.setCategory(.playback, mode: .moviePlayback, options: .mixWithOthers)
        }
    }
}
