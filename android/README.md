# Workspace for Android

Your workspace in a native Android app: Mail (with the shared group inboxes you are in), Drive, Calendar, Tasks and the Assistant over the [Workspace API](../docs/API.md). Kotlin and Jetpack Compose with Material 3, the system's type and the console's colors, and no dependency beyond AndroidX and kotlinx. The launcher names it **Workspace**. It is the counterpart of the iPhone app in [`ios/`](../ios/README.md).

Two parts:

- `kit/`, a plain Kotlin module: every shape in API.md as a `@Serializable` class, the sign-in, the `TokenStore` interface and `WorkspaceClient`, which talks to the API. Nothing from Android, so it builds and tests on any JVM.
- `app/`, the app: the sign-in screen, the tabs, the create button, the Assistant and Settings, and one root screen per feature.

[AGENTS.md](AGENTS.md) has the structure and the conventions for working on it.

## Signing in

Every deployment of Workspace has its own address, so the sign-in screen asks for three things: your **workspace's address** (the one you open it at in a browser, such as `workspace.example.com`), your address and your password. The app first checks that a workspace answers at that address (`/api/health`), so a typo never sends your password to another site, then signs in through the workspace's own sign-in (docs/API.md, Signing in). An account with an authenticator app is asked for its six-digit code next, or a backup code. The session's token is kept encrypted with a key in the Android Keystore, and the address is remembered for the next sign-in. To use another workspace, sign out and enter its address.

- A release build signs in over HTTPS alone; a debug build also takes `http://` to the emulator's view of your computer (`10.0.2.2`) and `localhost`.
- A workspace with Duo turned on takes no sign-in on a password alone, and the app says so: Duo's prompt needs a browser. Use the workspace in a browser there for now.
- Signing out ends the session in the workspace too. A session ended in the workspace (Settings → Account → Sessions, "Sign out everywhere", a new password) signs the app out on its next request.

## Shared inboxes

When you are in a shared group inbox, Mail lists **Mailboxes**: your own and each shared inbox, with its unread count. Picking one shows its folders and labels; what you do there (read, archive, label, reply, a new message from the create button) happens in that inbox, and a reply goes out from the group's address with your name kept on it for the other members.

## Develop

Android Studio (or a JDK 17 or later and the Android SDK, with `ANDROID_HOME` set). From `android/`:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ANDROID_HOME=~/Library/Android/sdk
./gradlew :kit:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew installDebug
```

The kit's tests cover the decoding of every main shape, the address rules, the sign-in with its second step, the session's end on `401`, the shared inbox on every Mail call and the chat's event stream, all through a stub transport; the app's cover the sign-in's steps, the token store's sealing, the create menu's order and the date and avatar helpers. Nothing reaches the network.

### A local workspace

Start the workspace (`pnpm run dev` in the repository's root; its README has the setup, and the seed's `admin@example.com` / `password` signs in). The simplest way in from the emulator is to forward the port with `adb reverse tcp:5174 tcp:5174` and enter `http://localhost:5174`: the workspace's sign-in takes only its own address (`APP_URL`, `http://localhost:5174` in `.dev.vars`) as the origin of the request, and `adb reverse` has to be run again after the emulator restarts. Entering `http://10.0.2.2:5174` (with Vite started on `--host 127.0.0.1`, since on a Mac `localhost` can mean IPv6 alone, where `10.0.2.2` does not reach) also needs `APP_URL=http://10.0.2.2:5174` in `.dev.vars`, or Better Auth refuses the sign-in with "Invalid origin". To have the field filled in, build with `./gradlew installDebug -PworkspaceUrl=http://localhost:5174`, or launch with `adb shell am start -n software.rivi.workspace/.app.MainActivity -e WORKSPACE_URL http://localhost:5174`. A phone on the same Wi-Fi reaches your computer by its address: add that address to `app/src/debug/res/xml/network_security_config.xml` in a local change (Android scopes plain HTTP by host name, not by network) and start the workspace with `--host`.

## Notifications

Settings has a **Notifications** section: **Calendar events** with how long before they start, **Tasks due today**, and the time of the morning reminders (all-day events and the tasks due that day). They are reminders the phone schedules itself from the coming week's events (not the ones declined) and open tasks, planned again each time the app comes to the front, and put back after a restart. Android 13 and later ask for permission when you turn one on. A tap opens the event, or Tasks. The workspace's Worker sends no push, so there is no notification of new mail.

## Releases

There is no published build. The version is `versionName` in `app/build.gradle.kts`; the application id is `software.rivi.workspace`.
