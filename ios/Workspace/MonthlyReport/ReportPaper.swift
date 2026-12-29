import SwiftUI
import UIKit
import WorkspaceCore

/// The finished report on A4 pages, drawn by the phone in the website's own design: one opening page for each client,
/// then nine posts on a page.
enum ReportPaper {
    static let size = CGSize(width: 794, height: 1123)

    /// Everything the pages show, loaded before they are drawn.
    struct Sheet {
        var client: ReportStudio.Client
        var posts: [ReportStudio.Post]
        var package: ReportStudio.Package
        var logo: UIImage?
        var pictures: [String: UIImage]
    }

    static func make(
        _ clients: [ReportStudio.Client], _ studio: ReportStudio, plans: [ReportPlan], logos: [String: String], workspace: Workspace, step: (Double) -> Void
    ) async -> URL? {
        var sheets: [Sheet] = []
        for (index, client) in clients.enumerated() {
            let posts = studio.posts(of: client)
            var pictures: [String: UIImage] = [:]
            // A few at a time: the server fetches each of them from Instagram first.
            for start in stride(from: 0, to: posts.count, by: 6) {
                await withTaskGroup(of: (String, UIImage?).self) { group in
                    for post in posts[start ..< min(start + 6, posts.count)] { group.addTask { (post.id, await picture(of: post, workspace)) } }
                    for await (id, picture) in group { pictures[id] = picture }
                }
                if Task.isCancelled { return nil }
                let share = Double(min(start + 6, posts.count)) / Double(posts.count)
                step((Double(index) + share) / Double(clients.count))
            }
            var logo = await Pictures.shared.picture(logos[client.calendarId], side: 300)
            if logo == nil, ReportStudio.Channel.instagram.owns(client[.instagram]) {
                logo = await Pictures.shared.picture(workspace.profilePicture(client[.instagram]).absoluteString, side: 300)
            }
            sheets.append(Sheet(client: client, posts: posts, package: studio.package(of: client, posts: posts, plans: plans), logo: logo, pictures: pictures))
        }
        let file = NSMutableData()
        var box = CGRect(origin: .zero, size: CGSize(width: 595.28, height: 841.89))
        guard let to = CGDataConsumer(data: file), let paper = CGContext(consumer: to, mediaBox: &box, nil) else { return nil }
        var number = 0
        func draw(_ page: some View) {
            let drawer = ImageRenderer(content: page.frame(width: size.width, height: size.height).environment(\.colorScheme, .dark).environment(\.layoutDirection, .leftToRight))
            drawer.proposedSize = ProposedViewSize(size)
            drawer.render { _, render in
                paper.beginPDFPage(nil)
                paper.scaleBy(x: box.width / size.width, y: box.height / size.height)
                render(paper)
                paper.endPDFPage()
            }
        }
        for sheet in sheets {
            number += 1
            draw(FirstPage(sheet: sheet, settings: studio.settings, number: number))
            let rest = Array(sheet.posts.dropFirst(3))
            for start in stride(from: 0, to: rest.count, by: 9) {
                number += 1
                draw(PostsPage(sheet: sheet, posts: Array(rest[start ..< min(start + 9, rest.count)]), settings: studio.settings, number: number))
            }
        }
        paper.closePDF()
        return Paper.file(file as Data, named: studio.fileName(clients.count == 1 ? clients[0] : nil) + ".pdf")
    }

    static func picture(of post: ReportStudio.Post, _ workspace: Workspace, side: CGFloat = 460) async -> UIImage? {
        for address in post.pictures.prefix(3) { if let picture = await Pictures.shared.picture(workspace.postPicture(address).absoluteString, side: side) { return picture } }
        return nil
    }

    // MARK: The pages

    private static let paper = Color(hex: 0x101418), box = Color(hex: 0x191D21), edge = Color(hex: 0x2B3037), ink = Color(hex: 0xF3F1E9), gold = Color(hex: 0xEFE7BC),
        soft = Color(hex: 0xA5A8B2)

    private static func face(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font { Font(UIFont.viola(size, weight).withSize(size)) }

    private struct FirstPage: View {
        var sheet: Sheet
        var settings: ReportStudio.Settings
        var number: Int

        var body: some View {
            let client = sheet.client
            VStack(alignment: .leading, spacing: 0) {
                Words(client.name).font(face(17, .bold)).kerning(1).foregroundStyle(ink)
                Text("\(client.handle.ifEmpty(client.name)) · \(settings.range)").font(face(12, .medium)).foregroundStyle(soft).padding(.top, 6)
                Text(settings.period).font(face(settings.isWeekly ? 34 : 46, .bold)).foregroundStyle(ink).lineLimit(1).minimumScaleFactor(0.5).padding(.top, 18)
                Text("Content publication overview").font(face(22, .medium)).foregroundStyle(gold).padding(.top, 7).padding(.bottom, 18)
                HStack(alignment: .top, spacing: 20) {
                    brand("Client", client.name) {
                        if let logo = sheet.logo {
                            Image(uiImage: logo).resizable().scaledToFit().frame(maxWidth: 128, maxHeight: 120)
                        } else {
                            Text(client.name.initials).font(face(44)).foregroundStyle(gold)
                        }
                    }
                    brand("Marketing and Technology Agency", settings.agency.capitalized) {
                        Image("violaFace").resizable().renderingMode(.template).scaledToFit().foregroundStyle(.white).frame(maxWidth: 128, maxHeight: 104)
                    }
                }
                table.padding(.top, 18)
                HStack(spacing: 8) {
                    total("photo", "DESIGN", sheet.package.published.designs); total("movieclapper", "REELS", sheet.package.published.reels);
                    total("checkmark.circle", "TOTAL POSTED", sheet.posts.count)
                }.padding(.top, 10)
                if let note = client.note {
                    Words(NoteText.plain(note)).font(face(12)).foregroundStyle(ink).lineLimit(8).padding(14).frame(maxWidth: .infinity, alignment: .leading).background(
                        box, in: .rect(cornerRadius: 8)
                    ).overlay(alignment: .leading) { gold.frame(width: 3) }.padding(.top, 10)
                }
                if sheet.posts.isEmpty {
                    Text("No published posts in this date range.").font(face(13)).foregroundStyle(soft).frame(maxWidth: .infinity, minHeight: 80).background(
                        box, in: .rect(cornerRadius: 14)
                    ).padding(.top, 12)
                } else {
                    Grid3(posts: Array(sheet.posts.prefix(3)), pictures: sheet.pictures).padding(.top, 12)
                }
                Spacer(minLength: 0)
                HStack {
                    Text("Data checked \(Day(settings.checked).map { Clock.shortDay($0.start) + " \($0.year)" } ?? "—")"); Spacer(); Text("Page \(number)")
                }.font(face(10)).foregroundStyle(soft)
            }
            .padding(EdgeInsets(top: 58, leading: 68, bottom: 46, trailing: 68)).frame(width: size.width, height: size.height, alignment: .topLeading).background(paper)
        }

        private func brand(_ title: String, _ name: String, @ViewBuilder _ mark: () -> some View) -> some View {
            VStack(spacing: 10) {
                Text(title).font(face(11, .medium)).foregroundStyle(soft).frame(maxWidth: .infinity, minHeight: 38).background(box, in: .rect(cornerRadius: 8)).overlay {
                    RoundedRectangle(cornerRadius: 8).strokeBorder(edge)
                }
                mark().frame(maxWidth: .infinity).frame(height: 144).padding(16).background(box, in: .rect(cornerRadius: 12)).overlay {
                    RoundedRectangle(cornerRadius: 12).strokeBorder(edge)
                }
                Words(name).font(face(12, .bold)).foregroundStyle(ink).lineLimit(1).frame(maxWidth: .infinity, minHeight: 40).background(box, in: .rect(cornerRadius: 8)).overlay {
                    RoundedRectangle(cornerRadius: 8).strokeBorder(edge)
                }
            }
        }

        private var table: some View {
            VStack(alignment: .leading, spacing: 6) {
                Words(sheet.client.name).font(face(22, .bold))
                Text(settings.isWeekly ? "Published and scheduled in the selected period" : "Posted this month · Monthly package").font(face(12)).foregroundStyle(soft)
                row("Content", "Published", settings.isWeekly ? "Scheduled in Calendar" : "Monthly package", isHead: true)
                row("Designs", "\(sheet.package.published.designs)", sheet.package.target.map { "\($0.designs)" } ?? "Not set")
                row("Reels", "\(sheet.package.published.reels)", sheet.package.target.map { "\($0.reels)" } ?? "Not set")
                Text("One carousel counts as one published design.\(settings.isWeekly ? " Calendar counts use scheduled publication dates." : "")").font(face(12)).foregroundStyle(
                    soft)
            }
            .foregroundStyle(ink).padding(18).frame(maxWidth: .infinity, alignment: .leading).overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Color(hex: 0x364048)) }
        }

        private func row(_ name: String, _ first: String, _ second: String, isHead: Bool = false) -> some View {
            VStack(spacing: 0) {
                HStack {
                    Text(name).font(face(15, .semibold)).frame(maxWidth: .infinity, alignment: .leading);
                    ForEach([first, second], id: \.self) { Text($0).font(face(15, isHead ? .semibold : .bold)).frame(maxWidth: .infinity, alignment: .leading) }
                }.padding(.vertical, 8)
                Color(hex: 0x343C44).frame(height: 1)
            }
        }

        private func total(_ icon: String, _ name: String, _ count: Int) -> some View {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.system(size: 20)).foregroundStyle(.white)
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).font(face(9, .bold)).foregroundStyle(soft); Text("\(count)").font(face(24, .bold)).foregroundStyle(ink)
                }
                Spacer(minLength: 0)
            }
            .padding(12).frame(maxWidth: .infinity).background(box, in: .rect(cornerRadius: 8))
        }
    }

    private struct PostsPage: View {
        var sheet: Sheet
        var posts: [ReportStudio.Post]
        var settings: ReportStudio.Settings
        var number: Int

        var body: some View {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 10) {
                    if let logo = sheet.logo { Image(uiImage: logo).resizable().scaledToFit().frame(width: 28, height: 28) }
                    Text(sheet.client.handle.ifEmpty(sheet.client.name)).font(face(23, .bold)).foregroundStyle(ink)
                }
                Text(settings.range).font(face(12, .medium)).foregroundStyle(soft).padding(.top, 6).padding(.bottom, 18)
                Grid3(posts: posts, pictures: sheet.pictures)
                Spacer(minLength: 0)
                HStack {
                    Image("violaFace").resizable().renderingMode(.template).scaledToFit().frame(width: 14, height: 12)
                    Text("Prepared by \(settings.agency)")
                    Spacer()
                    Text("Page \(number)")
                }
                .font(face(10, .medium)).foregroundStyle(soft)
            }
            .padding(EdgeInsets(top: 64, leading: 68, bottom: 53, trailing: 68)).frame(width: size.width, height: size.height, alignment: .topLeading).background(paper)
        }
    }

    /// Three posts in a row. The whole card opens the post.
    private struct Grid3: View {
        var posts: [ReportStudio.Post]
        var pictures: [String: UIImage]
        private let side: CGFloat = (794 - 136 - 30) / 3

        var body: some View {
            VStack(alignment: .leading, spacing: 15) {
                ForEach(Array(stride(from: 0, to: posts.count, by: 3)), id: \.self) { start in
                    HStack(alignment: .top, spacing: 15) { ForEach(posts[start ..< min(start + 3, posts.count)]) { card($0) } }
                }
            }
        }

        private func card(_ post: ReportStudio.Post) -> some View {
            VStack(spacing: 0) {
                ZStack {
                    box
                    if let picture = pictures[post.id] {
                        Image(uiImage: picture).resizable().scaledToFill()
                    } else {
                        Text("Preview unavailable").font(face(11)).foregroundStyle(soft)
                    }
                }
                .frame(width: side, height: side).clipped()
                HStack {
                    Text(post.moment.map(Clock.shortDay) ?? "").font(face(11.5, .bold)).foregroundStyle(ink); Spacer();
                    Text(post.kind.rawValue).font(face(9.5)).foregroundStyle(soft)
                }.padding(10)
            }
            .frame(width: side).background(box).clipShape(.rect(cornerRadius: 3))
        }
    }
}
