# Links under the card

- They are https links to a service's web address, which opens the app where there is one
  and the web player where there is not. A custom scheme does nothing without the app.
- The host is the part that goes wrong. An app that claims every path opens on its home
  screen for one it does not know: check `.well-known/assetlinks.json` first.
- `StreamingLinks.searchQuery` builds every search. A space is `%20`, because four
  services take a plus literally, and a slash becomes a space, because `%2F` is decoded
  into a path.
- The addresses are built on the server and never in the page.
- The row does not check whether a service has the record. The owner decided that: only
  some can be asked without an account.

## Qobuz

- Only an album id opens its app. `QobuzAlbum` reads one from the public search page and
  takes the exact album and artist, never the first hit. The page swaps the link when the
  answer comes, on the card, on suggestions and on Discover.
- On Android it goes by `qobuzapp://` with the package named. From cold, the https link
  opens the app on Home. `QobuzAlbum.appUri` is strict, because its answer is handed to
  Android.
- `LinkLog` writes down which way each link left the app.

## Reviews

- AllMusic is a search link: its album ids cannot be built from a name.
- A review chip is named after whoever wrote it, from a fixed list, never from a record.

## The preferred service

- It is kept in the browser's own storage, so each device has its own and no route has to
  write. Storage can throw, so every use of it is guarded.
- Holding a service's chip under the card chooses it. Discover asks, because nobody finds a
  long press. It is not limited to the services switched on in Settings.
- `/api/qobuz?picked=1` is the one exception to "switched off means not looked up".

## No accounts

Spotify and TIDAL need a developer account to queue or look up, and Qobuz has no public API.
The owner chose to stay without any.
