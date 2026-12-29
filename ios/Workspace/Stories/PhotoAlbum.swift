import Foundation
import Photos

/// Adds to the person's photos. The photo library makes its changes on a thread of its own, so nothing here belongs to the main one.
nonisolated enum PhotoAlbum {
    static func add(film: URL) async throws {
        try await PHPhotoLibrary.shared().performChanges { @Sendable in _ = PHAssetChangeRequest.creationRequestForAssetFromVideo(atFileURL: film) }
    }

    static func add(photo: Data) async throws {
        try await PHPhotoLibrary.shared().performChanges { @Sendable in PHAssetCreationRequest.forAsset().addResource(with: .photo, data: photo, options: nil) }
    }
}
