import Foundation
import Testing
@testable import WorkspaceCore

struct UpdateTests {
    @Test func onlyAnOlderBuildIsStopped() throws {
        let versions = try JSONDecoder().decode(AppVersions.self, from: Data(#"{"ios":{"oldest":202},"android":{"oldest":121,"file":"/downloads/app.apk"}}"#.utf8))
        let oldest = versions.ios?.oldest
        #expect(AppVersions.stops(build: "201", oldest: oldest))
        #expect(!AppVersions.stops(build: "202", oldest: oldest) && !AppVersions.stops(build: "203", oldest: oldest))
        #expect(!AppVersions.stops(build: "201", oldest: nil) && !AppVersions.stops(build: nil, oldest: oldest) && !AppVersions.stops(build: "beta", oldest: oldest))
    }
}
