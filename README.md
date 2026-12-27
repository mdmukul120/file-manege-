# Mukul Flix — Android

Native Android rebuild based on [`adriyanmimu-tech/moviebox-mobile-apk`](https://github.com/adriyanmimu-tech/moviebox-mobile-apk/tree/beb71a94aac6d12af440089343e5794de2328bc2). This replaces the previous file organizer. The upstream web app and deployment workflows are not part of this Android project.

## Features

- The home feed includes a Discover shelf from the four Class6 catalog providers. Normal submitted searches query those providers alongside the original catalog; Class6 rows are metadata previews. No account or in-app update flow is required.
- Developer: Mukul Ahmed.

- Browse and search the catalog, open title details and play available streams.
- Resume playback, browse watch history and manage saved titles and offline downloads.
- **Smart Watchlist:** in **Me → My List**, search locally by title, sort by save date or title, and open a title directly from the results. The controls and empty-results message support English and Bangla. No subscription or network connection is needed for these controls.
- Android mobile and TV build profiles, plus picture-in-picture where supported.

## Build the APK

Use JDK 17 and Android SDK Platform 36. If your authorized catalog provider requires a key, set the `CINEPULSE_API_KEY` environment variable before building. Values compiled into the APK are visible to clients; do not put server-only credentials there. Supply your own `app/google-services.json` if you want Firebase features; it is not required for the debug build. Catalog, playback and download availability depend on configured providers and content rights.

```sh
./gradlew testDebugUnitTest assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` or download the `Mukul-Flix-debug` artifact after the **Android APK** GitHub Actions workflow succeeds. For TV, set `APP_PLATFORM=TV` before building. Production signing is separate: configure `KEYSTORE_PATH`, `STORE_PASSWORD` and `KEY_PASSWORD` for the release build (key alias `upload`). Do not commit signing files or credentials.

The standalone debug APK has a separate package ID so it can coexist with the
upstream APK even when signed with a different key. It does not migrate upstream
app data. Android 7.0 or newer is required. A debug key generated on a CI runner
is not a stable update key: a subsequent standalone build signed with a different
key will require uninstalling the standalone app first, which deletes its data.
