# Working on MusicD Share Card

An Android app that turns what is playing into a picture and puts it where you want
it. These rules hold for every change. What has been learned about each part is in
[`notes/`](notes/README.md): **read the note for a part before changing it.**

---

## 1. Tested, or said not to be

**Do not ship a change you have not tested. If you cannot test it, say so in the same
breath as you hand it over.** Compiling is not evidence, and neither is a green suite
that never touches what was changed.

* **`npm run check` is green before every push.** The pre-commit hook runs the quick
  half (`npm run gates`), and CI runs all of it and will not build an APK without it.
* **A test proves something:** break the code once and watch it fail before trusting it.
* **Nothing here runs on a phone.** `:app` is compiled and linted in CI and no more, so
  say what was not checked. "Fixed" is a claim about a device somebody has tried it on.
* **When a report arrives, read the diagnostics before building a theory.** Settings →
  Diagnostics saves them with the log. Add a trace where there is none.

---

## 2. Where code goes

* **`:core` is the app and `:app` is a shell.** Anything that decides something goes in
  `:core`, which has the tests. The shell asks Android and passes the answer on.
* **The page never decides what the server can.** The server sends the answer
  (`choose`, `canQueue`, `why`) and the page draws it.
* **400 lines is the most a file may have**, tests and notes too. A file that needs more
  is split by what its parts are for. `tools/quality/file-length.js` enforces it.
* **One rule, one place.** A second caller moves a function somewhere shared; it is never
  copied. `Normalize` is where names are folded and compared, for everybody.
* **It is an Android app and nothing else.** No server build, no container. The page is
  still open to the rest of the house, at the address the app shows.

---

## 3. How it is written

* Names say what a thing is for. A function does one thing and is short enough to see.
* A comment says why, in plain words, and only where the code cannot. No history, no
  capitals for emphasis, no story of the bug: that belongs in the commit or in `notes/`.
* `// @ts-check` and JSDoc types on every JavaScript file. `const` first, `===` always.
* Kotlin: warnings are errors, and detekt's rules hold (`tools/lint/detekt.yml`).
* What a person reads (the page, the README, the changelog) is plain and short, and
  says what they can do.

---

## 4. Quality gates (machine-enforced)

| Command | What it does |
| --- | --- |
| `npm run tools` | installs the linters, once per clone |
| `npm run gates` | file length, ESLint, types, stylesheets, contrast; about ten seconds |
| `npm test` | the page in a real browser, and the small units |
| `npm run kotlin` | detekt and the `:core` tests |
| `npm run release` | icons, publishing, tagging and uploads, against stand-ins |
| `npm run check` | all of it |

* **Never loosen a rule to get green.** No suppression in the code, no `--no-verify`, no
  workflow edit that skips a gate, no test skipped or weakened. Find the cause.
* A rule that is wrong for this code is changed in its config, with the reason beside it.
* **This file shrinks as the tools take over.** A rule a tool can check becomes a gate.

`-Psharecard.coreOnly=true` leaves the Android module out, for a machine that cannot
reach Google's repository. `./gradlew :core:page -Psharecard.coreOnly=true` serves the
real page on port 8748, without a phone.

---

## 5. Branches, commits and pull requests

* **`main` is what people install.** Nothing is committed to it directly. Work is done on
  the branch named in the task; never push to another branch.
* **Do not open a pull request unless asked.** One change or one stage to each, squashed
  when it is merged, so the history reads as a list of what was done.
* Commits and descriptions say what and why, and what was not tested.
* **Ask before guessing when a choice is the user's to make:** a layout, a default that is
  hard to reverse, a version number.

---

## 6. Versions and releases

* **The numbering is 1.0.x, and 1.1.x only when the owner says.** A published number cannot
  be taken back, and the app compares them number by number.
* A build meant to be installed raises `versionName` **and** `versionCode` in
  `app/build.gradle.kts`, and gets a section in `CHANGELOG.md`, written for the person using
  the app. That section is what its release says.
* **Merging a new `versionName` to `main` publishes it:** CI commits the APK to `dist/`,
  where every installed app looks for updates, and gives that version a tag and a release.
  The owner asked for those. Nothing else makes a tag, and a merge that changes no version
  publishes nothing.
* `dist/`, the download links and the version badge are generated. Leave them alone.
* **The signing keystore is private key material.** It lives in CI secrets. Do not commit
  it, and do not change the key: an APK signed with a different one cannot install over the
  existing app. See [`docs/signing.md`](docs/signing.md).

---

## 7. What must stay true

* **A GET changes nothing**, on disk or off it. A new route that writes goes behind
  `Access.mayConfigure` in the same change.
* **A credential never leaves the process**, by a route or in the log: the PIN, Roon's token
  and the sign-in to Spotify. `Secrets` keeps them out of the log. The PIN is shown on the
  device itself and nowhere else.
* **Never poll.** The app looks when somebody opens it, comes back to it or presses Refresh, and
  when the song Spotify told of is over. Never on a fixed beat, and never out of sight.
* **Spotify's limits hold.** Every request goes through `SpotifyApi`, which sends nothing before the
  time Spotify gave. What nobody pressed goes through `OwnLooks` as well, sixty times an hour at most.
* **Remembering may never break the thing remembered.** A full disk, a refused upload or an
  unreadable file ends as "not remembered", never as a failed card or a red build.
* **A wrong answer is worse than none.** The wrong record's words, sleeve, date or queue
  entry must be refused, and the card left without.
* **No article is reproduced.** What the press wrote is read for an artist and an album, and
  linked under the publisher's name.
* **The update may only come from the host the manifest came from**, over https.
