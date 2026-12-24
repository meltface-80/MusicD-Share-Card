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

## Layout

- The page is one screen and the card gives way. Only when the smallest card leaves too little
  room, on the smallest phones, does the page scroll. Diagnostics, a wall of sleeves and a long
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
- The page is loaded once. It does not ask again when somebody comes back to it.
- A settings screen that needs nothing from the network does not ask for rooms, which can
  take ten seconds.
- What the diagnostics report, the page has to draw. `PageContractTest` checks both ways.

## Checking it

`node tools/screenshots.js` takes the pictures in the README and on the project page. Run it
when the look changes.

Look at it. Clipped names, squeezed grids and wrong labels were all found in a picture and by
no test. Copy an SVG path, never retype it: rounding an arc drew the cog as a flower.
