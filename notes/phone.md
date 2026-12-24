# What the phone itself is playing

`DeviceSource` reads Android's media sessions: whatever drives the lock screen. The
shell copies them into plain data and `:core` decides.

- To the person holding the phone, the phone comes first: `Sources.here()` is asked
  before the rooms are even listed, over loopback only, and needs no network. It counts
  only while this phone is making the sound.
- A phone steering a speaker reports a remote playback type. Seen with Spotify Connect to a
  WiiM: title, artist, album and cover are all there in 10 ms. So the card is drawn from
  them at once (`Sources.elsewhere`), with no room named, and the room follows when a
  speaker says that it plays the same record (`heardIn`). The two are one room: before
  that, they were offered as a choice.
- Everywhere else it is the last source, and one room, "This device", however many apps
  hold a session.
- Spotify and Qobuz were both seen giving title, artist, album and cover.
- Spotify was seen giving the act as "Iron Maiden • Lossless". `Sources` takes that off
  every answer (`SoundQuality`), or the record has no date and no genre: nobody is filed
  under that name.

## Covers

- Qobuz gives a public https address, which is used as it is.
- Spotify gives a `content://` that this app may not read. The picture's id inside it is
  the same as on Spotify's own CDN, so the address is rebuilt from the id, with our host.
  A host named by another app's metadata is never used.
- Any other app with only a `content://` has no cover yet.

## The permission

- It needs notification access, and an empty list is also what a silent phone looks
  like, so the two are reported apart. The call decides; the setting only explains.
- Android refuses that switch, at first, to an app from outside the Play Store. The way
  past it, App info → ⋮ → Allow restricted settings, appears only after the refusal. So
  the steps say: tap the switch even if it looks grey, then allow, then tap it again.
- Android may ask again after an update, because the app installs itself the old way.
  `PackageInstaller` sessions would avoid that and are not built.
- Coming back from that screen is the one return the page is told about.
- The diagnostics count the other apps with this access and never name them.
- `MediaAccess` is an empty listener. It never reads a notification. `SongWatcher` uses its
  permission too, and only while a record waits to be added to Spotify.
