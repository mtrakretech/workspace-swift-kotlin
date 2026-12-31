import AVFAudio
import Observation
import SwiftUI
import WorkspaceCore

/// What is being written, and to what it belongs.
@Observable
final class ChatDraft {
    var text = ""
    private(set) var reply: ChatMessage?
    private(set) var editing: ChatMessage?
    /// Goes up when the field should be written in.
    private(set) var calls = 0
    /// Goes up when the writing rests, as after a tap beside the field.
    private(set) var rests = 0
    func rest() { rests += 1 }
    /// A voice message that is being heard would be recorded too.
    var isRecording = false

    func reply(to one: ChatMessage) { withAnimation(.snappy(duration: 0.28)) { if editing != nil { text = "" }; (reply, editing) = (one, nil) }; calls += 1 }
    func edit(_ one: ChatMessage) { withAnimation(.snappy(duration: 0.28)) { (reply, editing, text) = (nil, one, one.text) }; calls += 1 }
    func letGo() { withAnimation(.snappy(duration: 0.28)) { if editing != nil { text = "" }; (reply, editing) = (nil, nil) } }
}

/// A sheet along the lower edge: the plus, the words and the emoji in one field, the arrow or the microphone beside it.
struct ChatComposer: View {
    var chat: Chat
    @Bindable var draft: ChatDraft
    @Environment(SignedIn.self) private var person
    @State private var recorder = ChatRecorder()
    @State private var isAttaching = false
    @State private var isEmoji = false
    @State private var isParcel = false
    @State private var slide = CGSize.zero
    @State private var hold = VoiceHold()
    @State private var touched = Date.now
    @GestureState private var isTouched = false
    @State private var hint: String?
    @FocusState private var isWriting: Bool
    private static let side = ChatLook.key
    private var desk: ChatDesk { person.chats }
    private var words: String { draft.text.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var parcel: ChatDesk.Parcel? { desk.parcels[chat.id] }
    private var canSend: Bool { !words.isEmpty || parcel != nil }

    var body: some View {
        VStack(spacing: 8) {
            if !called.isEmpty, !recorder.isOn { callList.transition(.move(edge: .bottom).combined(with: .opacity)) }
            GlassEffectContainer(spacing: 8) {
                HStack(alignment: .bottom, spacing: 8) {
                    if recorder.isOn {
                        recording
                    } else {
                        if chat.may(.sendMedia, desk.me) { GlassCircle(title: "Attach", icon: "plus", size: Self.side) { ChatTap.play(); isWriting = false; isEmoji = false; isAttaching = true } }
                        field
                    }
                    if canSend, !recorder.isOn {
                        GlassCircle(title: draft.editing == nil ? "Send" : "Save", icon: draft.editing == nil ? "arrow.up" : "checkmark", size: Self.side, isMain: true, action: send)
                            .disabled(draft.editing != nil && words.isEmpty).transition(.scale(scale: 0.4).combined(with: .opacity))
                    } else if chat.may(.sendMedia, desk.me) {
                        microphone.transition(.scale(scale: 0.4).combined(with: .opacity))
                    }
                }
            }
            .padding(.horizontal, 16)
            if isEmoji { EmojiPanel { draft.text += $0 }.frame(height: 342).background { UnevenRoundedRectangle(topLeadingRadius: ChatLook.round, topTrailingRadius: ChatLook.round, style: .continuous).fill(ChatLook.sheet).ignoresSafeArea(edges: .bottom) }.padding(.bottom, -42).transition(.move(edge: .bottom).combined(with: .opacity)) }
        }
        .padding(.bottom, 8).padding(.top, 6)
        .overlay(alignment: .topTrailing) {
            if let hint { Text(hint).font(.note).padding(.horizontal, 14).frame(height: 36).glassEffect(ChatLook.glass, in: .capsule).offset(y: -40).padding(.trailing, 12).transition(.opacity) }
        }
        .animation(.snappy(duration: 0.24, extraBounce: 0.08), value: canSend).animation(.snappy(duration: 0.28), value: recorder.isOn).animation(.snappy(duration: 0.28), value: isEmoji).animation(.snappy, value: hint).animation(.snappy(duration: 0.22), value: called.map(\.id))
        .onChange(of: draft.calls) { isEmoji = false; isWriting = true }
        .onChange(of: draft.rests) { isEmoji = false }
        // The others see that something is being written. Words that were kept from the last time are not.
        .onChange(of: draft.text) { if isWriting || isEmoji { desk.writes(!words.isEmpty && draft.editing == nil, in: chat.id) } }
        .task(id: recorder.isOn) {
            guard recorder.isOn else { return }
            while !Task.isCancelled { desk.say(.recording, in: chat.id); try? await Task.sleep(for: ChatDoing.renewal) }
        }
        .onChange(of: isWriting) { if isWriting { isEmoji = false } }
        .appSheet(isPresented: $isAttaching) { ChatAttachView(chat: chat) { ChatTap.play(); send($0) } }
        .confirmationDialog("Forward", isPresented: $isParcel) {
            Button(parcel?.hidesNames == true ? "Show the sender's name" : "Hide the sender's name") { desk.parcels[chat.id]?.hidesNames.toggle() }
            Button("Do not forward", role: .destructive) { withAnimation(.snappy) { desk.parcels[chat.id] = nil } }
        }
        .onDisappear { Task { _ = await recorder.finish(keeps: false) } }
    }

    // MARK: Calling somebody

    /// Who can be meant by the "@…" at the end of the words.
    private var called: [ChatPerson] { ChatCall.offers(for: draft.text, among: chat.people, me: desk.me) }

    private var callList: some View {
        ScrollView {
            LazyVStack(spacing: 0) {
                ForEach(called) { one in
                    Button {
                        draft.text = ChatCall.filled(draft.text, with: one)
                    } label: {
                        HStack(spacing: 12) {
                            Portrait(address: one.photo, name: one.name, size: 34, ring: .clear).accessibilityHidden(true)
                            Text(one.name.sided).font(.viola(16, .medium)).foregroundStyle(.white).lineLimit(1)
                            Spacer(minLength: 0)
                            if let tag = one.tag ?? (one.isClient ? "Client" : nil) { Text(tag).font(.note).foregroundStyle(ChatLook.soft).lineLimit(1) }
                        }
                        .padding(.horizontal, 16).frame(height: 50).contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .scrollIndicators(.never).scrollBounceBehavior(.basedOnSize).frame(height: min(CGFloat(called.count), 4.5) * 50).clipShape(.rect(cornerRadius: 22))
        .glassEffect(ChatLook.glass, in: .rect(cornerRadius: 22)).padding(.horizontal, 16)
    }

    // MARK: Writing

    private var field: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let one = draft.editing ?? draft.reply {
                bar(draft.editing == nil ? "arrowshape.turn.up.left" : "pencil", draft.editing == nil ? "Reply to \(desk.name(of: one, in: chat))" : "Edit Message", one.summary, press: nil, close: draft.letGo)
            } else if let parcel {
                bar("arrowshape.turn.up.right", parcel.messages.count == 1 ? "Forward Message" : "Forward \(parcel.messages.count) Messages",
                    parcel.hidesNames ? "The sender's name is hidden" : "From: \(Set(parcel.messages.compactMap(\.forwardedFrom)).sorted().joined(separator: ", "))", press: { isParcel = true }
                ) { withAnimation(.snappy) { desk.parcels[chat.id] = nil } }
            }
            HStack(alignment: .bottom, spacing: 0) {
                TextField("Type something", text: $draft.text.limited(to: 4000), prompt: Text("Type something").foregroundStyle(ChatLook.soft), axis: .vertical).lineLimit(1 ... 8).font(.viola(17)).focused($isWriting).sided(like: draft.text).padding(.leading, 16).padding(.vertical, 11)
                Button(isEmoji ? "Keyboard" : "Emoji", systemImage: isEmoji ? "keyboard" : "face.smiling") {
                    if isEmoji { isEmoji = false; isWriting = true } else { isWriting = false; isEmoji = true }
                }
                .labelStyle(.iconOnly).font(.system(size: 20)).foregroundStyle(ChatLook.soft).frame(width: 42, height: Self.side).contentShape(.rect).buttonStyle(.plain)
            }
        }
        .glassEffect(ChatLook.glass, in: .rect(cornerRadius: 22))
    }

    private func bar(_ icon: String, _ title: String, _ text: String, press: (() -> Void)?, close: @escaping () -> Void) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon).font(.system(size: 17)).foregroundStyle(Look.cream)
            Capsule().fill(Look.cream).frame(width: 2.5)
            VStack(alignment: .leading, spacing: 1) { Text(title.sided).font(.viola(14, .semibold)).foregroundStyle(Look.cream); Text(text.sided).font(.note).foregroundStyle(.white.opacity(0.8)) }.lineLimit(1)
            Spacer(minLength: 0)
            Button("Close", systemImage: "xmark", action: close).labelStyle(.iconOnly).font(.system(size: 14)).foregroundStyle(ChatLook.soft).frame(width: 34, height: 36).contentShape(.rect).buttonStyle(.plain)
        }
        .fixedSize(horizontal: false, vertical: true).padding(.leading, 14).padding(.trailing, 4).padding(.top, 9).contentShape(.rect).onTapGesture { press?() }
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }

    private func send() {
        if let one = draft.editing {
            let words = words
            if words != one.text { desk.rewrite(one.id, words, in: chat.id) }
            return draft.letGo()
        }
        ChatTap.play()
        if !words.isEmpty { send(ChatMessage(from: desk.me, text: words)) }
        draft.text = ""
        if let parcel { withAnimation(.snappy) { desk.send(parcel, from: { $0.forwardedFrom ?? "" }, in: chat.id) } }
    }

    private func send(_ message: ChatMessage) {
        var message = message
        (message.from, message.replyTo) = (desk.me, draft.reply?.id)
        withAnimation(.snappy(duration: 0.32)) { desk.send(message, in: chat.id) }
        draft.letGo()
    }

    // MARK: The microphone

    /// It records from the touch on. Held it ends with the finger, after a short press it goes on by itself. To the left throws it away, up keeps it going too.
    private var microphone: some View {
        ZStack {
            if hold.isLocked {
                GlassCircle(title: "Send", icon: "paperplane.fill", size: Self.side, isMain: true) { stop(keeps: true) }
            } else {
                Image(systemName: "mic").font(.system(size: 22)).foregroundStyle(recorder.isOn ? Look.onCream : .white).frame(width: Self.side, height: Self.side).glassEffect(recorder.isOn ? .identity : ChatLook.glass, in: .circle)
                    .background { if recorder.isOn { Circle().fill(Look.cream.opacity(0.3)).scaleEffect(1.9 + recorder.loudness * 0.8); Circle().fill(Look.cream).scaleEffect(1.7) } }
                    .offset(x: recorder.isOn ? min(0, slide.width) * 0.6 : 0, y: recorder.isOn ? min(0, slide.height) * 0.6 : 0)
                    .animation(.smooth(duration: 0.12), value: recorder.loudness)
                    .overlay(alignment: .top) {
                        if recorder.isOn { Image(systemName: "lock.open").font(.system(size: 15)).foregroundStyle(.white).frame(width: 40, height: 58).glassEffect(ChatLook.glass, in: .capsule).offset(y: -100 + min(0, slide.height) * 0.2).transition(.move(edge: .bottom).combined(with: .opacity)) }
                    }
                    .contentShape(.circle)
                    .gesture(DragGesture(minimumDistance: 0, coordinateSpace: .global).updating($isTouched) { _, isTouched, _ in isTouched = true }.onChanged { drag in
                        slide = recorder.isOn ? drag.translation : .zero
                        withAnimation(.snappy) { obey(hold.moved(x: drag.translation.width, y: drag.translation.height)) }
                    })
            }
        }
        // Also a call or the edge of the screen may take the finger away.
        .onChange(of: isTouched) { withAnimation(.snappy(duration: 0.2)) { obey(isTouched ? hold.down() : hold.up(after: Date.now.timeIntervalSince(touched))) } }
        .sensoryFeedback(.impact(weight: .medium), trigger: recorder.isOn).sensoryFeedback(.impact(weight: .light), trigger: hold.isLocked)
        .accessibilityElement(children: .ignore).accessibilityLabel(recorder.isOn ? "Send the voice message" : "Record a voice message").accessibilityAddTraits(.isButton)
        .accessibilityAction { if recorder.isOn { stop(keeps: true) } else { obey(hold.down()); obey(hold.up(after: 0)) } }
    }

    private func obey(_ act: VoiceHold.Act?) {
        switch act {
        case .start: begin()
        case .send: stop(keeps: true)
        case .cancel: stop(keeps: false)
        case .lock: slide = .zero
        case nil: break
        }
    }

    private func begin() {
        touched = .now
        draft.isRecording = true
        switch recorder.start(failed: { giveUp("The microphone cannot be used now.") }) {
        case .on: return
        case .refused: giveUp("Allow the microphone in Settings to record.")
        case .asked:
            giveUp(nil)
            Task { if await AVAudioApplication.requestRecordPermission() { tell("Now press or hold to record") } else { person.tell("Allow the microphone in Settings to record.", isProblem: true) } }
        }
    }

    private func giveUp(_ why: String?) {
        (hold, slide, draft.isRecording) = (VoiceHold(), .zero, false)
        if let why { person.tell(why, isProblem: true) }
    }

    private func stop(keeps: Bool) {
        // A finger that is still on it after a slide must not begin anew.
        withAnimation(.snappy) { if hold.isLocked { hold.end() }; slide = .zero }
        draft.isRecording = false
        Task {
            guard let voice = await recorder.finish(keeps: keeps) else {
                desk.say(nil, in: chat.id)
                if keeps { tell("Hold a little longer to record") }
                return
            }
            var message = ChatMessage(from: desk.me)
            message.media = [voice]
            send(message)
        }
    }

    private func tell(_ words: String) {
        hint = words
        Task { try? await Task.sleep(for: .seconds(1.8)); if hint == words { hint = nil } }
    }

    private var recording: some View {
        HStack(spacing: 10) {
            TimelineView(.periodic(from: .now, by: 0.6)) { time in Circle().fill(Look.reel).frame(width: 10, height: 10).opacity(Int(time.date.timeIntervalSinceReferenceDate / 0.6).isMultiple(of: 2) ? 1 : 0.25) }
            Text(ChatWords.length(recorder.seconds)).font(.text).monospacedDigit()
            Spacer(minLength: 0)
            if hold.isLocked {
                Button("Cancel") { stop(keeps: false) }.font(.strong).foregroundStyle(Look.cream)
            } else {
                Label("Slide to cancel", systemImage: "chevron.left").labelStyle(TightLabel()).font(.note).foregroundStyle(ChatLook.soft).offset(x: min(0, slide.width) * 0.5).opacity(1 + Double(slide.width) / 130)
            }
            Spacer(minLength: hold.isLocked ? 0 : 34)
        }
        .padding(.horizontal, 16).frame(height: Self.side).frame(maxWidth: .infinity).glassEffect(ChatLook.glass, in: .capsule)
    }
}
