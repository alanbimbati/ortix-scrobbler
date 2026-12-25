# Privacy Policy

#### Last updated

2026, December 24 UTC

### In short

Ortix Scrobbler keeps your listening history on your device. Out of the box it makes **no network requests**,
has no account, no ads, no analytics and no crash reporting. Its developers receive nothing.

Ortix Scrobbler is a modified fork of [Pano Scrobbler](https://github.com/kawaiiDango/pano-scrobbler) by
kawaiiDango, licensed under GPLv3 or later. The author of the original app is not involved in this version.

### What is saved on your device

- Title, artist, album, duration and time of the music you play, and the app that played it.
- If you choose a shared folder, the same data is written there as plain text files, with a random device
  identifier and the device name, which you can change. Whatever syncs that folder (Syncthing, for example)
  copies them to the devices you decided.

### What is sent, and only if you ask for it

- **If you connect an online service** (Last.fm, ListenBrainz, Libre.fm, Teal.fm, Pleroma or a compatible
  server), the music you play, your edits and your loved tracks are sent to it. Your user name and token stay on your device.
- **If you turn on online lookups**, or connect an online service, names of artists, albums and tracks may be sent
  to Last.fm, ListenBrainz or Deezer to look up information and pictures, depending on your settings.
- **If you link Syncthing with its API key**, the app asks the Syncthing of this same device (127.0.0.1) about the
  shared folder while that screen is open. Nothing leaves the device. On Android the key is saved encrypted with
  the Android Keystore; on desktop it is not saved.
- **If you transfer your settings to another device**, they travel over your local network.

Their privacy policies: [Last.fm](https://www.last.fm/legal/privacy), [Libre.fm](https://libre.fm/privacy),
[ListenBrainz](https://metabrainz.org/privacy), [Deezer](https://www.deezer.com/legal/personal-datas).

### Bug reports

Logs leave your device only if you share or copy them yourself.

### Cookies

Logging in to Last.fm uses a web view, whose cookies and data are deleted when it closes.

### Notification Read, Reply and Control (Android permission)

It is used to read what is playing in other apps, through the
[MediaSessionManager](https://developer.android.com/reference/android/media/session/MediaSessionManager)
API. The text of notifications is read only from these apps, if you enable them for scrobbling: Shazam, Ambient
Music Mod, Audile, Pixel's Now Playing.
