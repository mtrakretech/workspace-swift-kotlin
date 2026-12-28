import Foundation
@testable import WorkspaceCore

enum Fixtures {
    private static let folder = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../../../contract/fixtures").standardizedFileURL
    static func data(_ name: String) throws -> Data { try Data(contentsOf: folder.appending(path: "\(name).json")) }
    static func read<Value: Decodable>(_ name: String, as type: Value.Type = Value.self) throws -> Value { try JSONDecoder().decode(Value.self, from: data(name)) }
    static func props<Value: Decodable>(_ name: String, as type: Value.Type = Value.self) throws -> Value { try read(name, as: Page<Value>.self).props }
    private struct Page<Props: Decodable>: Decodable { var props: Props }

    static func html(_ name: String) throws -> Data {
        var text = String(decoding: try data(name), as: UTF8.self)
        for (letter, code) in [("&", "&amp;"), ("\"", "&quot;"), ("<", "&lt;"), ("'", "&#039;")] { text = text.replacingOccurrences(of: letter, with: code) }
        return Data("<!DOCTYPE html><div id=\"app\" data-page=\"\(text)\"></div>".utf8)
    }
}
