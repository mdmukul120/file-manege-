# Mukul Flix — Android

Developer: Mukul Ahmed.

Mukul Flix 1.3 uses `https://class6-api.vercel.app` as its only app-facing catalog and video resolution API. The launcher does not start the legacy MovieBox client. Browse and search on the home screen, open a title, tap **Find video sources**, and choose an available source. AniBox supports selecting a season and episode. Catalog entries and resolved videos depend on the provider; the native player opens supported direct HTTPS media, not web embeds. The app does not sign users in, check for app updates, or store resolved media URLs on disk.

Build with JDK 17 and Android SDK Platform 36:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The **Android APK** workflow verifies the APK signature and uploads `Mukul-Flix-debug`. The APK supports Android 7.0 or newer. A CI debug signature is not a stable update key; if Android detects a different signature on an existing standalone installation, uninstalling it first deletes its app data.
