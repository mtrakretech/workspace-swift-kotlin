import SwiftUI
import WorkspaceCore

/// Pictures over the whole screen: swipe from one to the next, pinch or press twice to come closer, pull down to close.
struct PictureViewer: View {
    enum Picture: Hashable { case address(String), image(UIImage) }
    var pictures: [Picture]
    @State var shown: Int
    /// Who sent each picture, and when.
    struct About: Hashable { var name: String, words: String }
    var about: [About?] = []
    @Environment(\.dismiss) private var dismiss
    @State private var pull: CGFloat = 0
    @State private var isClose = false

    var body: some View {
        TabView(selection: $shown) {
            ForEach(Array(pictures.enumerated()), id: \.offset) { index, one in ZoomPicture(source: one, isClose: $isClose).tag(index).ignoresSafeArea() }
        }
        .tabViewStyle(.page(indexDisplayMode: pictures.count > 1 ? .automatic : .never)).ignoresSafeArea()
        .offset(y: pull).scaleEffect(1 - min(0.15, abs(pull) / 2000))
        .background(Color.black.opacity(1 - min(0.6, abs(pull) / 500)).ignoresSafeArea())
        .overlay(alignment: .topTrailing) {
            Button("Close", systemImage: "xmark") { dismiss() }.labelStyle(.iconOnly).font(.system(size: 17, weight: .semibold)).frame(width: 30, height: 30).buttonStyle(.glass)
                .buttonBorderShape(.circle).padding(18)
        }
        .overlay(alignment: .topLeading) {
            if about.indices.contains(shown), let one = about[shown] {
                VStack(alignment: .leading, spacing: 1) {
                    Text(one.name.sided).font(.viola(17, .semibold)).foregroundStyle(.white)
                    Text(one.words).font(.viola(13)).foregroundStyle(.white.opacity(0.75))
                }
                .lineLimit(1).shadow(color: .black.opacity(0.6), radius: 5).padding(.leading, 22).padding(.trailing, 80).padding(.top, 18).frame(height: 56, alignment: .center).allowsHitTesting(false)
                .opacity(isClose || pull != 0 ? 0 : 1).animation(.smooth(duration: 0.2), value: isClose).accessibilityElement(children: .combine)
            }
        }
        .simultaneousGesture(
            DragGesture(minimumDistance: 24).onChanged { drag in
                if !isClose, abs(drag.translation.height) > abs(drag.translation.width) * 1.4 || pull != 0 { pull = drag.translation.height }
            }.onEnded { drag in
                if !isClose, abs(pull) > 120 || abs(drag.predictedEndTranslation.height) > 420, pull != 0 { dismiss() } else { withAnimation(.snappy) { pull = 0 } }
            }
        )
        .swipesBack { dismiss() }.preferredColorScheme(.dark)
    }
}

private struct ZoomPicture: View {
    var source: PictureViewer.Picture
    @Binding var isClose: Bool
    @State private var picture: UIImage?
    @State private var failed = false

    var body: some View {
        ZStack {
            if let picture {
                ZoomScroll(picture: picture, isClose: $isClose)
            } else if failed {
                Image(systemName: "photo.badge.exclamationmark").font(.system(size: 40)).foregroundStyle(Look.faint).accessibilityLabel("This picture could not be loaded")
            } else {
                ProgressView().controlSize(.large)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: source) {
            switch source {
            case .address(let address): picture = await Pictures.shared.picture(address, side: 2200)
            case .image(let image): picture = image
            }
            failed = picture == nil
        }
    }
}

private struct ZoomScroll: UIViewRepresentable {
    var picture: UIImage
    @Binding var isClose: Bool

    final class Helper: NSObject, UIScrollViewDelegate {
        let view = UIImageView()
        var closer: (Bool) -> Void = { _ in }
        func viewForZooming(in scroll: UIScrollView) -> UIView? { view }
        func scrollViewDidZoom(_ scroll: UIScrollView) {
            center(scroll)
            closer(scroll.zoomScale > 1.02)
        }
        func center(_ scroll: UIScrollView) {
            let side = max(0, (scroll.bounds.width - view.frame.width) / 2), top = max(0, (scroll.bounds.height - view.frame.height) / 2)
            scroll.contentInset = UIEdgeInsets(top: top, left: side, bottom: top, right: side)
        }
        @objc func twice(_ tap: UITapGestureRecognizer) {
            guard let scroll = tap.view as? UIScrollView else { return }
            if scroll.zoomScale > 1.02 { return scroll.setZoomScale(1, animated: true) }
            let place = tap.location(in: view), size = CGSize(width: scroll.bounds.width / 2.5, height: scroll.bounds.height / 2.5)
            scroll.zoom(to: CGRect(x: place.x - size.width / 2, y: place.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }

    final class Room: UIScrollView {
        var fit: (() -> Void)?
        private var known = CGSize.zero
        override func layoutSubviews() {
            super.layoutSubviews()
            if bounds.size != known { known = bounds.size; fit?() }
        }
    }

    func makeCoordinator() -> Helper { Helper() }
    func makeUIView(context: Context) -> Room {
        let scroll = Room(), helper = context.coordinator
        (scroll.delegate, scroll.maximumZoomScale, scroll.contentInsetAdjustmentBehavior) = (helper, 5, .never)
        (scroll.showsVerticalScrollIndicator, scroll.showsHorizontalScrollIndicator, scroll.backgroundColor) = (false, false, .clear)
        scroll.addSubview(helper.view)
        let tap = UITapGestureRecognizer(target: helper, action: #selector(Helper.twice))
        tap.numberOfTapsRequired = 2
        scroll.addGestureRecognizer(tap)
        scroll.fit = { [weak scroll] in
            guard let scroll, let size = helper.view.image?.size, size.width > 0, size.height > 0 else { return }
            scroll.zoomScale = 1
            let share = min(scroll.bounds.width / size.width, scroll.bounds.height / size.height)
            helper.view.frame = CGRect(x: 0, y: 0, width: size.width * share, height: size.height * share)
            scroll.contentSize = helper.view.frame.size
            helper.center(scroll)
        }
        return scroll
    }
    func updateUIView(_ scroll: Room, context: Context) {
        context.coordinator.closer = { now in if isClose != now { isClose = now } }
        if context.coordinator.view.image !== picture {
            context.coordinator.view.image = picture
            scroll.fit?()
        }
    }
}
