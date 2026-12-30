import Foundation
import WorkspaceCore

/// Reads the public files of a saved account's own website. It carries nothing about the person or the app: no cookies,
/// no passwords, no saved path, and only the closed protocol.
nonisolated enum SiteReader {
    private static let session: URLSession = {
        let settings = URLSessionConfiguration.ephemeral
        (settings.httpCookieStorage, settings.urlCredentialStorage, settings.urlCache) = (nil, nil, nil)
        (settings.httpShouldSetCookies, settings.httpCookieAcceptPolicy) = (false, .never)
        (settings.timeoutIntervalForRequest, settings.timeoutIntervalForResource) = (8, 15)
        settings.httpMaximumConnectionsPerHost = 2
        // What every web view of an iPhone says, without the app's name, the phone's version or the person's language.
        settings.httpAdditionalHeaders = [
            "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148", "Accept-Language": "en"
        ]
        return URLSession(configuration: settings)
    }()

    /// Follows the site only to its own other addresses.
    private final class Guide: NSObject, URLSessionTaskDelegate {
        let site: URL
        init(_ site: URL) { self.site = site }
        /// With a handler, because Swift 6.4 cannot compile the async form in a type that belongs to no actor.
        func urlSession(
            _ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
            completionHandler done: @escaping @Sendable (URLRequest?) -> Void
        ) {
            guard let url = request.url.flatMap({ SiteIconFinder.allowed($0, for: site) }) else { return done(nil) }
            var next = request
            next.url = url
            Task { [next] in done(await SiteReader.isPublic(url) ? next : nil) }
        }
    }

    @concurrent static func read(_ url: URL, _ kind: SiteIconFinder.Kind, of site: URL) async throws -> (data: Data, url: URL)? {
        guard await isPublic(url) else { return nil }
        let (bytes, answer) = try await session.bytes(from: url, delegate: Guide(site))
        defer { bytes.task.cancel() }
        guard let answer = answer as? HTTPURLResponse, answer.statusCode == 200, kind == .page || answer.expectedContentLength <= kind.most else { return nil }
        var data = Data()
        let end = Data("</head>".utf8)
        for try await byte in bytes {
            data.append(byte)
            if kind == .page {
                // The icons stand in the head. The rest of the page is not needed.
                if data.count == kind.most || (byte == 62 && String(decoding: data.suffix(end.count), as: UTF8.self).lowercased() == "</head>") { break }
            } else if data.count > kind.most {
                return nil
            }
        }
        return (data, answer.url ?? url)
    }

    /// Asks where a name leads before anything is sent there, so a public name cannot open the office router.
    private static func isPublic(_ url: URL) async -> Bool {
        guard let host = url.host() else { return false }
        return await withCheckedContinuation { done in
            DispatchQueue.global(qos: .utility).async {
                var hints = addrinfo(), first: UnsafeMutablePointer<addrinfo>?
                hints.ai_socktype = SOCK_STREAM
                // Without an answer the request itself says that the phone is offline.
                guard getaddrinfo(host, nil, &hints, &first) == 0 else { return done.resume(returning: true) }
                defer { freeaddrinfo(first) }
                var next = first, isPublic = true
                while let one = next?.pointee {
                    if one.ai_family == AF_INET {
                        one.ai_addr.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { place in
                            isPublic = isPublic && SiteAddress.isPublic(number: withUnsafeBytes(of: place.pointee.sin_addr) { Array($0) })
                        }
                    } else if one.ai_family == AF_INET6 {
                        one.ai_addr.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { place in
                            isPublic = isPublic && SiteAddress.isPublic(number: withUnsafeBytes(of: place.pointee.sin6_addr) { Array($0) })
                        }
                    }
                    next = one.ai_next
                }
                done.resume(returning: isPublic)
            }
        }
    }
}
