# MusicD Share Card

https://meltface-80.github.io/MusicD-Share-Card/

An Android app that makes a share card for whatever you're playing, and posts it
wherever you want it.

![A share card: the cover, the release date, the title, the artist, its genre and a few lines about the record](docs/screenshots/card.jpg)

The pictures here are the app's own screens, with made-up records.

## What it does

Open it and you get a card for the record that's on: cover, title, artist, release
date, its genre and a short description from **Wikipedia**. Then copy it and paste it
anywhere.

Under the card it links to the **Wikipedia** article and to the music apps you use.

With [Spotify connected](#adding-to-spotify) the row at the foot of the screen has **Home**, **Library**,
**Search**, **Discover** and **Settings**, and a bar over it says what is playing. Tap the bar for a player with the
queue behind it. The button at its top right makes the card. Without Spotify the card is the first screen.

<p>
  <img src="docs/screenshots/home.jpg" width="330" alt="Home: the day, a random album with Play now, and tiles for recently played, recently added, bookmarks, playlists, Discover and random albums">
  <img src="docs/screenshots/playing.jpg" width="330" alt="Now playing: a large sleeve, the song, the artist and the album, how far the song is, shuffle, back, pause, next and repeat, and under them the player, a heart and the volume">
  <img src="docs/screenshots/app.jpg" width="330" alt="The share card: the room it is playing in, Copy image, links to read about it and to hear it, and three suggestions">
</p>

The card, its button, the links and the suggestions fit one screen. The card stays put until
you press **Refresh**; leaving the app and coming back does not throw it away.

## Discover

For when nothing is on, or when what is on has been on long enough. It carries on from the three suggestions under the card: a wall of sleeves, old
and new, from several places that take turns:

1. **New records by acts you've played, and acts like them.** The app remembers the last
   sixty records it drew a card for (the act and the album, on this device, and nothing
   leaves it) and checks them against the last three weeks of releases on ListenBrainz.
2. **Records like the ones you played last**, from any year.
3. **Records of the genres you chose**, from any year, when a focus is on. They are the ones
   people keep in playlists named after those styles, checked against MusicBrainz's genres.
4. **New albums of those genres**, by anybody.
5. **What the press has just reviewed**, from **NME**. The headline is used
   to work out which album it is and is then thrown away. Not a word of anybody's writing is
   kept or shown: tap the sleeve and the first link goes to the review.

Each sleeve says why it is there: "Similar to Slint", "Shoegaze, 1991", "New in Hard Bop".
An artist has one place, and what you have already played is left to you.

**Focus**, at the top, narrows all of that to the genres you want. Tap a genre once
to have it, again to leave it out, once more to clear it. The arrow beside it opens its
styles, and any number of those can be on or off: a genre switched off takes its styles
with it, and a style switched off leaves its genre on.

**From** and **To** keep it to some decades. From the 1980s to the 2010s is 1980 to the end
of 2019, by the year each record first came out and not its latest reissue. With years and no
genre, it finds records of every kind from those decades. With genres only left out, it finds
records of all the others.

**Bookmark** keeps a focus under a name, and it becomes a button beside Focus. Tap it to
use it, and again to go back to everything. Like the choice of music apps, the focus and
the bookmarks are kept on each device.

<img src="docs/screenshots/focus.jpg" width="360" alt="Focus: the genres in a list, Jazz wanted and Metal left out, with the styles of Alt. and Indie open under it">

Cover art comes from the record rather than from the article beside it — the
picture at the top of a review is usually a press shot, and a press shot under
an album title is worse than no picture at all.

Tap any sleeve and the first buttons are **your** music apps, one or two of them:
*Find on Spotify*, *Find on Qobuz*, *Find on TIDAL*, whichever you chose. It asks
the first time, **Change apps** is under them, and it is also under **Settings →
Music apps**. The choice is kept on that device, so your phone and an iPad browsing
the same page can differ. **Roon** is on the list too on the phone itself, with one difference
worth knowing: Roon publishes no link to an album, so the button opens Roon, or
Roon ARC when you are away from your Core, with the record's name copied ready
to paste into its search.

Under that is the same row of links the card has: the review it came from if it
came from one, then Wikipedia and the services.

<img src="docs/screenshots/discover.jpg" width="360" alt="Discover: Focus and two bookmarks at the top, then nine sleeves, each with the record, the artist and why it is there">

The screen is remembered for an hour, so going back and forth costs nothing.
The round arrow beside Focus asks again, and brings records you have not just been shown.

## Where it finds the music

It works out what's playing by asking whoever actually knows:

- **Roon** — asked directly, through its own extension API
- **Lyrion Music Server** — asked over its JSON-RPC endpoint, so the card comes
  from the machine that owns the library rather than the endpoint playing it
- **Sonos** — for anything the speakers stream themselves (Spotify Connect,
  Apple Music via the Sonos app, radio)
- **UPnP / DLNA** — any other renderer on the network
- **Spotify** — whatever your own Spotify is open on, once it is connected: a music
  player that runs the Spotify app, a computer, a games console
- **This device** — what the phone or tablet running the app is playing itself

The first four are network sources: they ask something else on your network what
it is playing. A player such as a FiiO R7 with the Spotify app on it answers nobody on
the network, so there Spotify itself is asked. Connect it under **Settings → Spotify**,
open Spotify on the player, and it is under **Settings → Zones** to switch on.

**This device** is the exception and it closes the one gap they
all shared. Casting has always worked — Spotify Connect or Qobuz Connect to a
Sonos is the speaker playing it, and the speaker knows — but the same app
playing to the phone's own headphones was invisible to every one of them.
Android can report it, and this reads it: **Spotify and Qobuz are confirmed
working on a real device**, each giving the track, the artist, the album and a
cover, so the card is the same card. Any app that publishes a media session —
the thing that drives your lock screen and Bluetooth buttons — can appear here.

It is a room like any other, so it is **switched off until you ask for it**:
open **Settings → Zones** and turn on *This device*. Android also has to grant
**notification access** before the app can see any of it, and until it does the
app shows the two steps with a button for each:

1. **Turn on notification access** opens the switch. Tap it even if it looks
   greyed out.
2. **If Android refused**, which it usually does the first time for an app that
   did not come from the Play Store: this opens App info, where the three dots at
   the top have **Allow restricted settings**. Then do step 1 again. The three
   dots are only there once Android has refused, so if you can't see them, tap
   the switch in step 1 first. Android may ask for this again after an update.

It sees what is playing and never reads a notification.

**In the app on that phone, the phone comes first.** While it is playing music
of its own you get that card straight away, whatever else is on in the house and
with no Wi-Fi at all; pick another room from the list to see it instead. A phone
that is only steering a speaker does not count, and a browser on another device
still sees the whole house.

Every room it can see is in one list, whichever source found it. Leave it on
**Whatever's playing** and one room playing goes straight to its card. More than
one and it shows them as a grid of covers instead of choosing for you — the
silent rooms listed underneath, tap either for its card. When two sources see
the same room they collapse to one tile, and the one that knows the most about
the record supplies it.

Pick a room by name and you get that room, silence included. Each zone is
independent, so a room that is not playing says so rather than showing you
what is on somewhere else.

**Rooms are opt-in.** A fresh install finds everything on the network and shows
none of it: open **Settings → Zones** and switch on the ones you want. Anything
that was powered off — a TV, an amp — joins that list the next time it answers,
switched off, so nothing appears in your picker unasked. Settings also
holds **Services** — which work the same way, switched off until you
ask for them, so the links under the card are the ones you actually use and
nothing is looked up that you don't.

Changing any of this from another device asks for a PIN, shown on the app's own
screen. The device itself never needs it.

<p>
  <img src="docs/screenshots/settings.jpg" width="330" alt="Settings: Services, Music apps, Spotify, Reviews, Zones, Updates and Diagnostics">
  <img src="docs/screenshots/zones.jpg" width="330" alt="The Zones screen: a switch for each room found, with the source named under it">
</p>

Two sources seeing the same room list it twice, each under its own name, so
you can choose which one describes it — a Sonos speaker Roon is playing to is
better described by Roon.

<img src="docs/screenshots/rooms.jpg" width="360" alt="Four rooms playing, each with its cover, and a silent one listed underneath">

## Install

[**Download musicd-share-card-1.0.58.apk**](dist/musicd-share-card-1.0.58.apk)
and sideload it on an Android device running 8.0 or newer. Open it and the card
is there. That's the whole thing — nothing else to run, no server, no account.

Every new version is also a
[release](https://github.com/meltface-80/MusicD-Share-Card/releases) with its own
tag, and what changed in each one is in the [changelog](CHANGELOG.md).

### Updating

The app updates itself. When a newer version is published it says so at the top
of the page; press **Update** and it downloads it, checks it, and hands it to
Android to install. **Settings → Updates** does the same whenever you want to
look. The button is only on the device running the app, because that is where it
installs.

Every version from 1.0.31 on is signed with the same key, so a new one installs
straight over the top and keeps your settings.

## Using it from your other devices

While the app is running, anything else in the house can open the same card in a
browser:

```
http://<the Android device>:8748
```

The app shows that address on screen and in its notification, so it suits a
device that is always on: a FiiO R7, a tablet in a dock, an old phone on a
charger. Nothing extra is installed on the iPad or the laptop. It's just a web
page.

| | |
| --- | --- |
| iPhone / iPad | Press and hold the card to copy or save it |
| Android | **Copy** |
| Desktop | **Copy** or **Download** |

## Roon

**Roon won't report anything until you let it in.** In Roon, go to
**Settings → Extensions** and enable **MusicD Share Card**. It only asks once —
the approval is remembered, including across restarts.

Until you do, the app will say so rather than looking broken.

It asks Roon for transport only. It doesn't browse your library, and it has no
playback controls of any kind.

## Reading about it, and finding it

Under the card is a row of links for whatever is playing:

- the **Wikipedia** article the description came from
- a search for the record on **Spotify**, and on **Qobuz** and **TIDAL** when their
  apps are on the phone that runs Share Card

**Settings → Services** decides which of the services appear. Switched off, a
service is not linked and is not looked up. Install Qobuz, TIDAL or Roon and it is
offered the next time you look; remove it and it is gone.

<img src="docs/screenshots/services.jpg" width="360" alt="The Services screen: a switch for each of Qobuz, TIDAL and Spotify">

They're searches rather than links to the album itself — that needs each
service's own id for the record, and their APIs need credentials. Qobuz is the
exception: it resolves the real album and opens the app on it.

**Settings → Album reviews** is one switch, for the few lines from Wikipedia. Switched
off, they are not looked up.

<img src="docs/screenshots/reviews.jpg" width="360" alt="The Album reviews screen: one switch, for Wikipedia">

There's no Roon link. Roon has no web player and no link scheme — still an
open feature request, not an oversight — so there's nothing a tap could go
to.

**But on a card that came from a Roon zone, tapping a suggestion puts that
record on the end of that zone's queue** instead of opening a search. Only
that: it never starts or changes what is playing. If Roon doesn't have the
record — likely, since a suggestion is something you haven't played — the tap
opens the streaming search as it always did.

**Spotify can do the same** once you connect it, and more: see [Adding to Spotify](#adding-to-spotify)
and [Now playing](#now-playing).

## Similar records

Three records like the one playing, under the links, each by a different artist. The artists
are the ones ListenBrainz and Deezer put closest to this one, and the album is the one of
theirs that most people on MusicBrainz file under the same styles as this record. No account
and no key.

They open in the first app chosen under **Settings → Music apps**. If that is Spotify and it is
connected, a tap adds the record to it instead, whichever room the card is from. **Hold a service
chip** under the card — Qobuz, TIDAL, whichever — to put that one first. It takes a
tick, and it's remembered per device, so your phone and the iPad can differ.

## Adding to Spotify

Spotify's own **Add to queue** puts a record right after the song that is on, in the middle of
the album. Connect Spotify under **Settings → Spotify**, and a tap on a suggestion, or on **Add
to Spotify** in Discover, puts the record after the album instead. Choose how:

- **Straight away** lines it up at once. The sound stops for a moment, because Spotify has to
  start its list again from the same second.
- **At the last song** waits, and adds it when the album's last song starts. The sound does not
  stop, but Share Card has to be running until then, if only in the background. The screen shows
  what is waiting, and lets you call it off. It is the Spotify app on this phone that tells it
  which song is on, so keep that open too when the music is on another player.

It needs Spotify Premium and a free Client ID of your own, and the screen has the four steps.
It works while an album is playing. In a playlist, or with shuffle on, there is no end of an
album to add to, so the tap says so and opens the record in Spotify.

<img src="docs/screenshots/spotify.jpg" width="360" alt="The Spotify screen, connected: Straight away is ticked, and under it At the last song">

## Home

With Spotify connected the app opens here.

- **Random album** is one out of your library. Tap its sleeve to read about it, or **Play now**. There
  is another one each time you press **Home**.
- **Recently played** has the albums you played last, on any of your players. Spotify tells of the last
  fifty songs.
- **Recently added**, **Playlists** and **Random albums** open your library that way.
- **Bookmarks** has the ones you made in your library.
- **Discover** opens the wall of [records you might like](#discover).

If you connected Spotify before version 1.0.52, **Recently played** asks you to sign in once more,
because Spotify wants your permission for it. Everything else works without that.

## Now playing

Tap the bar with what is playing. It is there for whatever Spotify plays on whichever player.

- **Back, pause or play, and next**, with **shuffle** and **repeat** on either side.
- **The line of dashes** says how far the song is. Drag along it to go somewhere else in the song.
- **The name of the player**, such as *FiiO R7*. Tap it to send the music to another one that Spotify
  is open on. The song goes on where it was.
- **The heart** saves the album to your Spotify library, and takes it out again. A record opened from
  Discover has **Save to Spotify** for the same.
- **The speaker** opens the volume, which goes with the buttons of your phone. It is not there for a
  player that keeps its volume to itself.
- **Queue** has the songs that come next, about twenty of them, which is as far as Spotify tells. Tap
  one to go to it. **Change** takes songs out with the cross, and moves them by the handle.
- **The button at the top right** makes the share card.

The arrow at the top left goes back to where you were.

The next song is shown by itself. When Spotify is closed on this phone and the music is on another
player, Share Card looks when a song is over and when you come back to the app. A song you skip on the
player itself shows up then. Press **Home** to look at once.

**▶ beside a suggestion** plays that album now, from its first song. Discover has **Play now** for the
same. If Spotify is not playing anywhere, you are asked where.

The buttons are on the phone that runs Share Card, and need Spotify Premium. A few players take no
commands from other apps. Spotify says which, and then the reason is there in place of the buttons.
For music that does not come from Spotify the screen is there without them.

<img src="docs/screenshots/queue.jpg" width="360" alt="Queue: the song that is on, and under it the songs that come next, each with its sleeve, its artist and its length">

<img src="docs/screenshots/change.jpg" width="360" alt="Changing the queue: each song with a cross to take it out and a handle to move it, and Cancel and Done at the foot">

Spotify lets no app take a song out of its queue. So **Done** starts the same song again at the same
second, with the rest as you want it, and the sound stops for a moment. Songs added in Spotify itself
stay: only Spotify can take those out. For some lists it tells no more than these songs, and then the
music ends with the last of them. The screen says so before you change anything.

## Your Spotify library

With Spotify connected there is a **Library** in the foot row on the phone, with the albums you saved.
Your playlists open from **Home**.

- **Tap an album** to play it now, add it to the end of the one that is on, or read about it. Its
  tracks are listed there: tap one to play the album from that one on.
- **Tap a playlist** for the same, or to open it in Spotify.
- **Search** is the magnifying glass in the foot row. It finds what is in your library by any part of a
  name, and under that whatever else Spotify has, to play, add or save.
- **Focus** keeps the albums to some genres, styles or decades, or to what you saved lately. It says
  how many you have of each.
- **Sort** by when you saved it, album, artist, release date or at random. Tap the same one again to
  turn it round.
- **Bookmarks**, behind the ribbon, keep a focus and an order under a name of your own.

The first time, all of it is read from Spotify: a few seconds for hundreds of albums, two or three
minutes for ten thousand. You can use what is there already. After that only what changed is asked
for, when you open the library after an hour or tap **Look again at Spotify** in **Sort**.

Genres and original release dates come from MusicBrainz, the first time you open Focus or sort by
release date. That is once for every album, and half an hour or more for many thousands. It goes on
while you do something else.

If you connected Spotify before version 1.0.49, the library asks you to sign in once more, because
Spotify wants your permission for it. Signing out of Spotify in Settings removes what was kept.

<img src="docs/screenshots/library.jpg" width="360" alt="Library: Back, Focus, Sort and bookmarks at the top, how many albums there are, then nine sleeves on cards with the album, the artist and the year">

<img src="docs/screenshots/library-focus.jpg" width="360" alt="The library's Focus: saved in the last month to the last year, decades from and to, and the genres with how many albums there are of each">
<img src="docs/screenshots/search.jpg" width="360" alt="Search: a field at the top with a word in it, the album in the library that matches, and under it six more by the same band on Spotify">

## If something looks wrong

Open **Settings → Diagnostics**. It asks every source and tells you what it found,
what it didn't and the most likely reason, along with what the review and
suggestion lookups were asked and what they answered.

**Save diagnostics file** puts all of that in a text file in your Downloads
folder, with the app's log after it: what it did, up to the moment you pressed the
button, and the trace of the last crash if there was one. The log holds the newest
4 MB and the file is never larger. The PIN and the sign-ins to Roon and Spotify
are left out. It does say what has been played, so look before you post it somewhere
public.

## Licence

MusicD Share Card is copyright (c) 2026 Lewis Menzies (Music Duck / MusicD) and
is released under the MIT License — the full text is in [LICENSE](LICENSE). In
short: do what you like with it, as long as the copyright notice and the licence
travel with it. It comes with no warranty.

The card is [MusicD Remote Lite's](https://github.com/meltface-80/Android-Random-Remote),
ported so both apps draw the same picture, and the Roon client comes from there
too — same copyright holder, same licence. Album text is from Wikipedia under
CC BY-SA, which is why the credit stays on the card. Manrope is under the SIL
Open Font License 1.1, and that licence ships with it in
[`app/src/main/assets/web/fonts/OFL.txt`](app/src/main/assets/web/fonts/OFL.txt).
