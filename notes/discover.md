# Discover

New records, most personal first: by acts played here, by acts like them, what the press
has just reviewed, and what is new this week.

- `PlayHistory` keeps an act, an album and when it was last seen, for sixty acts. No track,
  no counts, no log of when things were played. It is written on its own thread, after the
  card has been answered.
- Acts you play lead and cannot fill the screen, and each act has one record.
- ListenBrainz's window is one request however many acts there are. Only the latest few are
  widened with `Similar`, because each of those is a rate-limited lookup.
- Albums only. The type is checked before the act's one place is taken, or a single hides the
  album. A row with no type is left out. A soundtrack or a live record is still an album.
- Seen: `editorial/0/releases` on Deezer answered an empty list. Replacing it with a chart
  would answer a different question, and that is the owner's to choose.

## The press

- A headline is read for an artist and an album and then thrown away. A feed's
  `description` is not read at all, so there is nothing to publish by mistake.
- Only feeds that write titles to a shape are used (`Editorial.FEEDS`). A guess out of prose
  puts the wrong sleeve on a review. The split is at the first colon: albums have colons.
- The review a record came from takes the place of the one the lookup would guess.

## Sleeves

- The picture in a feed is a press shot, not the sleeve. The sleeve is found on Deezer from
  the record, with a loose search and a strict check, album before single.
- They are asked for at the size of a tile. Every address for a picture is built by one
  function, `ArtRoute.link`: a second one spelled the parameter wrong for two versions.

## Remembering

- The screen is kept for an hour, keyed on what has been played, and sleeves for a week on
  disk. Refresh forgets the screen and not the sleeves.
- Hand an event `() => showNewMusic(false)`, never the bare function: it is called with the
  event, which is truthy, and asked for everything again on each tap.
- When a screen is added, look at what the caches were sized for.
