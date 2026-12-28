import Foundation
import Testing
@testable import WorkspaceCore

struct ClientsTests {
    @Test func aClientsFoldersShowWhatHoldsSomething() throws {
        let page: ClientsPage = try Fixtures.props("clients")
        #expect(page.filled(page.clients[0]) == [.brief, .logos, .fonts, .links])
        #expect(page.filled(page.clients[1]).isEmpty)
        #expect(page.clients.map(\.isActive) == [true, true, false])
        // A list without anything arrives as [] and not as {}.
        #expect(try JSONDecoder().decode(ClientsPage.self, from: Data(#"{"clients":[],"folderAssets":[]}"#.utf8)).folderAssets.isEmpty)
    }

    @Test func filesAndNotesAreToldApartByTheDatabasesOneAndZero() throws {
        let page: ClientPage = try Fixtures.props("client")
        #expect(page.client.isActive)
        #expect(page.inside(.logos).map(\.kind) == [.image, .pdf, nil])
        #expect(page.inside(.logos).map(\.shownName) == ["Cedar mark.png", "Logos/print/Cedar print.pdf", "Cedar source.ai"])
        #expect((page.inside(.notes) + page.inside(.links)).allSatisfy(\.isEntry) && page.inside(.notes)[0].kind == nil)
        #expect(page.assets.filter { $0.fits(".pdf") }.map(\.id) == [20])
        #expect(page.assets.filter { $0.fits("PRINT/") }.count == 1)
    }

    @Test func aChangeToAClientIsWrittenAsTheServerReadsIt() throws {
        let page: ClientPage = try Fixtures.props("client")
        var draft = ClientDraft(page.client)
        (draft.name, draft.isActive, draft.designs) = (" Cedar ", false, 9)
        #expect(draft.problem == nil)
        let sent = String(decoding: draft.form.data, as: UTF8.self)
        for (field, value) in [("_method", "PUT"), ("name", "Cedar"), ("is_active", "0"), ("monthly_posts", "9"), ("print_primary_color", "#1F6F54")] {
            #expect(sent.contains("name=\"\(field)\"\r\n\r\n\(value)\r\n"), "\(field)")
        }
        #expect(ClientDraft().problem == "Write the client's name.")
        draft.textColor = "white"
        #expect(draft.problem == "A color is written like #0F3F35.")
        draft.textColor = "#FFFFFF"
        draft.logo = Upload(name: "a.png", type: "image/png", data: Data(count: 3 << 20))
        #expect(draft.problem == "The logo can be 2 MB at most.")
    }
}
