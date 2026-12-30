import Foundation
import Testing
@testable import WorkspaceCore

struct LoginGroupTests {
    private func login(_ id: Int, _ name: String, _ url: String = "", _ email: String = "") -> Login {
        var one = Login()
        (one.id, one.name, one.url, one.email) = (id, name, url, email)
        return one
    }

    @Test func accountsOfOneServiceStandTogether() throws {
        struct Page: Decodable { var items: [Login] }
        let groups = LoginGroup.groups(of: try Fixtures.read("ios-passwords-many", as: Page.self).items)
        #expect(groups.map(\.name) == ["Studio AI", "Stock photos", "Printing house"] && groups.map(\.logins.count) == [3, 2, 1])
        #expect(
            groups[0].another.name == "Studio AI" && groups[0].another.url == "https://studio.example.com/" && groups[0].another.id == nil && groups[0].another.password.isEmpty)
    }

    @Test func theWebsiteDecidesAndTheNameHelps() {
        let groups = LoginGroup.groups(of: [
            login(9, "Mail", "https://mail.example.com"), login(8, "studio", ""), login(7, "Studio", "http://www.Studio.example/login?next=1"),
            login(6, "Mail", "https://mail.example.org"),
            login(5, "STUDIO 2", "studio.example"), login(4, "Safe"), login(3, " safe "), login(2, ""), login(1, "")
        ])
        #expect(groups.map { $0.logins.compactMap(\.id) } == [[9], [8, 7, 5], [6], [4, 3], [2], [1]])
        #expect(Set(groups.map(\.id)).count == groups.count && groups[1].url.contains("Studio.example"))
    }

    @Test func aServiceWithSeveralNames() {
        func name(_ names: String...) -> String { LoginGroup(id: "x", logins: names.enumerated().map { login($0, $1, "https://www.photos.example.com/in") }).name }
        #expect(name("Photos") == "Photos" && name("Photos Pro", "photos pro 2") == "Photos Pro" && name("Cedar page", "Lake page") == "photos.example.com")
    }

    @Test func theSearchFindsAnEmailInsideAService() {
        let group = LoginGroup(id: "x", logins: [login(1, "Studio", "https://studio.example.com", "one@example.com"), login(2, "Studio", "", "two@example.com")])
        #expect(group.found("TWO@").map(\.id) == [2] && group.found("stud").count == 2 && group.found(" ").count == 2 && group.found("nobody").isEmpty)
    }
}
