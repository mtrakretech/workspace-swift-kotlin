import CoreTransferable
import Foundation
import Observation
import UniformTypeIdentifiers
import WorkspaceCore

@Observable
final class ClientsModel {
    let page: Remote<ClientsPage>
    @ObservationIgnored private var open: [Int: ClientModel] = [:]
    @ObservationIgnored private unowned let person: SignedIn

    init(person: SignedIn) {
        self.person = person
        let workspace = person.workspace
        page = Remote(person.app, kept: workspace.keptClients) { try await workspace.clients() }
    }

    func client(_ id: Int) -> ClientModel {
        if let known = open[id] { return known }
        let opened = ClientModel(person: person, id: id)
        open[id] = opened
        return opened
    }

    /// Somebody changed a client or a file.
    func refresh() async {
        if page.value != nil { await page.refresh() }
        for client in open.values where client.page.value != nil { await client.page.refresh() }
    }

    func delete(_ client: Client) async {
        // Held until this is done: a sign-out meanwhile must not take the person away from under it.
        let person = person
        await person.change("\(client.name) is deleted.") { _ = try await person.workspace.delete(client) }
        open[client.id] = nil
        await page.refresh()
    }
}

/// One client's folders. Files go on being sent when the person looks at something else in the app.
@Observable
final class ClientModel {
    @Observable
    final class Sending: Identifiable {
        let section: ClientSection
        let file: AssetFile
        fileprivate(set) var part = 0.0
        fileprivate(set) var problem: String?
        fileprivate init(_ file: AssetFile, _ section: ClientSection) { (self.file, self.section) = (file, section) }
    }

    let id: Int
    let page: Remote<ClientPage>
    private(set) var sending: [Sending] = []
    @ObservationIgnored private var line: Task<Void, Never>?
    @ObservationIgnored private unowned let person: SignedIn

    init(person: SignedIn, id: Int) {
        (self.person, self.id) = (person, id)
        let workspace = person.workspace
        page = Remote(person.app) { try await workspace.client(id) }
    }

    func open() async {
        // Held until this is done: a sign-out meanwhile must not take the person away from under it.
        let person = person
        await page.refresh()
        // Reading the page takes the client's red number off, so the numbers are asked for again.
        if person.updates.value?.clients["\(id)"] ?? 0 > 0 { await person.updates.refresh() }
    }

    func send(_ files: [AssetFile], to section: ClientSection) {
        sending += files.map { Sending($0, section) }
        next()
    }

    func retry(_ item: Sending) {
        (item.part, item.problem) = (0, nil)
        next()
    }

    func remove(_ item: Sending) { sending.removeAll { $0 === item } }

    /// One after the other: a phone's connection carries one file better than five at once.
    private func next() {
        guard line == nil else { return }
        line = Task { [person] in
            var saved = 0
            while let item = sending.first(where: { $0.problem == nil }) {
                do {
                    try await person.workspace.upload(item.file, to: id, section: item.section) { part in Task { @MainActor in item.part = part } }
                    saved += 1
                    await page.refresh()
                    remove(item)
                } catch WorkspaceError.signedOut {
                    line = nil
                    return person.app.expired()
                } catch {
                    item.problem = error.localizedDescription
                }
            }
            line = nil
            if saved > 0 { person.tell(saved == 1 ? "The file is saved." : "\(saved) files are saved.") }
        }
    }

    func delete(_ asset: ClientAsset) async {
        let (id, person) = (id, person)
        if await person.change("\(asset.name) is deleted.", { try await person.workspace.delete(asset, of: id) }) {
            page.change { page in page.assets.removeAll { $0.id == asset.id } }
        }
        await page.refresh()
    }
}

/// A photo or a film from the library as a file of the app's own, so a long film never has to fit in the memory.
struct PickedFile: Transferable {
    var place: URL

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .item) { received in PickedFile(place: try copy(received.file)) }
    }

    nonisolated static func copy(_ file: URL) throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let place = folder.appending(path: file.lastPathComponent)
        try FileManager.default.copyItem(at: file, to: place)
        return place
    }
}
