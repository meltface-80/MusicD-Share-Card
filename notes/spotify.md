# Adding to Spotify

The owner asked for it: a record tapped while an album plays in Spotify should come after the
album and not after the song. It was written against `FakeSpotify`, which answers as Spotify's
documentation says it would, so what follows is documented unless it says seen.

Seen on the owner's phone with 1.0.40: the sign-in, and a record added at the last song.
Straight away has not been reported on yet.

## What Spotify allows

- `POST /me/player/queue` takes one song and plays it next, in the middle of an album too.
  Songs in that queue play in the order they came. There is no way to say "at the end".
- `PUT /me/player/play` takes a list of songs and a position, and forgets what was playing.
- Nothing tells what follows a list an app gave it, so `LinedUp` remembers it, for six hours.
- Player requests are not promised to be done in order, so each waits for the one before.
- A song not sold in a country is swapped for another with an address of its own. `Song`
  keeps both, and its place on the album finds it when neither matches.

## The two ways

The owner wanted both, and chooses in Settings.

- **Straight away** starts the list again from the same second, with the rest of the album and
  the record behind it. There is a short break in the sound.
- **At the last song** holds the record and queues it when the album's last song starts. There
  is no break, and the app has to be running.
- When nothing is left to play after the song that is on, both of them queue it there and then.
  While Spotify's queue plays, a record joins that queue: starting again would lose it.
- A playlist, a radio and a shuffled album have no end to add to and are refused with the
  reason. The page then opens the record in Spotify, as it did before.

## Which taps add

- A suggestion goes to the room's own queue first, where it has one (Roon, Lyrion). Then it goes
  to Spotify, if that is the app it would open in. Discover has no room and does the second only.
- Seen: Spotify playing to a WiiM is the WiiM's room on the card, by UPnP. So the room cannot say
  whether Spotify is what is playing, and Spotify is asked when the tap comes.
- A device that would need the PIN is not offered it. Its button opens Spotify.

## Its devices as rooms

The owner's FiiO R7 runs Spotify's app. It answers no search of the network and need not be steered
from the phone, so only Spotify knows what it plays. Seen on the owner's phone with 1.0.49: it is
listed, and takes pause and play.

- `GET /me/player/devices` lists what Spotify is open on. Some models are left out of it, and
  `GET /me/player` names the one that is playing whatever it is, so both are asked.
- A room is known by its name. The ids are only "persistent to some extent", and a room that was
  switched on must not be lost with one.
- The names are kept, so that the room is there when the app is opened. The list is asked for
  when the house is searched, and nothing waits for it.
- One question answers for all of its rooms, so an answer is good for two seconds. With none of
  them switched on Spotify is not asked what it plays.
- This phone, and speakers that UPnP finds as well, are in the list too. One name is one room on
  the card; the phone has another name there than "This device" and stays a second one.
- It needs no further permission: reading what is playing includes the devices.

## Its buttons

The owner chose them from a list: play, pause and skip, another device, and play now. Written from
the documentation like the rest. Pause and play have been seen to work with the FiiO R7.

- They are drawn only when Spotify plays the record that is shown, by both names. On another record
  they would act on something nobody is looking at.
- An album by many acts is filed under "Various Artists", and a phone and most rooms tell who sings the
  song. Either name will do (`OnDevice.isBy`), and the next card names whom the last one named. While
  Spotify still has the last song the names differ, and the buttons stay (`otherSong`, `ManyActsTest`).
- Where Spotify does not answer the page keeps what it has, and looks again when the server says.
- Spotify takes a command before its own answers know of it. `SpotifyRemote` asks up to five times,
  400 ms apart, until they agree. One that never does is believed: the command was taken.
- After a skip to another album the answer carries the new card. The phone and the rooms may be a
  moment behind, and asking them could draw the old one again.
- The page shows a press at once. With several, only the last answer is drawn.
- Moving keeps the song and the second. The list is asked for when it is opened, because the ids
  change. A device with `is_restricted` takes no commands, so it is not offered.
- Play now gives the album's address and not a list of songs, so its end can be added to. It starts at
  the first song with shuffle on as well. What waits for the last song goes on waiting.
- A record lists its songs (`SongRoutes`), which is one request for fifty, and thirty albums are
  remembered. Playing from one gives the album and the song's place in it, so what follows is still the
  album. A playlist's places count songs that are gone.
- Playing the album that is on from another song is waited for like a skip: its address is the same before
  and after, and the first answers still have the old song.
- Nothing is started on a player nobody chose: with none active and several open, the page asks.
- Volume, seeking, shuffle and repeat are `Dial`s. A volume is believed at once: a player rounds it to
  its own steps, and waiting for the exact number held the slider up. `supports_volume` says who has one.
- `GET /me/player/queue` tells about twenty songs and no more, also where an album has more left.
  It says nothing of which were added by hand.
- Spotify's server is a second or two behind the phone. A question about a song or a pause that the
  phone has just told of says so (`heard`, `playing`), and is asked again until the answers agree.
- None of the dials, nor the queue, has been seen with the real Spotify yet.
- Not known: what becomes of songs in Spotify's own queue when another album is started.

## Changing the queue

The owner asked why it could not be done. Spotify has no call to take a song out of its queue or to
move one, so a change is a new start: the same song at the same second, and the songs as they are
wanted behind it (`SpotifyUpNext`, `SpotifyLineUp`). One start for all changes, because each is heard.

- Spotify tells twenty songs, and a list started with those alone would end there. The rest is read
  from the album, the playlist or the songs with a heart (`SpotifyLists`), or known from the last
  start. `UpNext` finds the songs that are told in it, and what is left after them goes along.
- Songs put into Spotify's own queue come first and are in nobody's list. They stay whatever is
  started, so they are shown apart. Those after the list are what Spotify goes on with by itself.
- Its own playlists answer 404 to an app, and shuffled it tells no order. Then only what is told can
  be kept, and that is said before anything is changed.
- The songs somebody saw come with the change, and what has been played since is let go of. When they
  are not found any more nothing is done, and the answer is how it is now.
- When nothing is left after the song, records that wait for the last song go along: nobody would
  hear that one start.
- Going to a song starts the list at its place, so what follows stays. In a shuffled list, in the
  songs with a heart and in Spotify's own queue it is Next, as often as it takes.
- At most 500 songs are given at a time. Spotify names no limit.
- None of this has met the real Spotify. To look at first: whether `uris` keeps the second, how long
  the gap is, and whether a playlist's places count songs that cannot be played, as is taken here.

## The library

The owner asked to save to it and to choose and play from it, and then for Mandarin's focus,
bookmarks and orders. Theirs has far more than ten thousand albums, and everything here is
measured by that.

- It takes permissions the first sign-ins did not ask for, and refreshing one never adds any. So
  what was allowed is kept (`SpotifyState.scope`), and without it the page offers the sign-in
  again. Everything else goes on working.
- Recently played has a permission of its own (`PLAYED`), which came later still. The library goes on
  without it, and only that tile asks for the sign-in.
- Home asks for everything on it at once (`/api/spotify/home`), out of what is known: its first answer
  waits for nothing, and nobody is asked about genres for a bookmark's sleeves.
- Spotify leaves the scope out of its answer when all that was asked for is allowed.
- An album in the library carries its address, so playing, adding and saving need no search and
  cannot find another record of that name. A name alone is still looked for.
- The heart is left out when Spotify does not say whether the album is saved. Without the
  permission it is there, empty, and a tap says what is missing.
- It is somebody's own collection. The tab is on the phone alone, and the route wants the PIN from
  anybody else.
- Only albums are saved from here.

### Reading and keeping it

- Fifty at a time is all Spotify gives, in 1.3 to 2.7 seconds. 1.0.49 read one part after the other
  while the tab was open and again at every start: ten minutes, and search saw only what had come.
  `LibraryShelf` reads three at once behind the screens, which takes a third of that.
- An app like the owner's may ask less often than a shop's, and nobody says how often. Three at
  once has not been seen with the real Spotify. A refusal ends the reading for a minute, so that the
  buttons under the card are not refused with it.
- It is kept in `library/albums.tsv`, a line to an album and added to while it is read, so a reading
  that was cut off goes on. `FileCacheStore` writes a whole shelf for each entry, which is no good
  for thousands.
- Afterwards the first part and the last album are asked for. What is new is on top. When the last
  is not in its place something was taken out, and halving finds it in some fourteen questions.
- Playlists come in the person's own order, so nothing can be told from a part. They are few, and
  read anew.
- The server searches, narrows and sorts, and the page asks for sixty at a time.
- While there is more to come, the page asks with `have` and is answered when something changed.

### Searching the rest of Spotify

- `SpotifySearch` asks `/v1/search` for albums. Ten is the most it gives at once since February 2026, and
  a thousandth place the last. What was answered is kept for an hour, so going back costs nothing.
- `Library.elsewhere` leaves out what the library's own search shows already, and a second edition of
  the same record. It marks as saved what is saved but was not found by those words.
- Spotify calls an EP a single. More than three songs is an EP here.
- Somebody typed it, so it does not count as a look of the app's own. It waits for half a second without a letter.

### Focus and dates

- Spotify gives apps like this one no genres, and a reissue has the date of the reissue.
  `LibraryFiling` asks MusicBrainz, forty albums to a question, starting with the reissues. Nothing
  is asked until somebody opens Focus or sorts by release date.
- It leaves a second between questions. MusicBrainz answers one at a time, and a card may want one.
- `library/music.tsv` keeps what was found. An album nobody has tagged is asked about again after
  ninety days.
- While albums are still being looked up, those nothing is known of are left out of a focus.
- How often an album was played, and in what quality it is, are not to be had from Spotify.
- Both files are left out of backups, and gone when Spotify is disconnected.

## How often it is asked

The owner wanted the app to look by itself and Spotify's limits to hold. Spotify has two and publishes
neither number: one for requests at one time, and a quota for each kind of request over a longer one.
About sixty requests a minute have been answered on the owner's phone without a refusal.

- `SpotifyTraffic` keeps what Spotify said (`Retry-After`), for everything in the app at once. Nothing
  is sent before that time. A break of up to ten seconds is sat out; the card waits for none.
- With `QUOTA_EXCEEDED` nothing is tried again, and only requests of that kind stop. Which kinds share a
  quota is not told, so they are parted by what they are about.
- `OwnLooks` is for what nobody pressed: sixty looks an hour, and none for a quarter of an hour after a
  break, so that a press is never refused because of one. A look is one request, or two with a new album.
- The next look is when the song is over and two seconds later. Spotify that still has the old song is
  asked after 4, 8, 16, 32 and 64 seconds, and then no more.
- A song skipped on the other player is seen when the old one would have been over, or on coming back.
- The rooms, the bar and the buttons ask at the same moment, and share one answer (`SpotifyPlayer.recent`).
- Settings → Diagnostics says how many requests there were within the hour, and every refusal.

## Hearing the last song

- `SongWatcher` is told by Android when Spotify's media session changes its song. Nothing asks
  in between, and nothing listens while no record waits.
- One song is announced several times, so the question is asked two seconds after the first.
  Spotify's server may still be on the song before, so an answer about another title is asked
  for again, four times in all.
- It needs the same notification access as reading what the phone plays.
- It hears the Spotify app on this phone and no other. Whether that follows the songs of a
  player that was started by hand has not been seen.

## The sign-in

- It is PKCE, with the owner's own Client ID and no secret. Spotify needs Premium for the
  player, and gives an app of one's own to its owner and a few people named on its page.
- The browser comes back to `/spotify`, which only serves a page. The page posts the code on,
  because a GET changes nothing.
- 127.0.0.1 is the phone itself only on the phone, so nobody else can connect it.
- A refresh token may be replaced by any answer, and lasts six months from the sign-in. Only
  `invalid_grant` means it is dead. After anything else it is kept.
- `spotify.json` holds it. It is left out of backups, and `Secrets` takes it, the codes and
  the words around them out of the log.
