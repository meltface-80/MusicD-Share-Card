# Sonos and UPnP

## Sonos

- Grouped rooms have no transport of their own. Ask the coordinator, through
  `Household.group()`: regrouping in the Sonos app moves it.
- Naming a room asks that room's group and no other (`Household.inGroup`).
- The [UPnP-to-Sonos bridge](https://github.com/meltface-80/UPnP-to-Sonos-UPnP-bridge) works
  against real players. Where this app's SOAP differed from it, this app was wrong:
  - faults are read even on an HTTP 500, before the status is judged;
  - the wrapper around a reply is matched loosely, because devices name it differently;
  - ten seconds is not a generous timeout.

## Metadata

- `dc:creator` is the wide credit ("Frank Ocean, John Mayer") and `upnp:artist` the
  main act. Read apart, or whichever came first in the document wins.
- `GetPositionInfo` describes the track and `GetMediaInfo` what the transport is
  playing. Radio, and some Connect sessions, fill in only the second. It is asked only
  when the first would not make a card.
- `Didl.merge` fills one from the other, for both sources.
- The parser is locked against external entities and is **not** namespace-aware: one
  unbound prefix made a real household unreadable. Lookups go by `Xml.localName`.
- Every hardening setting is applied through `quietly {}`. Android does not implement them
  all, and a throw while the class loads stops every later use of it.

## Other renderers

- A control address is never guessed. It comes from the description at the SSDP
  `LOCATION`, and the walk through its services does not stop at `AVTransport`.
- `/api/debug` prints each renderer's replies as they came. A reading of a reply is the
  wrong thing to show when the reading is what is wrong.
- Chromecast is a different protocol, and nothing here speaks it.

## Queueing on UPnP

Not built, and closed by the owner. Base UPnP holds one address and one "next", so
sending to it replaces what is playing. Real queues are vendor extensions. A WiiM Pro
Plus was seen offering `AppendQueue`, `BrowseQueue` and `SearchQueueOnline`
(`QueueContext` out of one, into the other); what goes in them was never learned.
Trying one is not a read: `ReplaceQueue` is on the same service. A suggestion there
opens in the streaming app instead, which works.
