# Links under the card

- They are https links to a service's web address, which opens the app where there is one
  and the web player where there is not. A custom scheme does nothing without the app.
- The host is the part that goes wrong. An app that claims every path opens on its home
  screen for one it does not know: check `.well-known/assetlinks.json` first.
- `StreamingLinks.searchQuery` builds every search. A space is `%20`, because Spotify
  takes a plus literally, and a slash becomes a space, because `%2F` is decoded
  into a path.
- The addresses are built on the server and never in the page.
- The row does not check whether a service has the record. The owner decided that: only
  some can be asked without an account.

## Which services there are

- The owner uses four: Spotify, Qobuz, TIDAL and Roon. Spotify is always offered, and the others
  only while their app is on the phone that runs this one. `ServicesHere` decides, for every
  screen and every device that opens the page. Android is asked each time, and not remembered.
- Android 11 and later answer "not installed" for a package that is not under `<queries>` in the
  manifest. The diagnostics say what it answered for each. TIDAL's package name is documented
  and not seen here.
- Roon is opened by the app and not by a link, so the page asks the app that holds it (`hasRoon`).

## Qobuz

- Only an album id opens its app. `QobuzAlbum` reads one from the public search page and
  takes the exact album and artist, never the first hit. The page swaps the link when the
  answer comes, on the card, on suggestions and on Discover.
- On Android it goes by `qobuzapp://` with the package named. From cold, the https link
  opens the app on Home. `QobuzAlbum.appUri` is strict, because its answer is handed to
  Android.
- `LinkLog` writes down which way each link left the app.

## The chosen apps

- It is kept in the browser's own storage, so each device has its own and no route has to
  write. Storage can throw, so every use of it is guarded.
- The owner asked for two at most, and each has a button on a record. The suggestions have room
  for one link, so they go to the first that has one: Roon does not. With none, to Spotify.
- An app that has gone is forgotten when the list is opened, or it would hold one of the two
  places with nothing there to take off.
- Holding a service's chip under the card puts it first. Discover asks, because nobody finds a
  long press. It is not limited to the services switched on in Settings.
- `/api/qobuz?picked=1` is the one exception to "switched off means not looked up".

## Accounts

Spotify is the only one the app signs in to, because the owner asked to add records to it: see
[spotify.md](spotify.md). TIDAL needs a developer account as well, and Qobuz has no public API.
Everything else works without any.
