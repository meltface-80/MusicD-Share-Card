# The server inside the app

Port 8748, on the house's own network. The port does not move: it is on Home Screens.

## Who may do what

- Reading is open. Changing something needs the device itself or its PIN, and only the
  device is shown the PIN. Which one is asking comes from the socket address.
- `Access.mayConfigure` guards every write, and a path that takes a POST is named.
- The PIN is in `pin.txt`. Up to 1.0.41 it was in `webhooks.json`, beside addresses that are
  credentials, so `FilePin` takes the PIN out of that file and deletes it. A backup can
  bring the file back, so it is looked for at every start.
- `/api/queue` and the update routes refuse a GET, which a browser may send by itself.
- When something works on one device and not another, look at the address first.
- The diagnostics file is gated too, because it says what has been played.

## Pictures

- `ArtProxy` fetches from a known player or a plainly public https address, and nothing
  else. Public has to be proved: `0177.0.0.1` is this machine.
- A server streaming to a speaker may supply that track's picture (`StreamHosts`). It is
  trusted for carrying the audio, never for being in the picture's address.
- A missing cover has four causes that look alike: no address, refused, a 404, or not an
  image. Each is written down.

## Settings and what is kept

- The sets hold what is switched on, so something new stays off. For reviews null means
  nobody has chosen, and the defaults are written out before one is changed.
- `TtlCache` can be kept on disk. It is read when first needed and never in a constructor,
  because it is built while Android's five seconds are running.
- Pages are served `no-cache` with an ETag: kept, and asked about each time. `no-store` sent
  all of it again on every visit.

## The log

- `EventLog` keeps the newest 4 MB in parts and drops the oldest part.
- `DiagnosticsFile` puts the report first and then as much of the log as fits.
- `Secrets` goes over every line of both. A new credential gets a rule there in the change
  that adds it.
- Print what a device sent, not only what was made of it. When the reading is wrong, the
  reading is the wrong thing to show.
- `/api/health` does not touch the network.

## Kotlin that behaves differently on Android

- `optString` gives the text "null", and `optBoolean` reads 1 as false. Use `str()` and
  `strOrNull()`.
- Android's regular expressions refuse a loose `}` or `]`, and in a companion object that
  stops the class loading. Escape them.
- An `Error` goes straight past `catch (e: Exception)`. Where a failure must not end the
  process, catch `Throwable`, and use `describe()` so the cause is named.
- `internal` in `:core` cannot be seen from `:app`. `ModuleSeamTest` looks for it.

Scans read files Gradle does not know about, so `core/build.gradle.kts` lists them as test
inputs. Scan for what must be true, over code and not comments, and refuse to find nothing.
