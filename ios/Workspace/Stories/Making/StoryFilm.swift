import AVFoundation
import UIKit
import WorkspaceCore

/// Draws a still picture over a whole video and makes it the size of a story, exactly as it stood in the editor.
enum StoryFilm {
    static func burn(_ file: URL, view: StoryView, over: UIImage) async throws -> URL {
        let film = AVURLAsset(url: file), screen = CGSize(width: 1080, height: 1920)
        guard let track = try await film.loadTracks(withMediaType: .video).first, let top = over.cgImage else { throw Trouble("This video cannot be opened here.") }
        let (size, turn) = try await track.load(.naturalSize, .preferredTransform), length = try await film.load(.duration)
        let upright = CGRect(origin: .zero, size: size).applying(turn)
        guard upright.width > 0, upright.height > 0 else { throw Trouble("This video cannot be opened here.") }

        let across = screen.width / upright.width, down = screen.height / upright.height
        let share = (StoryView.isFilling(upright.width / upright.height) ? max(across, down) : min(across, down)) * view.zoom
        let place = turn.concatenating(CGAffineTransform(translationX: -upright.minX, y: -upright.minY)).concatenating(CGAffineTransform(scaleX: share, y: share)).concatenating(
            CGAffineTransform(
                translationX: screen.width * (0.5 + view.x) - upright.width * share / 2, y: screen.height * (0.5 + view.y) - upright.height * share / 2))

        let layer = AVMutableVideoCompositionLayerInstruction(assetTrack: track)
        layer.setTransform(place, at: .zero)
        let part = AVMutableVideoCompositionInstruction()
        part.timeRange = CMTimeRange(start: .zero, duration: length)
        part.layerInstructions = [layer]
        part.backgroundColor = CGColor(red: 0.067, green: 0.067, blue: 0.067, alpha: 1)

        let whole = CGRect(origin: .zero, size: screen), sheet = CALayer(), below = CALayer(), above = CALayer()
        for one in [sheet, below, above] { one.frame = whole }
        above.contents = top
        above.contentsGravity = .resize
        sheet.addSublayer(below)
        sheet.addSublayer(above)

        let plan = AVMutableVideoComposition()
        (plan.renderSize, plan.frameDuration, plan.instructions) = (screen, CMTime(value: 1, timescale: 30), [part])
        // Films of newer phones are brighter than a sticker can be, so both are brought to the usual colours.
        (plan.colorPrimaries, plan.colorTransferFunction, plan.colorYCbCrMatrix) = (AVVideoColorPrimaries_ITU_R_709_2, AVVideoTransferFunction_ITU_R_709_2, AVVideoYCbCrMatrix_ITU_R_709_2)
        plan.animationTool = AVVideoCompositionCoreAnimationTool(postProcessingAsVideoLayer: below, in: sheet)

        guard let work = AVAssetExportSession(asset: film, presetName: AVAssetExportPresetHighestQuality) else { throw Trouble("The video could not be made.") }
        work.videoComposition = plan
        work.shouldOptimizeForNetworkUse = true
        let made = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
        try await work.export(to: made, as: .mp4)
        return made
    }
}
