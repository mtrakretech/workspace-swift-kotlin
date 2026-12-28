import SwiftUI
import WebKit
import WorkspaceCore

/// Viola AI still opens as the website's page. Its own screen comes with its stage of the build.
struct AssistantView: View {
    var body: some View { SitePage(title: "Viola AI", path: "/") }
}

/// A page of our own website inside the app, with the person's session. It never leaves our address: every other link
/// opens in Safari, where this session is not known.
struct SitePage: View {
    var title: String
    var path: String
    @State private var page: PageHolder?

    var body: some View {
        ZStack {
            if let page {
                WebView(page.page).webViewBackForwardNavigationGestures(.enabled).ignoresSafeArea(edges: .bottom)
                if page.hasFailed { Quiet(icon: "wifi.slash", title: "This page could not be opened", words: "Check your connection and try again.", retry: page.reload).background(Look.night) }
            }
        }
        .overlay(alignment: .top) {
            if let page, page.page.isLoading { ProgressView(value: page.page.estimatedProgress).tint(Look.cream) }
        }
        .navigationTitle(title).navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Load again", systemImage: "arrow.clockwise") { page?.reload() } } }
        .task {
            guard page == nil, let address = URL(string: path, relativeTo: AppModel.site)?.absoluteURL, address.host() == AppModel.site.host() else { return }
            await Browser.lend(to: WKWebsiteDataStore.default().httpCookieStore, for: AppModel.site)
            let holder = PageHolder(address)
            page = holder
            await holder.load()
        }
    }
}

@Observable
final class PageHolder {
    let page: WebPage
    private(set) var hasFailed = false
    @ObservationIgnored private let address: URL

    init(_ address: URL) {
        self.address = address
        page = WebPage(navigationDecider: OwnSiteOnly())
        page.customUserAgent = Browser.userAgent
    }

    func load() async {
        hasFailed = false
        do {
            for try await _ in page.load(URLRequest(url: address)) {}
        } catch is CancellationError {
        } catch {
            // A page that took over in the middle is no failure.
            hasFailed = page.url == nil
        }
    }

    func reload() { Task { await load() } }
}

private struct OwnSiteOnly: WebPage.NavigationDeciding {
    mutating func decidePolicy(for action: WebPage.NavigationAction, preferences: inout WebPage.NavigationPreferences) async -> WKNavigationActionPolicy {
        guard let url = action.request.url else { return .cancel }
        if url.host() == AppModel.site.host(), url.scheme == "https" { return .allow }
        // Frames of other sites (a video in a page) stay inside; only a whole page of another site goes to Safari.
        if let target = action.target, !target.isMainFrame { return .allow }
        if ["https", "http", "mailto", "tel"].contains(url.scheme) { await UIApplication.shared.open(url) }
        return .cancel
    }
}
