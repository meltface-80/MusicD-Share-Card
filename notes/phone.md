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
  permission too, while a record waits to be added to Spotify and while the page is open in sight.

## Following the music

- The page waits on `/api/changes`, and `PhoneMusic` answers when Android tells of another song, a
  pause or music that goes on. So nothing is asked again and again. It stops listening when no
  page waits, and a change that was missed is what the next question is answered with.
- What Android does not tell of, because the music is on another player, is looked at when somebody
  comes back and when the song is over. The owner asked for that, within Spotify's limits: see "How
  often it is asked" in [spotify.md](spotify.md).
- Behind other apps the page goes on following this phone, which costs nothing. One question is held
  for five minutes, to have few of them. Chromium holds that long; Android's WebView has not been tried.
- A WebView counts as seen while its window is. That is Chromium's word for it, and not seen on a phone.
- What the phone tells is not taken for a room that was chosen, unless that is its own, or Spotify's,
  which plays one thing at a time. No speaker is asked because this phone went on.
- One song is told several times over, as its cover and its length arrive. The same title, still
  playing, is no change.
- The volume keys turn the player that Spotify is steering, and Android tells of each step
  (`VolumeWatcher`, `Loudness`). The page waits for that on `/api/spotify/volume`, and only while the
  slider is open. The steps are coarser than a hundred, so a finer number stays for as long as it fits.
- An app that plays on this phone is not told of a step. That is Android's broadcast
  `VOLUME_CHANGED_ACTION`, which is in no SDK. Android 17's own code sends both, and page and server
  follow them when put together on a desk. On the owner's phone the slider stood still all the same.
- So `MainActivity` tells the page of each volume key as well (`shareCardTurned`), and lets it through.
  Where Android has told of nothing a moment after the last one, Spotify is asked, twice at most
  (`now/keys.js`). Somebody pressed, so that is not looking by itself. Whether the slider has moved
  says nothing: an answer to an earlier question may have moved it.
- Android shows a step at once and takes it back after a second when the player did not follow it. So
  there is a second look after that.
- The log has the whole way: `volume key`, `listening to N session(s)`, `the phone says`, and the
  answer of `/api/spotify/volume`. The first that is missing is where it breaks.
- A finger that only touches a slider makes an `input` and no `change`, and neither does one that is
  called away. `now/slider.js` lets go of it then, or it would never move by itself again.
- Only the page on the phone itself is told. The rest of the house presses Refresh.
- A tell takes the lock of whoever listens, and closing takes the watcher's. So `SongWatcher`
  never tells from inside its own lock. Not seen on a phone: this part is compiled only.
