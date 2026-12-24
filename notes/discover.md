# Discover

New records, most personal first: by acts played here, by acts like them, what the press
has just reviewed, and what is new this week.

- `PlayHistory` keeps an act, an album and when it was last seen, for sixty acts. No track,
  no counts, no log of when things were played. It is written on its own thread, after the
  card has been answered.
- Acts you play lead and cannot fill the screen, and each act has one record.
- ListenBrainz's window is one request however many acts there are. Only the latest few are
  widened with `Similar`, because each of those is a rate-limited lookup.
- A record sold again goes by its own name, with no date: the day of the reissue is not it.
- Albums only. The type is checked before the act's one place is taken, or a single hides the
  album. A row with no type is left out. A soundtrack or a live record is still an album.
- Seen: `editorial/0/releases` on Deezer answered an empty list. Replacing it with a chart
  would answer a different question, and that is the owner's to choose.

## Focus

- `Genres` is the only table of genres and styles. The page is sent it by `/api/genres` and
  has no list of its own. A tag that is no style in the table goes by its words, the narrow
  genre before the broad one, so the order of `GENRE_WORDS` matters.
- `Focus.admits` and `choices.js` hold the same rule on purpose: a style without a choice of
  its own goes with its genre. The page needs it to draw a tap, the server to keep a record.
- Seen: MusicBrainz's release-group search answers many records in one request, with their
  tags in the rows, so a screen costs one request and not one each. New records are often
  untagged, and then the act's own tags are asked for, again all at once.
- Seen: every genre chosen at once makes a query of some two hundred tags, and is answered.
- Seen: MusicBrainz answers 503 to a made-up client name whatever it is asked, and now and
  then to the app. That is no answer, not an empty one: the screen is not remembered, and
  says that something could not be looked up.
- An unknown genre is let through when only things to leave out were chosen, and not when
  something was asked for.
- The focus and the bookmarks are in the page's storage, like the choice of music app. There
  is no route that writes them.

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
