# Discover

More of what the card suggests, old and new. `NewMusic` asks several places at once (`Places`)
and lets them take turns: `NewRecords` (new by acts played and acts like them, and the press), `Alike`
(like the records played last), `Catalogue` (of the genres chosen) and `GenreLookup` (new in
those genres). The owner asked for this: new releases alone were not what Discover is for.

- `PlayHistory` keeps an act, an album and when it was last seen, for sixty acts. No track,
  no counts, no log of when things were played. It is written on its own thread, after the
  card has been answered.
- An act has one place on the screen. Acts played may be there with something new, and not
  with something old.
- Refresh sends what was on the screen to the back, and moves a whole genre on to its next
  styles. The day does that too.
- ListenBrainz's window is one request however many acts there are, and is kept for an hour: it
  is the same for every focus. Only the latest few are widened with `Similar`, because each of
  those is a rate-limited lookup.
- A record sold again goes by its own name, with no date: the day of the reissue is not it.
- Albums only. The type is checked before the act's one place is taken, or a single hides the
  album. A row with no type is left out. A soundtrack or a live record is still an album.
- Seen: `editorial/0/releases` on Deezer answered an empty list, so it only fills gaps.

## Filling the screen

- Seen: some places answer in half a second and others in fifteen, nearly always for want of
  MusicBrainz. So the screen is shown while it is being filled (`Filling`), and a record that is
  shown stays where it is.
- `/api/new?have=6` is answered when there are more than six records, or no more to come. The
  page asks again while there is `more`. That is not polling: it is the rest of one answer, and
  it ends with the screen. Without `have` it is answered when it is finished.
- A quick place has its share of the screen and no more until it is known what the others have
  (`Shares`). Everybody is waited for 600 ms first, so that the screen begins with some of each.
- Every place is asked for as much as a question or two will bring, all at the same time. Only a
  screen that is not full looks further, one place after another. What the card has found
  already is what `Alike` begins with, so that costs nothing.
- One question to MusicBrainz is worth six seconds on a bad day, so they are what to save. Seen:
  fifty records in one question are answered as readily as twenty, with room to spare in the
  hundred rows.
- Seen: comparing each name in the window with each act played took a phone five seconds. They
  are looked up by their first word instead (`Normalize.firstWord`).
- Deezer allows fifty requests in five seconds and does not mind them coming at once.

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
  something was asked for. With only things left out, every other genre is looked through.
- The focus and the bookmarks are in the page's storage, like the choice of music apps. There
  is no route that writes them.

## Any year

- Seen: MusicBrainz's tag search without a date puts records nobody has heard of first: one
  tag and one vote is its best match. It checks well and proposes badly.
- Seen: playlists on Deezer named after a style propose well. Five of them for Shoegaze agree
  on Loveless and Souvlaki. `StylePlaylists` counts how many a record is in.
- MusicBrainz's tags have the last word. Where it has none, or does not answer, two playlists
  are enough, unless the name is a collection's or the only track seen is the title track,
  which is what a single looks like. The act's own tags are another question, and are only asked
  for when nobody else can say what a record is.
- Seen: Deezer's genre charts and its genre artists are this week's pop, whatever the genre.

## Decades

- `Years` is two decades. A record is judged by the day it first came out, which only
  MusicBrainz knows. Without one it is left out.
- Seen: Deezer has playlists for most styles and decades by name, "Shoegaze 90s". A few places
  are asked, each style in another decade, so eight of them are some of everything.
- `Alike` keeps five albums of each act. The best known may be from another decade.
- When the years asked for are over, nobody is asked what has just come out.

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
