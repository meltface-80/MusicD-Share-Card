# Lyrion Music Server

Asked at the server, not the player, which knows almost nothing.

- Found by broadcast on UDP 3483. The `JSON` tag carries the web port.
- On radio, `playlist_loop` is the station and `remoteMeta` is the song. The second wins
  each field it has; an empty field in it is not an answer.
- `artwork_url` comes first. After it, each of `coverid`, `artwork_track_id` and `id` is
  tried in turn: a chain that stops at the first candidate is not a fallback. Seen:
  a `coverid` is hex (`c8536003`). A negative id is remote and has no cover path.
- Its true and false are 1 and 0, and `optBoolean` reads 1 as false. Use
  `LmsClient.truthy`.
- Seen: the broadcast answering, and the hex cover id. The rest is documented.

## Queueing

`LmsQueue` searches the library and sends `playlistcontrol cmd:add`. The answer says how
many tracks went in, and that number is checked. `cmd:load` replaces and plays, so it must
never appear there. Matching follows the same rules as Roon's.
