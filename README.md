# Mukul Flix — Android

Developer: Mukul Ahmed.

Mukul Flix 1.5 keeps the original home, explore, detail/player and library screens. Class6 supplies the movie and series catalog, regular search, details, stream resolution and new-title alerts. The separately labeled YouTube feature remains independent. Existing local watchlist, history, downloads and playback settings are retained. Available episodes, subtitles and video qualities depend on Class6. Sections without an equivalent provider feed can be empty rather than calling the old MovieBox API.

The movie catalog also queries HDPlay4u Gateway, MovieLinkBD and BanglaPlex. HDPlay4u provides native HLS; MovieLinkBD and BanglaPlex open their documented player in the browser and do not offer offline downloads through this integration. AniBox MovieBox-derived entries use their numeric subject ID rather than the catalog's prefixed ID when resolving playback.

Build with JDK 17 and Android SDK Platform 36:

```sh
./gradlew testDebugUnitTest assembleDebug
```

The **Android APK** workflow verifies the APK signature and uploads `Mukul-Flix-debug`. The APK supports Android 7.0 or newer. A CI debug signature is not a stable update key; if Android detects a different signature on an existing standalone installation, uninstalling it first deletes its app data.

In 1.6, Profile → Extension catalogs reads the two ZeroStream manifests as metadata only. It does not download or execute `.zs` packages. Use existing Home/Search for the built-in MovieLinkBD integration.
