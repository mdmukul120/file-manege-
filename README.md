# Mukul Flix — Android

Developer: Mukul Ahmed.

Mukul Flix 1.4 restores the original home, explore, detail/player and library screens. Class6 supplies the movie and series catalog, regular search, details, stream resolution and new-title alerts. The separately labeled YouTube feature remains independent. Existing local watchlist, history, downloads and playback settings are retained. Available episodes, subtitles and video qualities depend on Class6. Sections without an equivalent provider feed can be empty rather than calling the old MovieBox API.

Build with JDK 17 and Android SDK Platform 36:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The **Android APK** workflow verifies the APK signature and uploads `Mukul-Flix-debug`. The APK supports Android 7.0 or newer. A CI debug signature is not a stable update key; if Android detects a different signature on an existing standalone installation, uninstalling it first deletes its app data.
