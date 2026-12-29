import SwiftUI

/// What Viola does, in its own colours. The words are fixed in the website too.
struct ServicesView: View {
    private struct Service: Identifiable {
        var title: String
        var icon: String
        var color: Color
        var items: [String]
        var id: String { title }
    }
    private static let all = [
        Service(
            title: "Brand Identity", icon: "touchid", color: Color(hex: 0xBD6282),
            items: ["Brand Identity Development", "Logo Design & Visual Identity Systems", "Brand Guidelines & Creative Direction"]),
        Service(
            title: "Media Production", icon: "video", color: Color(hex: 0xCB6848),
            items: ["Content Production", "Professional Videography & Photography", "Video Production & Post-Production"]),
        Service(
            title: "Design & Visuals", icon: "paintpalette", color: Color(hex: 0x5968BB),
            items: ["Graphic Design & Marketing Visuals", "Motion Graphics & Animation", "3D Design, CGI & Visual Effects (VFX)"]),
        Service(
            title: "IT Technology", icon: "chevron.left.forwardslash.chevron.right", color: Color(hex: 0x438577),
            items: ["Website Design & Development", "Mobile Application Development", "UI/UX Design & Digital Product Interfaces"]),
        Service(title: "Business Systems", icon: "storefront", color: Color(hex: 0x9A732F), items: ["POS & Cashier Systems", "Digital Menu Systems For Restaurants & Cafes"]),
        Service(
            title: "Social Marketing", icon: "megaphone", color: Color(hex: 0x9565B0),
            items: ["Social Media & Campaign Management", "Digital Advertising & Ads Management", "Account Promotion & Sponsoring"]),
        Service(
            title: "Professional Printing", icon: "printer", color: Color(hex: 0x377EAA),
            items: ["Business Cards & Stationery", "Brochures, Flyers & Posters", "Packaging, Labels & Custom Print Solutions"]),
        Service(
            title: "Wedding Events", icon: "sparkles", color: Color(hex: 0xBA6273),
            items: ["Wedding Photography & Videography", "Engagement & Graduation Coverage", "Highlight Reels & Visual Storytelling"])
    ]
    @State private var opened: String?

    var body: some View {
        ScrollView {
            VStack(spacing: 10) {
                ForEach(Array(Self.all.enumerated()), id: \.element.id) { index, one in
                    let isOpen = opened == one.id
                    Button {
                        withAnimation(.snappy(duration: 0.4, extraBounce: 0.05)) { opened = isOpen ? nil : one.id }
                    } label: {
                        VStack(alignment: .leading, spacing: 0) {
                            HStack(spacing: 14) {
                                Image(systemName: one.icon).font(.system(size: 19, weight: .medium)).frame(width: 46, height: 46).background(
                                    .white.opacity(0.18), in: .rect(cornerRadius: 14))
                                Text(one.title).font(.title)
                                Spacer()
                                Image(systemName: "chevron.down").font(.system(size: 14, weight: .bold)).rotationEffect(.degrees(isOpen ? 180 : 0)).opacity(0.7)
                            }
                            if isOpen {
                                VStack(alignment: .leading, spacing: 11) {
                                    ForEach(one.items, id: \.self) { item in
                                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                                            Circle().fill(.white).frame(width: 5, height: 5).offset(y: -3); Text(item).font(.text).multilineTextAlignment(.leading)
                                        }
                                    }
                                }
                                .padding(.top, 18).padding(.leading, 6).transition(.opacity.combined(with: .move(edge: .top)))
                            }
                        }
                        .foregroundStyle(.white).padding(16).frame(maxWidth: .infinity, alignment: .leading)
                        .background(LinearGradient(colors: [one.color, one.color.opacity(0.72)], startPoint: .topLeading, endPoint: .bottomTrailing), in: .rect(cornerRadius: 22))
                        .clipShape(.rect(cornerRadius: 22))
                    }
                    .buttonStyle(.press).arriving(index).accessibilityAddTraits(isOpen ? .isSelected : [])
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 640).frame(maxWidth: .infinity)
        }
        .sensoryFeedback(.selection, trigger: opened)
        .navigationTitle("Viola Services").navigationBarTitleDisplayMode(.inline)
    }
}

struct PackagesView: View {
    private static let shared = ["Product & interior styling direction", "Monthly content planning and captions", "Moodboard & seasonal theme", "Targeted Ads Management"]
    private static let plans: [(name: String, items: [String])] = [
        ("STANDARD", ["4 Posts (Realistic Photo/Graphic)", "2 Reels", "Social Media Grid"]),
        ("PLUS", ["6 Posts (Realistic Photo/Graphic)", "3 Videos (Reel/Motion Visual/3D CGI)", "Social Media Grid and Story Design"]),
        ("PREMIUM", ["Unlimited Posts (Realistic Photo/Graphic)", "Unlimited Videos (Reel/Motion Visual/3D CGI)", "Social Media Grid and Story Design"])
    ]

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                ViolaFace().fill(Look.cream).frame(width: 54, height: 54).padding(.top, 6)
                Text("INVESTMENT & PACKAGES").font(.heading).tracking(1).multilineTextAlignment(.center).padding(.bottom, 8)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 14)], spacing: 14) {
                    ForEach(Array(Self.plans.enumerated()), id: \.element.name) { index, plan in
                        let isMain = index == 1
                        VStack(alignment: .leading, spacing: 14) {
                            Text(plan.name).font(.title).tracking(2).foregroundStyle(isMain ? Look.onCream : Look.cream).frame(maxWidth: .infinity, minHeight: 46).background(
                                isMain ? AnyShapeStyle(Look.cream) : AnyShapeStyle(Look.cream.opacity(0.1)), in: .rect(cornerRadius: 14))
                            Text("Deliverables").font(.small).foregroundStyle(Look.quiet)
                            ForEach(plan.items + Self.shared, id: \.self) { item in
                                HStack(alignment: .firstTextBaseline, spacing: 10) {
                                    Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(Look.cream);
                                    Text(item).font(plan.items.contains(item) ? .strong : .text)
                                }
                            }
                        }
                        .padding(18).frame(maxWidth: .infinity, alignment: .leading).background(Look.raised, in: .rect(cornerRadius: 24)).overlay {
                            RoundedRectangle(cornerRadius: 24).strokeBorder(isMain ? Look.cream.opacity(0.6) : .white.opacity(0.1))
                        }.arriving(index)
                    }
                }
                Text("Tailored Plans Available Upon Request").font(.strong).foregroundStyle(Look.quiet).padding(.vertical, 12)
            }
            .padding(.horizontal, 16).padding(.vertical, 8).frame(maxWidth: 1000).frame(maxWidth: .infinity)
        }
        .navigationTitle("Viola Packages").navigationBarTitleDisplayMode(.inline)
    }
}
