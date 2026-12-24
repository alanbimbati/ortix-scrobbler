# Build instructions

You need JDK 25 (Gradle downloads the toolchain by itself if it is missing) and the Android SDK.
Nothing has to be configured to build: with no `local.properties` entries the app has no API keys and works offline.

Optional entries for `local.properties` (never commit this file):

```
# Your own Last.fm key, https://www.last.fm/api/account/create. Users can also type theirs in the app.
lastfm.key=
lastfm.secret=
# https://developer.spotify.com/dashboard/ — artist pictures; Deezer works without it
spotify.refreshToken=<base64 encoded client_id:client_secret>
# Signing
releaseGithub.alias=
releaseGithub.keystorePath=
releaseGithub.password=
releaseGithub.storePassword=
```

Do not use the keys of Pano Scrobbler: they belong to its author.

## Android

`bash gradlew :androidApp:assembleReleaseGithub` → `dist/`

There is a single flavour, with no proprietary dependency: no Google Play Services, Firebase, Play Core or
Play Billing.

## Tests

`bash gradlew :composeApp:jvmTest`

`MaiTest.parseYoutubeTitles` already fails in the original project at the commit this fork starts from.

## Desktop

- Compile the native library https://github.com/kawaiiDango/pano-native-components
- To package a build use [GraalVM CE 25](https://github.com/graalvm/graalvm-ce-builds) as both `JAVA_HOME` and
  `GRAALVM_HOME`; on Windows also install [Inno Setup 7](https://jrsoftware.org/isdl.php)
- `bash gradlew desktopApp:packageNativeImage`

## Icons

`python3 py-scripts/ortix_icons.py` regenerates every icon.
