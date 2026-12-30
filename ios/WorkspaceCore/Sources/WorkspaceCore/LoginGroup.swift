import Foundation

/// A service with every account the team has there. The server keeps each account by itself.
public struct LoginGroup: Identifiable, Equatable, Sendable {
    public let id: String
    public var logins: [Login]

    /// Accounts of the same website belong together, and one without a website joins those with its name. The order stays the server's.
    public static func groups(of logins: [Login]) -> [LoginGroup] {
        func folded(_ login: Login) -> String { login.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
        var sites: [String: String] = [:]
        for one in logins { if let host = SiteAddress.host(one.url), sites[folded(one)] == nil { sites[folded(one)] = host } }
        var groups: [LoginGroup] = [], places: [String: Int] = [:]
        for one in logins {
            let name = folded(one)
            let key = SiteAddress.host(one.url).map { "site \($0)" } ?? (name.isEmpty ? "account \(one.id ?? 0)" : sites[name].map { "site \($0)" } ?? "name \(name)")
            if let place = places[key] {
                groups[place].logins.append(one)
            } else {
                places[key] = groups.count
                groups.append(LoginGroup(id: key, logins: [one]))
            }
        }
        return groups
    }

    /// The website that most likely has the icon.
    public var url: String { logins.first { SiteAddress.host($0.url) != nil }?.url ?? "" }

    /// "Studio AI", "Studio AI 2" and "Studio AI for reels" are one "Studio AI". Without a common word the website gives its name.
    public var name: String {
        let names = logins.map { $0.name.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        guard let first = names.first else { return SiteAddress.host(url) ?? "" }
        let words = names.map { $0.split(whereSeparator: \.isWhitespace).map(String.init) }
        var common = words[0]
        for other in words.dropFirst() { common = zip(common, other).prefix { $0.lowercased() == $1.lowercased() }.map(\.0) }
        return common.isEmpty ? SiteAddress.host(url) ?? first : common.joined(separator: " ")
    }

    /// The accounts a search means: all of them for the service's own name or website, otherwise the ones that hold the words.
    public func found(_ search: String) -> [Login] {
        let search = search.trimmingCharacters(in: .whitespacesAndNewlines)
        if search.isEmpty || name.localizedStandardContains(search) || SiteAddress.host(url)?.localizedStandardContains(search) == true { return logins }
        return logins.filter { $0.name.localizedStandardContains(search) || $0.email.localizedStandardContains(search) }
    }

    /// The start of another account here.
    public var another: Login {
        var login = Login()
        (login.name, login.url) = (name, url)
        return login
    }
}
