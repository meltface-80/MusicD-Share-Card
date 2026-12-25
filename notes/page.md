# The page

Plain modules in `app/src/main/assets/web`, served by the app and tested in a browser by
`test/page`.

## The card

- `js/card/` draws Mandarin's card. Change it there first: the two apps make one picture. It
  was compared with Mandarin's own drawing pixel for pixel.
- The picture has to come through `/api/art`: a canvas that has drawn another site's image
  cannot be read back.
- The fonts are in the app, all six alphabets of them, with their licence. From Google, a
  slow connection stopped the page from running at all.
- An iPhone copies the card by a long press. `user-select: none`, a `touchstart` that
  prevents the default or anything laid over the image takes that away without a sign. Pinch
  is refused through the gesture events for that reason.

## Screens

The owner asked for Mandarin's layout and approved a drawing of four screens: Home, Now playing, its
queue, and the library with the bar. Later they asked for the Library exactly as Mandarin has it, and for
Search in the foot row, with the field only there once it is tapped.

- Home is there for whoever has Spotify connected on the phone, in place of Playing in the foot row.
  Pressing it is a request: another album, and a new look at what is on. Coming back to it is not.
- The place of its album is kept while it is not known yet, or the tiles under it would jump.
- Now playing is for whoever can steer Spotify. For anybody else the first screen is the card, as it
  was: a player without buttons is a card with less on it.
- `now/on.js` is the one place that knows what is on. The screen, the bar and the card read it.
- The clock runs in the page from the second Spotify told, and asks nobody. When it is through, the
  server has said when to look (`nextMs`), and `now/again.js` does so.
- `now/seen.js` alone knows whether the page can be seen. Behind another app only this phone is asked.
- An answer that was asked for before a press is let go, or the button jumps back. What only it
  would have said is asked for again.
- A card stays when the music stops: it is a picture of what was playing.
- The queue stands still while somebody changes it, and Spotify hears of it once, with Done. A song
  that is dragged stays in the page and its neighbours are moved: one that is taken out for a moment
  drops out of the hand (`now/movable.js`).
- Back goes to where the bar was tapped. A record goes back to the wall it was opened from
  (`From` in `record.js`), so whoever opens one says where that is.

### Library and Search

- The measures are those of Mandarin's `LibraryScreen`, `WallGrid` and `AlbumTile` on a phone: a bar 64
  high that lies over the sleeves, pills of 32, cards of three lines whether they are used or not. What
  Mandarin has and Spotify does not tell, such as plays and quality, is left out.
- `library/screen.js` draws its shelf, and Home opens it with the playlists. The tab is always the albums.
- `openSheet` gives a signal that is aborted when the sheet goes. Focus shows the wall afresh then and not
  with every chip, which would be a question each.
- Search asks its three parts by themselves (`search/part.js`), because the library answers in a moment
  and Spotify does not. What was found for other words is dimmed, not taken away.
- Ten more of Spotify's come near the end, and at most three tens in a row before somebody scrolls: where
  everything found is saved already, nothing is drawn, and it would go on by itself.
- The field gets the focus in the same call as the tap, or the phone keeps its keyboard down.
- `typing.js`: from Android 15 on the keyboard lies over the page, and only `visualViewport` says so.

## Layout

- The page is one screen and the card gives way. Only when the smallest card leaves too little
  room, on the smallest phones, does the page scroll. A record with its songs under it does so as well
  (`.wrap.long`), and an error then stays at the foot, where whoever tapped a song can see it. Diagnostics, a wall of sleeves and a long
  list of rooms scroll inside the stage.
- `100dvh`, never `100vh`: on an iPhone the second is taller than what can be seen.
- Every chip and button is one size, and a label never sets it. Four across, centred when
  there are fewer. Reviews and services never share a row.
- Type follows the width (`clamp`), not a breakpoint. Two phones either side of one were
  reported as an Android fault.
- `overflow-wrap: break-word`, never `anywhere`, which breaks words that would have fitted.
- A picture sized by its width cannot give way. Size it by its height.
- On Discover the sleeves run to the edges, and the space for the home indicator is inside
  the scrolling part.
- No Download on an iPhone, where a long press does it, or in the app, where a WebView's
  download writes no file.

## State

- A screen calls `claimStage` before it waits for anything, or a card still loading paints
  over it. A screen that is not about a record takes the card's rows down.
- Each answer about what is playing is shown as it comes. The same record again changes only
  the room under the card; it is drawn again only when the lookups have more to say.
- Refresh leaves the card up until there is another to put in its place.
- The spinner fades in late, or it would flash before every quick answer.
- "Whatever's playing" is an empty string, and falsy. The server's `selected` only seeds a
  page that has just opened; after that the picker is right.
- An error is written after a redraw, because drawing clears that line.
- The PIN is kept while the page is open: a redraw empties its field.
- The page is loaded once. When somebody comes back it asks what is on, for the bar and Now playing. A
  card stays: it is a picture of what was playing.
- A settings screen that needs nothing from the network does not ask for rooms, which can
  take ten seconds.
- What the diagnostics report, the page has to draw. `PageContractTest` checks both ways.

## Checking it

`node tools/screenshots.js` takes the pictures in the README and on the project page. Run it
when the look changes.

Look at it. Clipped names, squeezed grids and wrong labels were all found in a picture and by
no test. Copy an SVG path, never retype it: rounding an arc drew the cog as a flower.
