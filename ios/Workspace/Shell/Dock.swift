import SwiftUI
import WorkspaceCore

/// Home, Calendar, Tools and Profile in one capsule, and the chats in a circle of their own. Scrolling down leaves only the
/// open circle at the left. Calendar opens a small menu of the parts beside it.
struct Dock: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @Namespace private var glass
    static let height: CGFloat = 68
    private let circle: CGFloat = 54

    var body: some View {
        let isSmall = navigator.isDockSmall && !navigator.isMenuOpen
        GlassEffectContainer(spacing: 10) {
            HStack(alignment: .bottom, spacing: 10) {
                VStack(spacing: 0) {
                    if navigator.isMenuOpen { menu.transition(.opacity.combined(with: .scale(scale: 0.9, anchor: .bottom))) }
                    HStack(spacing: 4) {
                        ForEach(AppTab.capsule, id: \.self) { tab in
                            if !isSmall || tab == shownTab { item(tab) }
                        }
                    }
                    .padding(7)
                }
                .frame(width: navigator.isMenuOpen ? 260 : nil)
                .glassEffect(.regular.interactive(), in: .rect(cornerRadius: navigator.isMenuOpen ? 30 : 34))
                .glassEffectID("capsule", in: glass)
                if !isSmall {
                    chats.glassEffect(.regular.interactive(), in: .circle).glassEffectID("chats", in: glass)
                } else {
                    Spacer(minLength: 0)
                }
            }
        }
        .frame(maxWidth: isSmall ? .infinity : nil, alignment: .leading)
        .padding(.horizontal, 20).padding(.bottom, 6)
        .animation(isCalm ? nil : .snappy(duration: 0.36, extraBounce: 0.05), value: isSmall)
        .animation(isCalm ? nil : .snappy(duration: 0.34), value: navigator.isMenuOpen)
        .animation(isCalm ? nil : .snappy(duration: 0.4, extraBounce: 0.08), value: navigator.tab)
        .sensoryFeedback(.impact(weight: .light), trigger: navigator.presses)
        .accessibilityElement(children: .contain).accessibilityAddTraits(.isTabBar)
    }

    /// The chats have no place in the capsule, so the small dock shows Home while they are open.
    private var shownTab: AppTab { navigator.tab == .chats ? .home : navigator.tab }

    private func item(_ tab: AppTab) -> some View {
        let isOpen = navigator.isMenuOpen ? tab == .calendar : tab == navigator.tab
        let badge = tab == .calendar && !navigator.isMenuOpen && person.access.canOpen(.production) ? person.updates.value?.production ?? 0 : 0
        return Button {
            navigator.press(tab, hasMenu: !parts.isEmpty)
        } label: {
            DockGlyph(icon: icon(of: tab), isFilled: isOpen, hole: Look.cream)
                .foregroundStyle(isOpen ? Look.onCream : .white)
                .frame(width: circle, height: circle)
                .background {
                    if isOpen { Circle().fill(Look.cream).matchedGeometryEffect(id: "open", in: glass) }
                }
                .overlay(alignment: .topTrailing) { Unread(count: badge).offset(x: 1, y: 3) }
                .contentShape(.circle)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(tab.title).accessibilityAddTraits(isOpen ? .isSelected : [])
    }

    private func icon(of tab: AppTab) -> DockIcon {
        switch tab {
        case .home, .chats: .home
        case .tools: .tools
        case .profile: .profile
        case .calendar:
            // The icon of the part that is open beside the calendar.
            switch navigator.stacks[.calendar]?.first {
            case .production, .clientProduction: .production
            case .reports, .lateWork: .reports
            case .spaces, .space: .spaces
            default: .calendar
            }
        }
    }

    private var chats: some View {
        let isOpen = navigator.tab == .chats
        return Button {
            navigator.press(.chats, hasMenu: false)
        } label: {
            DockGlyph(icon: .chats, isFilled: isOpen, size: 26).foregroundStyle(isOpen ? Look.onCream : .white)
                .frame(width: circle, height: circle)
                .background { if isOpen { Circle().fill(Look.cream) } }
                .padding(7).overlay(alignment: .topTrailing) { Unread(count: person.chats.chats.unread).offset(x: -5, y: 7) }.contentShape(.circle)
        }
        .buttonStyle(.plain).accessibilityLabel("Chats").accessibilityAddTraits(isOpen ? .isSelected : [])
    }

    private struct PartOfCalendar: Identifiable {
        var area: Area
        var title: String
        var icon: DockIcon
        var color: Color
        var id: Area { area }
    }

    /// Only the ones this person may open. With the calendar alone there is no menu.
    private var parts: [PartOfCalendar] {
        let all = [
            PartOfCalendar(area: .calendar, title: "Calendar", icon: .calendar, color: Color(hex: 0x49C1FA)),
            PartOfCalendar(area: .production, title: "Production", icon: .production, color: Color(hex: 0xFB6478)),
            PartOfCalendar(area: .spaces, title: "Spaces", icon: .spaces, color: Color(hex: 0xC79AFA)),
            PartOfCalendar(area: .reports, title: "Reports", icon: .reports, color: Color(hex: 0x70D4C9))
        ].filter { person.access.canOpen($0.area) }
        return all.count > 1 ? all : []
    }

    private var menu: some View {
        HStack(alignment: .top, spacing: 8) {
            ForEach(parts) { part in
                let isOpen = navigator.tab == .calendar && icon(of: .calendar) == part.icon
                Button {
                    navigator.openPart(part.area)
                } label: {
                    VStack(spacing: 7) {
                        DockGlyph(icon: part.icon, isFilled: true, hole: Color(hex: 0x222225), size: 26).foregroundStyle(part.color)
                            .frame(maxWidth: .infinity).aspectRatio(1, contentMode: .fit)
                            .background(isOpen ? Look.cream.opacity(0.14) : .white.opacity(0.06), in: .rect(cornerRadius: 15))
                            .overlay(alignment: .topTrailing) { if part.area == .production { Unread(count: person.updates.value?.production ?? 0).offset(x: 4, y: -5) } }
                        Text(part.title).font(.viola(11, .medium, .caption2)).foregroundStyle(isOpen ? Look.cream : Color(hex: 0xC5C5CB)).lineLimit(1).minimumScaleFactor(0.8)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.press).accessibilityAddTraits(isOpen ? .isSelected : [])
            }
        }
        .padding(.horizontal, 12).padding(.top, 16).padding(.bottom, 8)
    }
}

/// Search, notifications and the way to the reminders: three pieces of glass in the middle of the top.
/// Pressing search lets its capsule flow out into ``SearchPanel``; closing it flows back.
struct TopBar: View {
    @Environment(SignedIn.self) private var person
    @Environment(Navigator.self) private var navigator
    @Environment(\.accessibilityReduceMotion) private var isCalm
    @Namespace private var glass
    static let height: CGFloat = 52

    var body: some View {
        GlassEffectContainer(spacing: 8) {
            if navigator.isSearching {
                SearchPanel().frame(maxWidth: 620).glassEffect(.regular, in: .rect(cornerRadius: Self.height / 2)).glassEffectID("search", in: glass).padding(.horizontal, 14)
            } else {
                buttons
            }
        }
        // Glass cuts what stands over its edge while a page scrolls behind it, so the number is no part of the glass.
        .overlayPreferenceValue(BellPlace.self) { bell in
            GeometryReader { space in
                if let bell, !navigator.isSearching {
                    let place = space[bell]
                    Color.clear.frame(width: place.width, height: place.height).overlay(alignment: .topTrailing) { Unread(count: unread).fixedSize().offset(x: 2, y: -2) }
                        .offset(x: place.minX, y: place.minY)
                }
            }
            .allowsHitTesting(false).accessibilityHidden(true)
        }
        .padding(.top, 6)
        .animation(isCalm ? nil : .snappy(duration: 0.42, extraBounce: 0.06), value: navigator.isSearching)
        .sensoryFeedback(.impact(weight: .light), trigger: navigator.isSearching)
    }

    @AppStorage(News.seenKey) private var seenNews = 0
    private var unread: Int { (person.inbox.value?.unreadCount ?? 0) + (seenNews < News.number ? 1 : 0) }

    private var buttons: some View {
        HStack(spacing: 8) {
            Button {
                navigator.search()
            } label: {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").font(.system(size: 17, weight: .medium))
                    Text("Search").font(.text)
                    Spacer(minLength: 0)
                }
                .foregroundStyle(Color(hex: 0xC5CBD2)).padding(.horizontal, 18).frame(width: 200, height: Self.height).contentShape(.capsule)
            }
            .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule).glassEffectID("search", in: glass)
            Button {
                navigator.open(.inbox)
            } label: {
                Image(systemName: "bell").font(.system(size: 19)).foregroundStyle(.white).frame(width: Self.height, height: Self.height).contentShape(.circle)
            }
            .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle).glassEffectID("bell", in: glass).accessibilityLabel("Notifications")
                .accessibilityValue(unread > 0 ? "\(unread) unread" : "")
                .anchorPreference(key: BellPlace.self, value: .bounds) { $0 }
            let waits = !(person.home.value?.calendarReminders.isEmpty ?? true)
            Button {
                navigator.showReminders()
            } label: {
                Image(systemName: "alarm").font(.system(size: 19)).foregroundStyle(waits ? Color(hex: 0xFF8790) : .white).frame(width: Self.height, height: Self.height)
                    .contentShape(.circle)
            }
            .buttonStyle(.plain).glassEffect(waits ? .regular.tint(Color(hex: 0x7A2430).opacity(0.45)).interactive() : .regular.interactive(), in: .circle).glassEffectID("alarm", in: glass)
                .accessibilityLabel("Show reminders")
        }
    }
}

nonisolated private struct BellPlace: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}

/// Every screen on a tab: the page behind it, the room for the floating bars, and what scrolling does to the dock.
struct Page: ViewModifier {
    var hasTopBar: Bool
    var hasDock: Bool
    @Environment(Navigator.self) private var navigator

    func body(content: Content) -> some View {
        content
            .onScrollGeometryChange(for: CGFloat.self) {
                $0.contentOffset.y + $0.contentInsets.top
            } action: {
                navigator.scrolled(from: $0, to: $1)
            }
            .contentMargins(.bottom, 16, for: .scrollContent)
            .safeAreaInset(edge: .top, spacing: 0) { if hasTopBar { Color.clear.frame(height: TopBar.height + 14) } }
            .safeAreaInset(edge: .bottom, spacing: 0) { if hasDock { Color.clear.frame(height: Dock.height + 6) } }
            .background { Look.night.ignoresSafeArea() }
            .toolbar(hasTopBar ? .hidden : .automatic, for: .navigationBar).toolbarTitleDisplayMode(.inline)
    }
}

extension View {
    func page(hasTopBar: Bool = false, hasDock: Bool = true) -> some View { modifier(Page(hasTopBar: hasTopBar, hasDock: hasDock)) }
}
