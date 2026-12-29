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

    func open(withSound: Bool) async {
        problem = nil
        guard await AVCaptureDevice.requestAccess(for: .video) else { problem = "Viola may not use the camera. You can allow it in Settings, or choose from your photos."; return }
        let hears = withSound ? await AVCaptureDevice.requestAccess(for: .audio) : false
        isReady = await work.open(isFront: isFront, hears: hears)
        if !isReady { problem = "The camera cannot be opened here." }
    }
    func close() { clock?.cancel(); work.close() }

    func flip() async {
        let wanted = !isFront
        if await work.look(front: wanted) { (isFront, zoom) = (wanted, 1); if isFilming { work.torch(!isFront && light == .on) } }
    }
    func zoom(to wanted: CGFloat) { zoom = work.zoom(to: wanted) }
    func focus(at place: CGPoint) { work.focus(at: place) }

    func photo() async -> UIImage? { await work.photo(light: isFront ? .off : light == .on ? .on : light == .auto ? .auto : .off).flatMap(UIImage.init(data:)) }

    func film(most: Double, ended: @escaping () -> Void) async {
        guard !isFilming, await work.film() else { return }
        (isFilming, seconds) = (true, 0)
        work.torch(!isFront && light == .on)
        let start = ContinuousClock.now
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
        isFilming = false
        work.torch(false)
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
    private var writer: AVAssetWriter?, film: AVAssetWriterInput?, voice: AVAssetWriterInput?

    private func on<Value: Sendable>(_ work: @escaping @Sendable (CameraWork) -> Value) async -> Value {
        await withCheckedContinuation { answer in queue.async { answer.resume(returning: work(self)) } }
    }

    func open(isFront: Bool, hears: Bool) async -> Bool {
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
            return own.session.isRunning
        }
    }
    func close() { queue.async { if self.session.isRunning { self.session.stopRunning() } } }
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
        for connection in [photos.connection(with: .video), pictures.connection(with: .video)].compactMap(\.self) {
            if connection.isVideoRotationAngleSupported(90) { connection.videoRotationAngle = 90 }
            if connection.isVideoMirroringSupported { connection.automaticallyAdjustsVideoMirroring = false; connection.isVideoMirrored = front }
        }
        return true
    }

    /// Answers with the zoom that was possible, counted from the main lens.
    func zoom(to wanted: CGFloat) -> CGFloat {
        queue.sync {
            guard let device = eye?.device, (try? device.lockForConfiguration()) != nil else { return 1 }
            defer { device.unlockForConfiguration() }
            device.videoZoomFactor = min(max(wanted * one, device.minAvailableVideoZoomFactor), min(device.maxAvailableVideoZoomFactor, one * 10))
            return device.videoZoomFactor / one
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
                guard self.taken == nil, self.session.isRunning, self.photos.connection(with: .video) != nil else { return answer.resume(returning: nil) }
                self.taken = answer
                let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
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

    // MARK: Filming

    func film() async -> Bool {
        await on { own in
            let place = URL.temporaryDirectory.appending(path: "story-\(UUID().uuidString).mp4")
            guard own.session.isRunning, own.writer == nil, let writer = try? AVAssetWriter(outputURL: place, fileType: .mp4) else { return false }
            let film = AVAssetWriterInput(
                mediaType: .video,
                outputSettings: [
                    AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: 1080, AVVideoHeightKey: 1920, AVVideoScalingModeKey: AVVideoScalingModeResizeAspectFill,
                    AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 8_000_000]
                ])
            film.expectsMediaDataInRealTime = true
            guard writer.canAdd(film) else { return false }
            writer.add(film)
            if own.session.outputs.contains(own.sounds) {
                let voice = AVAssetWriterInput(
                    mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVNumberOfChannelsKey: 1, AVSampleRateKey: 44_100, AVEncoderBitRateKey: 96_000])
                voice.expectsMediaDataInRealTime = true
                if writer.canAdd(voice) { writer.add(voice); own.voice = voice }
            }
            writer.shouldOptimizeForNetworkUse = true
            (own.writer, own.film) = (writer, film)
            return true
        }
    }
    func captureOutput(_ output: AVCaptureOutput, didOutput piece: CMSampleBuffer, from _: AVCaptureConnection) {
        guard let writer else { return }
        let isPicture = output === pictures
        // The film begins with its first picture.
        if writer.status == .unknown {
            guard isPicture, writer.startWriting() else { return }
            writer.startSession(atSourceTime: piece.presentationTimeStamp)
        }
        guard writer.status == .writing, let part = isPicture ? film : voice, part.isReadyForMoreMediaData else { return }
        part.append(piece)
    }
    func stop() async -> URL? {
        await withCheckedContinuation { answer in
            queue.async {
                let writer = self.writer, film = self.film, voice = self.voice
                (self.writer, self.film, self.voice) = (nil, nil, nil)
                guard let writer, writer.status == .writing else { return answer.resume(returning: nil) }
                film?.markAsFinished()
                voice?.markAsFinished()
                let place = writer.outputURL
                nonisolated(unsafe) let ended = writer
                writer.finishWriting { answer.resume(returning: ended.status == .completed ? place : nil) }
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
        screen.focus = { [camera] in camera.focus(at: $0) }
        return screen
    }
    func updateUIView(_ screen: Screen, context: Context) {}
}
