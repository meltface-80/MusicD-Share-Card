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
  "(What's the Story)" and "(Taylor's Version)" stay.

## The date

- It is the release group's `first-release-date`, not a pressing's. Asking for releases
  dated a 1972 album 2003.
- The album is preferred to the single of the same name, and an exact name to a longer one.
- The fallback to pressings gives a year only: its day is when a reissue came out.
- Stored answers carry a version. Raise it when old ones would be wrong, or the fix looks
  as if it did nothing for a week.

## The genre

- One, and a broad one: the genre in `Genres` that the record's most chosen MusicBrainz
  genre belongs to. The owner asked for the parent and not the style.

## The write-up

Wikipedia's ranking does not choose the record. `albumArticleFits` wants the act named in the
article itself, or "Cult" by To/Die/For gets the words for "Cult of Static".

## The score

- It is in the listing at `/reviews/albums/`, in `__PRELOADED_STATE__`. A review page often
  has none in it. The blob is found by matching braces, and a review in it by its shape.
- `ratingValue` is an object. Best New Music comes from the flag beside the score; the words
  are in every page's menu.
- After the listing: the built address, the same without the edition, then the feed. An old
  review with a number in its address cannot be found.
- The reason the listing was empty is kept with it, because it is shared for an hour.

## Similar acts

- They are acts, not records, and the heading says so. Each comes with one album; a single
  is not an album, so `record_type` is checked against a list of one.
- ListenBrainz first, Deezer behind it. ListenBrainz has answered 400 so far: the name in
  `Similar.ALGORITHM` is wrong, and the list of right ones is in the body of its refusal.
  Without a MusicBrainz id it is not asked.
- The first row of a search is not the answer. Rows that carry the name are tried with the
  most followed first, and a namesake with no related acts is not the end.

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
