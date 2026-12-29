# Viola Workspace for iPhone and Android

The phone apps of the Viola Workspace, written from zero: Swift and SwiftUI on iPhone, Kotlin and Jetpack Compose on
Android. Both talk to the same server as the website and follow the same rules about who sees what.

| Folder | What it holds |
|---|---|
| `contract/` | Invented server answers that the tests of both apps read |
| `android/core` | Kotlin only: data, rules, roles, network |
| `android/app` | The Android screens, notifications, camera |
| `ios/WorkspaceCore` | The same data, rules, roles and network in Swift |
| `ios/Workspace` | The iPhone screens, notifications, camera |
| `ios/Reminders`, `ios/Shared` | The reminder cards of the Lock Screen and the Dynamic Island |
| `tools/` | The check for private data, and the script that writes the Android icons |

## Working on it

```sh
# Kotlin core, needs only Java 17 or newer
cd android && ./gradlew -PcoreOnly :core:test

# Swift core, on a Mac or on Linux
cd ios/WorkspaceCore && swift test

# Swift, in one style
cd ios && swift format format --in-place --parallel --recursive Workspace Shared Reminders WorkspaceCore/Sources WorkspaceCore/Tests

# Before every push: this repository and its history are public
tools/check-private.sh --history
```

## Rules

- No keys, service files, real people, real clients or notes about the server. Examples use invented names.
- Who may open what is decided in one place per app (`Access`), never inside a screen.
- A write is never sent twice on its own.
- The website writes in Outfit, a free font (`ios/Workspace/Look/Outfit`, with its licence). The Kurdish brand font is not stored here: the app gets it once from the website it belongs to.
