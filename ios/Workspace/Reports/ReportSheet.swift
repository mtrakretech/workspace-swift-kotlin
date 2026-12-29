import SwiftUI
import UIKit
import WorkspaceCore

/// The two printed sheets of Reports: the numbers of every client, or only what each package holds.
enum ReportSheet: Drawn {
    static func pdf(_ report: ReportPage, isPackages: Bool, logos: [Int: UIImage]) -> Data {
        let ink = UIColor(white: 0.098, alpha: 1), left = mm(14), right = mm(196), row = mm(isPackages ? 13 : 8), head = mm(isPackages ? 42 : 70), bottom = mm(279)
        // The first page also carries the title, so fewer rows fit on it.
        var rest = report.printedPackages[...], parts: [[ReportPage.Package]] = []
        repeat {
            let most = Int((bottom - (parts.isEmpty ? head : mm(18))) / row) - 1
            parts.append(Array(rest.prefix(most)))
            rest = rest.dropFirst(most)
        } while !rest.isEmpty

        let
            columns: [(name: String, place: CGFloat)] =
                isPackages ? [("Designs", 0.73), ("Reels", 0.91)] : [("Designs", 0.45), ("Reels", 0.6), ("Stories", 0.75), ("Coverage", 0.9)],
            at: At = isPackages ? .center : .start
        func x(_ part: CGFloat) -> CGFloat { left + (right - left) * part }
        return UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: mm(210), height: mm(297))).pdfData { file in
            let context = file.cgContext
            func line(_ y: CGFloat) {
                context.setStrokeColor(UIColor(white: 0.8, alpha: 1).cgColor); context.setLineWidth(0.75); context.move(to: CGPoint(x: left, y: y));
                context.addLine(to: CGPoint(x: right, y: y)); context.strokePath()
            }
            for (page, clients) in parts.enumerated() {
                file.beginPage()
                var y = page == 0 ? head : mm(18)
                if page == 0 { title(context, report, isPackages, ink, left, right) }
                write(text("Client", 9, ink, bold: true), left + mm(2), y + row / 2)
                for column in columns { write(text(column.name, 9, ink, bold: true), x(column.place), y + row / 2, at) }
                line(y + row)
                for client in clients {
                    y += row
                    let middle = y + row / 2, name = text(client.name, 9, ink, bold: true, most: x(isPackages ? 0.6 : 0.42) - left - mm(isPackages ? 13 : 2))
                    if isPackages {
                        let frame = CGRect(x: left + mm(2), y: middle - mm(4.5), width: mm(9), height: mm(9))
                        if let logo = logos[client.id] {
                            picture(logo, in: frame)
                        } else {
                            write(text(String(client.name.prefix(2)).uppercased(), 9, ink), frame.midX, middle, .center)
                        }
                    }
                    write(name, left + mm(isPackages ? 13 : 2), middle)
                    let values =
                        isPackages
                        ? ["\(client.designs.quota)", "\(client.reels.quota)"]
                        : [client.designs, client.reels, client.stories].map { "\($0.scheduled) / \($0.quota)" } + [client.hasPackage ? "\(client.progress)%" : "—"]
                    for (value, column) in zip(values, columns) { write(text(value, 9, ink), x(column.place), middle, at) }
                    line(y + row)
                }
                if clients.isEmpty { write(text("No active clients match these filters.", 10, ink), left, y + row * 1.6) }
                if page == parts.count - 1, !isPackages {
                    write(text("Counts shown against package targets. Reel coverage includes saved production recordings.", 9, ink), left, min(y + row + mm(8), mm(285)))
                }
            }
        }
    }
    private static func title(_ context: CGContext, _ report: ReportPage, _ isPackages: Bool, _ ink: UIColor, _ left: CGFloat, _ right: CGFloat) {
        if isPackages {
            write(text("Viola Client package", 20, ink, bold: true), left, mm(20))
            write(text(report.packageMonth, 11, ink), left, mm(29))
            return
        }
        write(text("VIOLA WORKSPACE / CLIENT REPORT", 8.5, ink), left, mm(17))
        write(text("Design & Video Report", 25, ink, bold: true), left, mm(26))
        write(text(report.packageMonth, 10, ink), left, mm(36))
        context.setFillColor(UIColor(red: 0.608, green: 0.49, blue: 0.259, alpha: 1).cgColor)
        context.fill(CGRect(x: left, y: mm(42), width: right - left, height: 2.25))
        write(
            text(
                "Designs: \(report.designs.completed) completed / \(report.designs.planned) total · Reels: \(report.reels.completed) posted / \(report.reels.planned) planned", 10,
                ink), left, mm(50))
        write(text("Client breakdown", 15, ink, bold: true), left, mm(61))
    }
}

/// Paper and tables at the end of the numbers.
struct PaperButtons: View {
    var page: ReportPage
    var model: ReportsModel
    @Environment(SignedIn.self) private var person
    @State private var isBusy = false
    @State private var table: URL?

    var body: some View {
        VStack(spacing: 10) {
            HStack(spacing: 10) {
                QuietButton(title: "Print data", icon: "printer") { print(isPackages: false) }
                QuietButton(title: "Print packages", icon: "printer") { print(isPackages: true) }
            }
            if person.access.canExportProduction { QuietButton(title: "Production table", icon: "tablecells", tint: Look.cream) { fetch() } }
        }
        .disabled(isBusy).padding(.top, 8)
        .sheet(
            isPresented: Binding {
                table != nil
            } set: {
                if !$0 { table = nil }
            }
        ) { if let table { ShareSheet(items: [table]) } }
    }
    private func print(isPackages: Bool) {
        isBusy = true
        Task {
            var logos: [Int: UIImage] = [:]
            // Only the package sheet shows logos. One that does not come leaves its letters.
            if isPackages { for one in page.printedPackages { logos[one.id] = await Pictures.shared.picture(one.logo, side: 120) } }
            Paper.printOut(
                ReportSheet.pdf(page, isPackages: isPackages, logos: logos), named: "\(isPackages ? "Viola Client package" : "Design and Video Report") \(page.packageMonth)")
            isBusy = false
        }
    }
    private func fetch() {
        isBusy = true
        let month = Month(of: model.range.from)
        Task {
            do { table = try await Downloads.file(person.workspace.productionTable(month, client: model.clientId), named: "Production Team - \(month.text).csv") } catch {
                person.tell("The table could not be loaded.", isProblem: true)
            }
            isBusy = false
        }
    }
}
