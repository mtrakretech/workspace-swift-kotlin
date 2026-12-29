import SwiftUI
import WorkspaceCore

/// A new password, and a new email with the code that goes to the old one.
struct SecurityView: View {
    @Environment(SignedIn.self) private var person
    @State private var old = ""
    @State private var new = ""
    @State private var again = ""
    @State private var email = ""
    @State private var code = ""
    @State private var hasCode = false
    @State private var busy: Part?
    @State private var problem: (part: Part, words: String)?
    private enum Part { case password, email }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                Panel(padding: 20, snow: 1) {
                    VStack(alignment: .leading, spacing: 16) {
                        head("lock", "Password", "Use one that you use nowhere else.")
                        if problem?.part == .password { Message(text: problem?.words ?? "", isProblem: true) }
                        Field(label: "Current password") { SecretInput(text: $old).textContentType(.password) }
                        Field(label: "New password") { SecretInput(text: $new).textContentType(.newPassword) }
                        Field(label: "New password again") { SecretInput(text: $again).textContentType(.newPassword) }
                        MainButton(title: "Change password", isBusy: busy == .password) { Task { await changePassword() } }.disabled(old.isEmpty || new.isEmpty || again.isEmpty)
                    }
                }
                Panel(padding: 20, snow: 2) {
                    VStack(alignment: .leading, spacing: 16) {
                        head("envelope", "Email", "Now: \(person.account.email)")
                        if problem?.part == .email { Message(text: problem?.words ?? "", isProblem: true) }
                        Field(label: "New email") {
                            TextField("you@example.com", text: $email).textContentType(.emailAddress).keyboardType(.emailAddress).textInputAutocapitalization(.never)
                                .autocorrectionDisabled().disabled(hasCode)
                        }
                        if hasCode {
                            Text("The code is on its way to \(person.account.email). It works for 10 minutes.").font(.note).foregroundStyle(Look.quiet)
                            CodeBoxes(code: $code, count: 6)
                            MainButton(title: "Change email", isBusy: busy == .email) { Task { await changeEmail() } }.disabled(code.count < 6)
                            Button("Start again") { (hasCode, code) = (false, "") }.font(.strong).foregroundStyle(Look.quiet).frame(maxWidth: .infinity)
                        } else {
                            MainButton(title: "Send the code", isBusy: busy == .email) { Task { await sendCode() } }.disabled(!email.contains("@"))
                        }
                    }
                }
            }
            .padding(.horizontal, 16).padding(.vertical, 12).frame(maxWidth: 560).frame(maxWidth: .infinity)
        }
        .scrollDismissesKeyboard(.interactively)
        .animation(.smooth(duration: 0.3), value: hasCode)
        .navigationTitle("Security").navigationBarTitleDisplayMode(.inline)
    }

    private func head(_ icon: String, _ title: String, _ words: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon).font(.system(size: 18)).foregroundStyle(Look.cream).frame(width: 44, height: 44).background(Look.cream.opacity(0.1), in: .circle)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.title); Text(words).font(.small).foregroundStyle(Look.quiet)
            }
        }
    }

    private func work(_ part: Part, _ act: () async throws -> Void) async {
        (busy, problem) = (part, nil)
        do { try await act() } catch { problem = (part, error.localizedDescription) }
        busy = nil
    }

    private func changePassword() async {
        guard new == again else { problem = (.password, "The two new passwords are not the same."); return }
        await work(.password) {
            try await person.workspace.changePassword(from: old, to: new)
            (old, new, again) = ("", "", "")
            person.tell("Your password is changed.")
        }
    }

    private func sendCode() async {
        await work(.email) {
            try await person.workspace.mailCode(for: email)
            hasCode = true
        }
    }

    private func changeEmail() async {
        let account = person.account
        await work(.email) {
            try await person.workspace.saveProfile(
                name: account.name, email: email, username: account.username ?? "", phone: account.phone ?? "", job: account.jobTitle ?? "", code: code)
            await person.app.checkNow()
            (email, code, hasCode) = ("", "", false)
            person.tell("Your email is changed.")
        }
    }
}
