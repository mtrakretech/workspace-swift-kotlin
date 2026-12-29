import Observation
import SwiftUI
import WorkspaceCore

/// The open pages. A page stays here while its last change is on its way.
@Observable
final class BioDesk {
    @ObservationIgnored private unowned let person: SignedIn
    @ObservationIgnored private var editors: [String: BioEditor] = [:]
    init(person: SignedIn) { self.person = person }

    func editor(_ slug: String) -> BioEditor {
        if let known = editors[slug] { return known }
        let made = BioEditor(slug: slug, workspace: person.workspace)
        editors[slug] = made
        return made
    }
    func forget(_ slug: String) { editors[slug] = nil }
}

/// One page while somebody works on it. Every change saves itself a moment later.
@Observable
final class BioEditor {
    enum Part: String, CaseIterable, Hashable { case profile = "Profile", links = "Links", looks = "Appearance", numbers = "Insights", sharing = "Sharing", more = "More" }
    enum State: Equatable { case saved, waiting, saving, failed(String) }
    let slug: String
    @ObservationIgnored let workspace: Workspace
    /// The part of the settings that is open.
    var part = Part.profile
    private var stored: BioPage?
    private(set) var state = State.saved
    private(set) var problem: String?
    @ObservationIgnored private var revision = 0
    @ObservationIgnored private var timer: Task<Void, Never>?
    @ObservationIgnored private var sending: Task<Void, Never>?

    init(slug: String, workspace: Workspace) { (self.slug, self.workspace) = (slug, workspace) }

    var isLoaded: Bool { stored != nil }
    var page: BioPage {
        get { stored ?? BioPage.empty }
        set {
            guard stored != nil, newValue != stored else { return }
            stored = newValue
            revision += 1
            state = .waiting
            timer?.cancel()
            timer = Task { [weak self] in
                try? await Task.sleep(for: .seconds(0.7))
                if !Task.isCancelled { self?.save() }
            }
        }
    }

    func bind<Value>(_ path: WritableKeyPath<BioPage, Value>) -> Binding<Value> {
        Binding {
            self.page[keyPath: path]
        } set: {
            self.page[keyPath: path] = $0
        }
    }

    /// Takes the server's page, unless something here is not saved yet.
    func load() async {
        guard state == .saved else { return }
        let before = revision
        do {
            let page = try await workspace.bioPage(slug)
            if revision == before, state == .saved { (stored, problem) = (page, nil) }
        } catch is CancellationError {} catch { if stored == nil { problem = error.localizedDescription } }
    }

    func save() {
        timer?.cancel()
        guard state != .saved, sending == nil, let page = stored else { return }
        let sent = revision
        state = .saving
        sending = Task {
            var next = State.saved
            do { _ = try await workspace.saveBioPage(page, slug) } catch { next = .failed(error.localizedDescription) }
            sending = nil
            if revision == sent { state = next } else { state = .waiting; save() }
        }
    }
}
