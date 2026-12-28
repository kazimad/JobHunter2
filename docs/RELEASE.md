# The release of the Android app

The iOS app has no release: it runs only in the simulator (ADR-041). [DEVELOPMENT.md](DEVELOPMENT.md#the-ios-app) tells how to put it there.

One phone, no store (B-011). The release is signed with a key of its own, made small by R8, and tells Firebase Crashlytics about crashes
(ADR-033). None of its settings is in git: without them the same commands build an app that is not signed, has no server and reports nothing.

## Once

1. **Start the server** and register the app in Google Cloud: [deploy/README.md](../deploy/README.md).
2. **Make the key.** The script asks for the address of the server and for the client id. It writes everything into
   `~/.gradle/gradle.properties` and prints the SHA-1 of the key:

   ```bash
   deploy/setup-release.sh
   ```

3. **Tell Google Cloud about the key.** "Clients", "Create client", type **Android**, package name `com.jobhunter2.app`, the SHA-1 from the
   script. Without it the sign-in works only in the debug app.
4. **Add Firebase** in the [console](https://console.firebase.google.com). Names of the pages are from December 2026.
   1. If you have a billing account, Google links it to a new project by itself, and Firebase takes the plan that you pay for by use. Crash
      reports are free, so unlink it first: "Billing", "Your projects", "Disable billing" next to the project. The plan must be "Spark".
   2. Create a project and choose "Add Firebase to Google Cloud project": the one of the sign-in. Google Analytics: **no**. The app says that it
      has no analytics.
   3. Add an Android app with the package name `com.jobhunter2.app`. The other fields can stay empty.
   4. Download `google-services.json` and put it here. Git does not see it:

      ```bash
      mv ~/Downloads/google-services.json androidApp/src/release/
      ```

5. **Keep a copy** of the folder `~/.jobhunter2` and of the lines `jobhunter…` from `~/.gradle/gradle.properties` in a safe place, for example in a
   password manager. An app with another key cannot replace the old one. Then the only way is to delete the app and install it again. The data
   come back from the server, but what was not sent yet is lost.

## Every release

1. Raise `versionCode` and `versionName` in [androidApp/build.gradle.kts](../androidApp/build.gradle.kts) and commit it. Crashlytics shows the
   commit next to a crash, so build only what is committed.
2. Connect the phone, switch on "USB debugging" there and run this in the main folder. In a git worktree the build does not find the commit:

   ```bash
   ./gradlew :androidApp:installRelease -PuploadMapping
   ```

   `-PuploadMapping` sends Crashlytics the file that turns the short names of R8 back into ours. Without `google-services.json` leave it out.

The debug app has the same package name but another key, so Android refuses to put one over the other. Delete the old one first:

```bash
adb uninstall com.jobhunter2.app
```

## Check that crashes arrive

This makes the app crash. Then open it again: the report goes at once or at the next start.

```bash
adb shell am crash com.jobhunter2.app
```

In a few minutes the console shows it under "Crashlytics". Every crash has the type `Crash`, and the real kind of the error stands next to it,
here `RemoteServiceException`. The app removes the texts of errors, because they can hold a piece of a vacancy (spec 004, FR-29).

## When something changes

- **A newer Crashlytics.** Since version 21.1.0 it can send a dump of the whole memory, and the app has no switch for that. Before an update look
  for such a switch, and check what the version sends.
- **A new library with reflection.** R8 can remove what it needs. The debug app does not show this, so try the release too.
- **New data in a report**, for example a key or a log of Crashlytics: change the privacy policy in the same commit (spec 004, FR-27).
