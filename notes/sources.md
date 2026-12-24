# Where the answer comes from

`Source` is one place that can say what is playing: this phone, Roon, Lyrion, Sonos,
UPnP. `Sources` chooses between them.

## Choosing

- Ask whoever knows. A Sonos speaker that Roon is playing to has a session id where the
  title should be; Roon has the album.
- The best answer wins, not the first. `quality` ranks album and artist, then artist,
  then album, then title; playing beats paused. The order of the sources only breaks a
  tie, and the phone comes last in it.
- An answer that describes nothing is never drawn. "Nothing is playing" is true; a blank
  card looks like the app working.
- `Didl.looksLikeStreamId` recognises Roon's session ids. Keep it narrow: a false match
  throws away a real album.

## Rooms

- Ids carry their source (`roon:…`, `sonos:…`), and are split at the first colon: a
  Lyrion player is named by its MAC address.
- A named room is a lock. `Sources.inZone` answers for that room or not at all; only
  "Whatever's playing" may fall through to another. An empty `zone` parameter is not a
  room, and a room nobody named is never remembered as chosen.
- Several rooms playing is a choice, and the server says so (`choose`). One room still
  goes straight to its card. Silent rooms are listed, or they read as gone.
- One room seen by two sources becomes one tile when the names fold to the same text.
  One speaker under two different names cannot be recognised, and stays two.
- Rooms and services are off until switched on. Switched off means not asked, not hidden:
  `zoneFilter` refuses by id before anything is looked up. Review sources default on,
  because the card always had them; a null set means nobody has chosen.
- "No players found" and "none switched on" have different fixes, so `reasonForNothing`
  tells them apart.

## Finding things

- Looking happens once. A search that found nothing is an answer and is remembered like
  any other; forgetting it cost 37 seconds on every page load. Refresh looks again.
- Sources are asked at the same time, one thread for each source and never one for each
  room: `Household` keeps its layout unlocked, and two threads would both search.
- Broadcast and multicast are the first thing a mesh network breaks. Addresses typed into
  `SeedHosts` are tried by Sonos, UPnP and Lyrion alike.
- `notice()` speaks only when there is something to do: a Core waiting for approval, a
  permission for a room that has been switched on. Most homes have no Roon, and need no
  line about it.

## When a card is wrong

- Two sources that see one room are a free experiment: one row is the fault and the row
  beside it is often the answer.
- "Works with Spotify and not with Qobuz" on the same speaker cannot be the source, which
  is the same code. Look for what else differs.
- When a bug goes away without its fix, find out what is holding it up.
