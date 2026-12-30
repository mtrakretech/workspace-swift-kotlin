import AVFoundation
import SwiftUI

/// The camera of a story: a tap takes a photo, holding films. Turning to the other side does not end the film.
@Observable final class StoryCamera {
    enum Light: CaseIterable {
        case off, auto, on
        var icon: String {
            switch self {
            case .off: "bolt.slash.fill";
            case .auto: "bolt.badge.automatic.fill";
            case .on: "bolt.fill"
            }
        }
        var title: String {
            switch self {
            case .off: "Flash off";
            case .auto: "Flash when it is dark";
            case .on: "Flash on"
            }
        }
    }
    let work = CameraWork()
    private(set) var isReady = false
    private(set) var isFront = false
    private(set) var problem: String?
    private(set) var isFilming = false
    private(set) var seconds = 0.0
    private(set) var zoom: CGFloat = 1
    var light = Light.off
    /// The screen itself is the light of the front camera.
    var isScreenLit: Bool { isFront && light == .on }
    private var clock: Task<Void, Never>?
    private var limits: ClosedRange<CGFloat> = 1 ... 1
    /// When the finger came down. The film begins there.
    private var armed: ContinuousClock.Instant?

    func open(withSound: Bool) async {
        problem = nil
        #if DEBUG
        if Demo.pretendsCamera { return isReady = true }
        #endif
        guard await AVCaptureDevice.requestAccess(for: .video) else { problem = "Viola may not use the camera. You can allow it in Settings, or choose from your photos."; return }
        let hears = withSound ? await AVCaptureDevice.requestAccess(for: .audio) : false
        isReady = await work.open(isFront: isFront, hears: hears, films: withSound)
        limits = await work.limits()
        if !isReady { problem = "The camera cannot be opened here." }
    }
    func close() { clock?.cancel(); work.close() }

    func flip() async {
        let wanted = !isFront
        if await work.look(front: wanted) { (isFront, zoom, limits) = (wanted, 1, await work.limits()); if isFilming { work.torch(!isFront && light == .on) } }
    }
    func zoom(to wanted: CGFloat) {
        let near = min(max(wanted, limits.lowerBound), limits.upperBound)
        guard abs(near - zoom) > 0.002 else { return }
        zoom = near
        work.zoom(to: near)
    }
    func focus(at place: CGPoint) { work.focus(at: place) }

    func photo() async -> UIImage? {
        #if DEBUG
        if Demo.pretendsCamera { return Demo.photo("photo") }
        #endif
        let data = await work.photo(light: isFront ? .off : light == .on ? .on : light == .auto ? .auto : .off)
        guard let data else { return nil }
        return await StoryImage.read(data, side: 2400)
    }

    /// The finger is down: pictures are kept from now on, and what comes of it is decided a moment later.
    func arm() { armed = .now; work.arm() }
    /// It was only a tap.
    func drop() {
        clock?.cancel()
        if isFilming { work.torch(false) }
        (armed, isFilming, seconds) = (nil, false, 0)
        work.drop()
    }

    func film(most: Double, ended: @escaping () -> Void) {
        guard !isFilming, let start = armed else { return }
        (isFilming, seconds) = (true, 0)
        work.torch(!isFront && light == .on)
        clock = Task {
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(50))
                if Task.isCancelled { return }
                let passed = start.duration(to: .now)
                seconds = Double(passed.components.seconds) + Double(passed.components.attoseconds) / 1e18
                if seconds >= most { return ended() }
            }
        }
    }
    func stop() async -> URL? {
        guard isFilming else { return nil }
        clock?.cancel()
        (isFilming, armed) = (false, nil)
        work.torch(false)
        #if DEBUG
        if Demo.pretendsCamera { _ = Demo.photo("film"); return nil }
        #endif
        return await work.stop()
    }
}

/// Everything that touches the camera, on one queue of its own.
nonisolated final class CameraWork: NSObject, @unchecked Sendable, AVCapturePhotoCaptureDelegate, AVCaptureVideoDataOutputSampleBufferDelegate,
    AVCaptureAudioDataOutputSampleBufferDelegate
{
    let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "com.violakrd.workspace.camera", qos: .userInitiated)
    private let photos = AVCapturePhotoOutput(), pictures = AVCaptureVideoDataOutput(), sounds = AVCaptureAudioDataOutput()
    private var eye: AVCaptureDeviceInput?
    /// The zoom at which the main lens begins. The wide one comes before it.
    private var one: CGFloat = 1
    private var taken: CheckedContinuation<Data?, Never>?
    /// The film that is being kept, and the next one. Making one takes a moment, so it is always ready before a finger asks.
    private var film: Film?, next: Film?
    private var films = false
    private var turnsScreen = false

    nonisolated private final class Film {
        let writer: AVAssetWriter, pictures: AVAssetWriterInput, sounds: AVAssetWriterInput?
        var hasBegun = false
        init(_ writer: AVAssetWriter, _ pictures: AVAssetWriterInput, _ sounds: AVAssetWriterInput?) { (self.writer, self.pictures, self.sounds) = (writer, pictures, sounds) }
    }

    private func on<Value: Sendable>(_ work: @escaping @Sendable (CameraWork) -> Value) async -> Value {
        await withCheckedContinuation { answer in queue.async { answer.resume(returning: work(self)) } }
    }

    func open(isFront: Bool, hears: Bool, films: Bool) async -> Bool {
        await on { own in
            if own.session.inputs.isEmpty {
                own.session.beginConfiguration()
                own.session.sessionPreset = .hd1920x1080
                own.pictures.alwaysDiscardsLateVideoFrames = true
                own.pictures.setSampleBufferDelegate(own, queue: own.queue)
                own.sounds.setSampleBufferDelegate(own, queue: own.queue)
                for output in [own.photos, own.pictures] as [AVCaptureOutput] where own.session.canAddOutput(output) { own.session.addOutput(output) }
                if hears, let ear = AVCaptureDevice.default(for: .audio).flatMap({ try? AVCaptureDeviceInput(device: $0) }), own.session.canAddInput(ear) {
                    own.session.addInput(ear)
                    if own.session.canAddOutput(own.sounds) { own.session.addOutput(own.sounds) }
                }
                let isThere = own.use(front: isFront) || own.use(front: !isFront)
                own.session.commitConfiguration()
                guard isThere else { return false }
            }
            if !own.session.isRunning { own.session.startRunning() }
            own.films = films
            own.prepare()
            return own.session.isRunning
        }
    }
    func close() {
        queue.async {
            if self.session.isRunning { self.session.stopRunning() }
            self.next?.writer.cancelWriting()
            self.next = nil
            self.taken?.resume(returning: nil)
            self.taken = nil
        }
    }
    /// How far and how near the camera can look, counted from the main lens.
    func limits() async -> ClosedRange<CGFloat> {
        await on { own in
            guard let device = own.eye?.device else { return 1 ... 1 }
            let far = device.minAvailableVideoZoomFactor / own.one
            return far ... max(far, min(device.maxAvailableVideoZoomFactor / own.one, 10))
        }
    }
    func look(front: Bool) async -> Bool {
        await on { own in
            own.session.beginConfiguration(); defer { own.session.commitConfiguration() }; return own.use(front: front)
        }
    }

    private func use(front: Bool) -> Bool {
        let kinds: [AVCaptureDevice.DeviceType] = front ? [.builtInWideAngleCamera] : [.builtInTripleCamera, .builtInDualWideCamera, .builtInDualCamera, .builtInWideAngleCamera]
        let found = AVCaptureDevice.DiscoverySession(deviceTypes: kinds, mediaType: .video, position: front ? .front : .back).devices
        guard let device = kinds.lazy.compactMap({ kind in found.first { $0.deviceType == kind } }).first, let input = try? AVCaptureDeviceInput(device: device) else {
            return false
        }
        let before = eye
        if let before { session.removeInput(before) }
        guard session.canAddInput(input) else { if let before { session.addInput(before) }; return false }
        session.addInput(input)
        eye = input
        one =
            [.builtInTripleCamera, .builtInDualWideCamera].contains(device.deviceType)
            ? device.virtualDeviceSwitchOverVideoZoomFactors.first.map { CGFloat($0.doubleValue) } ?? 1 : 1
        if (try? device.lockForConfiguration()) != nil { device.videoZoomFactor = min(one, device.maxAvailableVideoZoomFactor); device.unlockForConfiguration() }
        // What is kept looks like what was on the screen: upright, and mirrored for the front camera.
        for connection in [photos.connection(with: .video), pictures.connection(with: .video)].compactMap(\.self) where connection.isVideoMirroringSupported {
            connection.automaticallyAdjustsVideoMirroring = false; connection.isVideoMirrored = front
        }
        straighten()
        return true
    }

    /// On the queue: a story is always held upright. The cameras of one phone may lie in it in different ways, so each new one is asked.
    /// One angle for all leaves the film of some of them on its side.
    private func straighten() {
        guard let device = eye?.device else { return }
        let angle = upright(device)
        for connection in session.connections where connection.output === photos || connection.output === pictures || (turnsScreen && connection.videoPreviewLayer != nil) {
            if connection.isVideoRotationAngleSupported(angle) { connection.videoRotationAngle = angle }
        }
    }
    private func upright(_ device: AVCaptureDevice) -> CGFloat {
        #if compiler(>=6.4)
        if #available(iOS 27.0, *) {
            return AVCaptureDevice.RotationCoordinator(device: device, previewLayer: nil).videoRotationAngleRelative(toDeviceOrientation: .portrait)
        }
        #endif
        // Before iOS 27 only this tells that a camera stands upright in the phone already. All others lie on their side.
        return photos.isCameraSensorOrientationCompensationSupported ? 0 : 90
    }
    /// The live picture is on the screen now, and has a connection of its own. An iPad turns its whole screen, so it is left alone.
    func isSeen(onPhone: Bool) {
        queue.async { self.turnsScreen = onPhone; self.straighten() }
    }

    func zoom(to wanted: CGFloat) {
        queue.async {
            guard let device = self.eye?.device, (try? device.lockForConfiguration()) != nil else { return }
            defer { device.unlockForConfiguration() }
            device.videoZoomFactor = min(max(wanted * self.one, device.minAvailableVideoZoomFactor), device.maxAvailableVideoZoomFactor)
        }
    }
    func focus(at place: CGPoint) {
        queue.async {
            guard let device = self.eye?.device, (try? device.lockForConfiguration()) != nil else { return }
            defer { device.unlockForConfiguration() }
            if device.isFocusPointOfInterestSupported, device.isFocusModeSupported(.continuousAutoFocus) {
                device.focusPointOfInterest = place; device.focusMode = .continuousAutoFocus
            }
            if device.isExposurePointOfInterestSupported, device.isExposureModeSupported(.continuousAutoExposure) {
                device.exposurePointOfInterest = place; device.exposureMode = .continuousAutoExposure
            }
        }
    }
    func torch(_ isOn: Bool) {
        queue.async {
            guard let device = self.eye?.device, device.hasTorch, (try? device.lockForConfiguration()) != nil else { return }
            device.torchMode = isOn && device.isTorchModeSupported(.on) ? .on : .off
            device.unlockForConfiguration()
        }
    }

    func photo(light: AVCaptureDevice.FlashMode) async -> Data? {
        await withCheckedContinuation { answer in
            queue.async {
                // While the camera is taken away, by a call or by another app, its connection is there but not active. Asking for a
                // photo then ends the app, so the person is told instead.
                guard self.taken == nil, self.session.isRunning, let sight = self.photos.connection(with: .video), sight.isActive, sight.isEnabled else {
                    return answer.resume(returning: nil)
                }
                self.taken = answer
                let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
                // The shutter answers at once. A story is small enough for it.
                settings.photoQualityPrioritization = .speed
                if self.photos.supportedFlashModes.contains(light) { settings.flashMode = light }
                self.photos.capturePhoto(with: settings, delegate: self)
            }
        }
    }
    func photoOutput(_: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: (any Error)?) {
        let data = photo.fileDataRepresentation()
        queue.async {
            self.taken?.resume(returning: data); self.taken = nil
        }
    }
    /// The last word on a photo. One that failed early never gets to the function above, and the button would wait for ever.
    func photoOutput(_: AVCapturePhotoOutput, didFinishCaptureFor _: AVCaptureResolvedPhotoSettings, error: (any Error)?) {
        queue.async {
            self.taken?.resume(returning: nil); self.taken = nil
        }
    }

    // MARK: Filming

    /// On the queue: a film that only waits for its first picture.
    private func prepare() {
        guard films, session.isRunning, next?.writer.status != .writing else { return }
        next = nil
        let place = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
        guard let writer = try? AVAssetWriter(outputURL: place, fileType: .mp4) else { return }
        let pictures = AVAssetWriterInput(
            mediaType: .video,
            outputSettings: [
                AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: 1080, AVVideoHeightKey: 1920, AVVideoScalingModeKey: AVVideoScalingModeResizeAspectFill,
                AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 8_000_000]
            ])
        pictures.expectsMediaDataInRealTime = true
        guard writer.canAdd(pictures) else { return }
        writer.add(pictures)
        var voice: AVAssetWriterInput?
        if session.outputs.contains(sounds) {
            let input = AVAssetWriterInput(
                mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVNumberOfChannelsKey: 1, AVSampleRateKey: 44_100, AVEncoderBitRateKey: 96_000])
            input.expectsMediaDataInRealTime = true
            if writer.canAdd(input) { writer.add(input); voice = input }
        }
        writer.shouldOptimizeForNetworkUse = true
        if writer.startWriting() { next = Film(writer, pictures, voice) }
    }

    func arm() {
        queue.async {
            guard self.film == nil else { return }
            self.prepare()
            (self.film, self.next) = (self.next, nil)
        }
    }
    func drop() {
        queue.async {
            self.film?.writer.cancelWriting()
            self.film = nil
            self.prepare()
        }
    }
    func captureOutput(_ output: AVCaptureOutput, didOutput piece: CMSampleBuffer, from _: AVCaptureConnection) {
        guard let film, film.writer.status == .writing else { return }
        let isPicture = output === pictures
        // The film begins with its first picture.
        if !film.hasBegun {
            guard isPicture else { return }
            film.writer.startSession(atSourceTime: piece.presentationTimeStamp)
            film.hasBegun = true
        }
        guard let part = isPicture ? film.pictures : film.sounds, part.isReadyForMoreMediaData else { return }
        part.append(piece)
    }
    func stop() async -> URL? {
        await withCheckedContinuation { answer in
            queue.async {
                let kept = self.film
                self.film = nil
                defer { self.prepare() }
                guard let film = kept, film.hasBegun, film.writer.status == .writing else {
                    kept?.writer.cancelWriting()
                    return answer.resume(returning: nil)
                }
                film.pictures.markAsFinished()
                film.sounds?.markAsFinished()
                let place = film.writer.outputURL
                nonisolated(unsafe) let ended = film.writer
                film.writer.finishWriting { answer.resume(returning: ended.status == .completed ? place : nil) }
            }
        }
    }
}

/// What the camera sees.
struct CameraScreen: UIViewRepresentable {
    var camera: StoryCamera
    final class Screen: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var sight: AVCaptureVideoPreviewLayer? { layer as? AVCaptureVideoPreviewLayer }
        var focus: ((CGPoint) -> Void)?
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
            super.touchesEnded(touches, with: event)
            if let touch = touches.first, event?.allTouches?.count == 1, let place = sight?.captureDevicePointConverted(fromLayerPoint: touch.location(in: self)) { focus?(place) }
        }
    }
    func makeUIView(context: Context) -> Screen {
        let screen = Screen()
        screen.sight?.session = camera.work.session
        screen.sight?.videoGravity = .resizeAspectFill
        camera.work.isSeen(onPhone: UIDevice.current.userInterfaceIdiom == .phone)
        screen.focus = { [camera] in camera.focus(at: $0) }
        return screen
    }
    func updateUIView(_ screen: Screen, context: Context) {}
}
