# Looking a record up

`Metadata` asks MusicBrainz and Wikipedia, `Pitchfork` its own site, `Similar`
ListenBrainz and Deezer.

## Names

- `Normalize.text` is the one folding rule. It expands letters that do not decompose
  (æ, ø, ß), and a hash before a digit is the word "number": Wikipedia files
  "#1 Record" under `Number_1_Record`. Elsewhere a hash is a key signature.
- `namesOverlap` anchors at the front, or "The Who" matches "The Guess Who". It cannot tell
  "Eagles" from "Eagles of Death Metal".
- Lookups and links use the first credited act (`primaryArtist`): players credit
  arrangers and writers too. The card still shows them all. The split is narrow: a spaced
  slash, "feat." and a semicolon separate; a comma, an ampersand and "AC/DC" do not.
- `stripEdition` takes off a trailing bracket whose words are an edition.
  "(What's the Story)" and "(Taylor's Version)" stay. The owner wants none of it seen, so
  `Normalize.albumName` is what every album is shown by, and `Sources` applies it.

## The date

- It is the release group's `first-release-date`, not a pressing's. Asking for releases
  dated a 1972 album 2003.
- An act has several records of one name. Seen: "Iron Maiden" is answered with a promotional
  collection of 2004, then one of 1998, then the album of 1980. `MusicBrainz.original` is
  the order they are chosen in, and the date, the genre and the act come from that one row.
- Two studio albums of exactly one name (Seal, Peter Gabriel) cannot be told apart, and the
  first is taken.
- A pressing only says which record it is of. The date is still that record's.
- Stored answers carry a version. Raise it when old ones would be wrong, or the fix looks
  as if it did nothing for a week.

## The genre

- One, and a broad one: the genre in `Genres` that the record's most chosen MusicBrainz
  genre belongs to. The owner asked for the parent and not the style.
- It is read from the row that has the date. Seen: a search row carries the same tags, with the
  same votes, as the record asked for by its id.

## The write-up

Wikipedia's ranking does not choose the record. `albumArticleFits` wants the act named in the
article itself, or "Cult" by To/Die/For gets the words for "Cult of Static". Seen: an album
named after its band got the page of the band, which names the act as well as any.

## The score

- It is in the listing at `/reviews/albums/`, in `__PRELOADED_STATE__`. A review page often
  has none in it. The blob is found by matching braces, and a review in it by its shape.
- `ratingValue` is an object. Best New Music comes from the flag beside the score; the words
  are in every page's menu.
- After the listing: the built address, the same without the edition, then the feed. An old
  review with a number in its address cannot be found.
- The reason the listing was empty is kept with it, because it is shared for an hour.

## Similar records

- `Similar` says who is like an act: ListenBrainz and Deezer together, those both name first.
  `Alike` turns that into records: of each act, the album most people tagged with the styles
  of the record playing. The votes say how alike it is and how well known, both at once.
- Seen: a dozen acts' albums do not fit in MusicBrainz's hundred rows. Judas Priest alone has
  forty with the concerts and collections, so those are left out by the question and the acts
  are asked about eight at a time.
- Seen: a sleeve may credit "Smashing Pumpkins", and a search for the words with "The" in
  front finds only their B-sides. `ReleaseGroups.by` leaves it out, for every search.
- When MusicBrainz does not answer, the album most people keep on Deezer stands in, without a
  year: Deezer dates the edition it sells. That is not remembered.
- Seen: ListenBrainz answers 400 to a dataset name it does not have, and lists those it does.
  `Similar.ALGORITHM` is one from that list. Without a MusicBrainz id it is not asked, and it is
  not waited for past two and a half seconds.
- Deezer refuses with a 200 and an error in it, "Quota limit exceeded". Everything that asks
  it shares `Deezer.gate`, which spaces out the starts and lets the answers overlap.
- The first row of a search is not the answer. Rows that carry the name are tried, those with
  exactly that name first and of them the most followed: Air is not Air Supply. A namesake
  with no related acts is not the end.

## How long it takes

- MusicBrainz is the slow one. Seen on several days: it refuses two searches in three for
  everybody (503, `X-RateLimit-Zone: search`), however far apart they are, and a record asked for
  by its id one time in three. A refusal takes 50 ms, and on a bad day one hangs for ten
  seconds. So a question is asked again each second for eight, and cut short after four
  (`JsonHost.Again`). Asking less is what helps: one question gives the date, the genre, the
  act's id and the styles.
- Everybody is asked at the same time, and what each says has a shelf of its own. One answer for
  all was only as quick as the slowest, and was forgotten whole when MusicBrainz was busy.
- `/api/extras` answers three times at most: with what is remembered (`fast`), after a second with
  what has come in (`soon`), and when everybody is done. The page draws again only for more.
- `Once` lets the card, the suggestions and Discover share a lookup that is still going.
- The card stops at three acts. Discover wants more of them, and goes on from there.

## Failing

- Every lookup keeps its attempts, and each line names its source and which failure it was.
  "Not this record" and "no score in it" are different faults.
- A refusal's body says why. Keep it, bounded, and never parse it as an answer.
- A filter asked of a server is checked again on what comes back.
- What is remembered is drawn at once, and the server says whether it is `whole`. The page
  guessed that from the fields once, and a record seen before Pitchfork was switched on
  never got its score.
- Hosts are injected, so the request itself is tested against a stand-in. Fixtures say
  whether they were seen; one missing the field a feature turns on proves nothing.
