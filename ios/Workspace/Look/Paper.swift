import SwiftUI
import UIKit
import WorkspaceCore

/// Text on A4 pages, as a PDF to print or share.
enum Paper {
    private nonisolated final class Pages: UIPrintPageRenderer {
        override var paperRect: CGRect { CGRect(x: 0, y: 0, width: 595, height: 842) }
        override var printableRect: CGRect { paperRect.insetBy(dx: 48, dy: 54) }
    }

    struct Line {
        enum Kind { case title, heading, label, text }
        var kind: Kind
        var text: String
        init(_ kind: Kind, _ text: String) { (self.kind, self.text) = (kind, text) }
    }

    static func pdf(_ lines: [Line]) -> Data {
        let all = NSMutableAttributedString()
        for line in lines {
            let style = NSMutableParagraphStyle()
            style.baseWritingDirection = line.text.readsFromRight ? .rightToLeft : .leftToRight
            style.alignment = line.text.readsFromRight ? .right : .left
            let (size, weight, color, before, after): (CGFloat, Font.Weight, UIColor, CGFloat, CGFloat) =
                switch line.kind {
                case .title: (24, .bold, .black, 0, 6)
                case .heading: (15, .semibold, UIColor(red: 0.55, green: 0.44, blue: 0.13, alpha: 1), 16, 4)
                case .label: (9, .medium, .darkGray, 7, 1)
                case .text: (11, .regular, .black, 0, 2)
                }
            (style.paragraphSpacingBefore, style.paragraphSpacing, style.lineSpacing) = (before, after, 2)
            all.append(
                NSAttributedString(string: line.text + "\n", attributes: [.font: UIFont.viola(size, weight).withSize(size), .foregroundColor: color, .paragraphStyle: style]))
        }
        let pages = Pages()
        pages.addPrintFormatter(UISimpleTextPrintFormatter(attributedText: all), startingAtPageAt: 0)
        return UIGraphicsPDFRenderer(bounds: pages.paperRect).pdfData { file in
            for page in 0 ..< max(1, pages.numberOfPages) {
                file.beginPage()
                pages.drawPage(at: page, in: pages.paperRect)
            }
        }
    }

    /// A file with a readable name in a folder that the phone empties itself.
    static func file(_ data: Data, named name: String) -> URL? {
        let safe = name.components(separatedBy: CharacterSet(charactersIn: "/\\:?%*|\"<>\n")).joined(separator: " ")
        let place = FileManager.default.temporaryDirectory.appending(path: safe)
        do { try data.write(to: place, options: .atomic) } catch { return nil }
        return place
    }

    /// The phone's own print sheet, which also makes and shares PDF files.
    static func printOut(_ data: Data, named name: String) {
        let printer = UIPrintInteractionController.shared, job = UIPrintInfo(dictionary: nil)
        (job.jobName, job.outputType) = (name, .general)
        (printer.printInfo, printer.printingItem) = (job, data)
        printer.present(animated: true)
    }
}
