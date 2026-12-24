# Roon

The client is MusicD Remote Lite's, cut down to what is playing and the queue.

## Pairing

- Roon does not answer `register` until somebody presses Enable in Settings →
  Extensions. So it is sent and not waited for, with no deadline, and Refresh never
  closes an open socket: doing so left six copies of the extension in Roon's list.
- Only transport is required. Browse is optional, because a Core that refused it would
  leave the app unable to read what is playing.
- The rooms come some time after the app has started, so a look at the house gives a Core that
  can answer by itself a moment (`awaitRooms`). One that waits for Enable is not waited for.
- Looking for a Core happens once, and ends at the first that answers. It used to repeat
  every thirty seconds for ever.
- `now_playing.three_line` is track, artist, album, in that order.

## Queueing a suggestion

On a card from a Roon room, tapping a suggestion puts it at the end of that room's queue.

- The only action used is the one titled exactly "Queue". The menu opens with Play Now,
  which would stop the music. In another language nothing matches, and the link opens.
- A search result is a row that opens onto a screen holding the album again. The walk
  goes down through a row only when it is plainly the same record, three levels at most.
- The room is named from the first step: Roon offers actions to suit it.
- Every reply is read, the last one too, or a refusal is shown as a success. `is_error`
  may be the number 1.
- The search tries the plain act and album, then the album alone, then both as the
  suggestion spelled them. Suggestions carry Deezer's "(2008 Remaster)"; a library does not.
- A row that names nobody may match on its title. One that names somebody else is refused,
  and two that name nobody are both refused: no queue beats the wrong record.
- The link stays on the chip and is what happens when queueing cannot.
- Each step is written down with what Roon sent. That is what solved this in the end.

## Opening Roon

There is no link to an album: Roon has no web player and no address scheme for one. On
Discover the button says "Open Roon", never "Find on Roon", and copies the record's name.
`RoonApp` prefers Roon while a Core is paired and ARC otherwise. Android 11 says "not
installed" for a package the manifest does not name in `<queries>`. There is no Roon chip
in the links row; the owner declined one twice.
