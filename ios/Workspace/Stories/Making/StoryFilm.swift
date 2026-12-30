import AVFoundation
import CoreImage
import UIKit
import WorkspaceCore

/// Draws a still picture over a whole video and makes it the size of a story, exactly as it stood in the editor.
enum StoryFilm {
    /// The same video without its sound. The pictures are only copied, so it is quick and nothing gets worse.
    static func silent(_ file: URL) async throws -> URL {
        let film = AVURLAsset(url: file), quiet = AVMutableComposition()
        guard let track = try await film.loadTracks(withMediaType: .video).first, let place = quiet.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid) else {
            throw Trouble("This video cannot be opened here.")
        }
        let (range, turn) = try await track.load(.timeRange, .preferredTransform)
        try place.insertTimeRange(range, of: track, at: .zero)
        place.preferredTransform = turn
        guard let work = AVAssetExportSession(asset: quiet, presetName: AVAssetExportPresetPassthrough) else { throw Trouble("The video could not be made.") }
        work.shouldOptimizeForNetworkUse = true
        let made = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
        try await work.export(to: made, as: .mp4)
        return made
    }

    static func burn(_ whole: URL, view: StoryView, over: UIImage, isMuted: Bool = false) async throws -> URL {
        let file = isMuted ? try await silent(whole) : whole
        defer { if isMuted { try? FileManager.default.removeItem(at: file) } }
        let film = AVURLAsset(url: file), screen = CGSize(width: 1080, height: 1920)
        guard let track = try await film.loadTracks(withMediaType: .video).first, let top = over.cgImage else { throw Trouble("This video cannot be opened here.") }
        let (size, turn) = try await track.load(.naturalSize, .preferredTransform)
        let upright = CGRect(origin: .zero, size: size).applying(turn)
        guard upright.width > 0, upright.height > 0 else { throw Trouble("This video cannot be opened here.") }

        let across = screen.width / upright.width, down = screen.height / upright.height
        let share = (StoryView.isFilling(upright.width / upright.height) ? max(across, down) : min(across, down)) * view.zoom
        let long = CGSize(width: upright.width * share, height: upright.height * share)
        let place = CGRect(
            x: screen.width * (0.5 + view.x) - long.width / 2, y: screen.height * (0.5 + view.y) - long.height / 2, width: long.width, height: long.height)
        let plan = try await plan(file, place: place, screen: screen, over: CIImage(cgImage: top))

        guard let work = AVAssetExportSession(asset: film, presetName: AVAssetExportPresetHighestQuality) else { throw Trouble("The video could not be made.") }
        work.videoComposition = plan
        work.shouldOptimizeForNetworkUse = true
        let made = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
        try await work.export(to: made, as: .mp4)
        return made
    }

    /// Core Image puts every picture together. The layers of Core Animation did it before, and in the simulator of iOS 27 they
    /// ended the app while the film was being made. The pictures come on a thread of their own, so nothing here belongs to the main one.
    nonisolated private static func plan(_ file: URL, place: CGRect, screen: CGSize, over: CIImage) async throws -> AVVideoComposition {
        let whole = CGRect(origin: .zero, size: screen), ground = CIImage(color: CIColor(red: 0.067, green: 0.067, blue: 0.067)).cropped(to: whole)
        let sheet = over.transformed(by: CGAffineTransform(scaleX: screen.width / over.extent.width, y: screen.height / over.extent.height))
        let plan = try await AVMutableVideoComposition.videoComposition(with: AVURLAsset(url: file)) { @Sendable request in
            // It stands upright already. Core Image counts from the bottom, the editor from the top.
            let picture = request.sourceImage, size = picture.extent
            guard size.width > 0, size.height > 0 else { return request.finish(with: sheet.composited(over: ground).cropped(to: whole), context: nil) }
            let laid = picture.transformed(
                by: CGAffineTransform(translationX: -size.minX, y: -size.minY).concatenating(CGAffineTransform(scaleX: place.width / size.width, y: place.height / size.height))
                    .concatenating(CGAffineTransform(translationX: place.minX, y: screen.height - place.maxY)))
            request.finish(with: sheet.composited(over: laid.composited(over: ground)).cropped(to: whole), context: nil)
        }
        (plan.renderSize, plan.frameDuration) = (screen, CMTime(value: 1, timescale: 30))
        // Films of newer phones are brighter than a sticker can be, so both are brought to the usual colours.
        (plan.colorPrimaries, plan.colorTransferFunction, plan.colorYCbCrMatrix) = (AVVideoColorPrimaries_ITU_R_709_2, AVVideoTransferFunction_ITU_R_709_2, AVVideoYCbCrMatrix_ITU_R_709_2)
        return plan
    }
}
