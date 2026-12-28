// swift-tools-version: 6.2
import PackageDescription

// Everything the app knows about the workspace that is not a screen. It uses Foundation only, so its tests also run
// on Linux: docker run --rm -v "$PWD/../..":/repo -w /repo/ios/WorkspaceCore swift:6.4 swift test
let package = Package(
    name: "WorkspaceCore",
    platforms: [.iOS(.v26), .macOS(.v26)],
    products: [.library(name: "WorkspaceCore", targets: ["WorkspaceCore"])],
    targets: [
        .target(name: "WorkspaceCore", swiftSettings: [.treatAllWarnings(as: .error, .when(platforms: [.linux]))]),
        .testTarget(name: "WorkspaceCoreTests", dependencies: ["WorkspaceCore"]),
    ],
    swiftLanguageModes: [.v6]
)
