// @ts-check
/* Nothing on any screen is cut off, down to the smallest phone. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { SERVICES, cutOff, onPhone, start } from "./support.js";
import { toNow } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** @type {import("./support.js").House} */
const house = { here: onPhone, on: SERVICES.map(([id]) => id) };

/** Spotify plays the card's record, on something with a long name, in a house full of players. */
const withPlayer = { ...house, here: { ...onPhone, service: "spotify", zone: { ...onPhone.zone, canQueue: true, canPlay: true } },
  extras: { preferred: [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }] },
  answer: (/** @type {string} */ _, /** @type {URL} */ u) => ({
    "/api/spotify": { json: { connected: true, onDevice: true, library: true } },
    "/api/spotify/home": { json: { albums: 17631, playlists: 124, note: "Reading your library: 1,250 of 17,631 albums.",
      more: false, have: 1, sleeves: { added: ["/api/art?u=1"], playlists: [], random: [] },
      random: { uri: "spotify:album:r", album: "An album with a name that is longer than most", artist: "A long list / Of acts / On it",
        released: "1991", isPlaylist: false, saved: true } } },
    "/api/spotify/played": { json: { signIn: true } },
    "/api/spotify/queue": { json: { waiting: [], note: "Shuffle is on, and Spotify tells only these songs.", next: [1, 2, 3].map((n) =>
      ({ uri: "spotify:track:" + n, title: "A song with a name that goes on for longer than the screen is wide", album: "",
        artist: "A long list / Of acts / On it", lengthMs: 3_725_000, can: n > 1 })) } },
    "/api/spotify/songs": { json: { uri: "spotify:album:a", songs: [1, 2, 3].map((n) => ({ at: n, number: 98 + n, disc: n, can: n < 3,
      uri: "spotify:track:" + n, title: "A song with a name that goes on for longer than the screen is wide",
      artist: "A long list / Of acts / On it", lengthMs: 3_725_000 })) } },
    "/api/spotify/library/genres": { json: { counts: { alt: 17631 }, note: "Looking up genres: 17,631 albums to go.", more: false, have: 1 } },
    "/api/spotify/search": { json: { next: null, items: [{ uri: "spotify:album:b", album: "An album with a name that is longer than most",
      artist: "A long list / Of acts / On it", released: "1991", isPlaylist: false, saved: true, kind: "Single" }] } },
    "/api/spotify/library": { json: { matches: 17631, total: 17631, note: "", more: false, have: 1, items: [
      { uri: "spotify:album:a", album: "An album with a name that is longer than most", artist: "A long list / Of acts / On it",
        released: "1991", isPlaylist: false, saved: true },
      { uri: "spotify:playlist:p", album: "Sunday morning, slowly", artist: "Ada", released: "1,204 songs", isPlaylist: true, saved: true }
    ] } },
    "/api/spotify/player": { json: { shown: true, playing: true, device: "The big room upstairs, by the window", saved: true,
      track: "A song with a name that goes on for longer than the screen is wide", atMs: 1000, lengthMs: 200_000,
      repeat: "off", volume: 30, sets: ["seek", "volume", "shuffle", "repeat"],
      buttons: ["previous", "pause", "next"].map((what) => ({ do: what, can: true })) } },
    "/api/similar": { json: { acts: [["Slint", "Spiderland"], ["Low", "Things We Lost in the Fire"], ["Bark Psychosis", "Hex"]]
      .map(([name, album]) => ({ name, album, year: "1991", url: "https://spotify.example/s" })) } },
    "/api/spotify/devices": { json: { devices: ["Kitchen", "Living Room", "Office", "Phone", "Bath", "Garden", "Hall", "Study"]
      .map((name) => ({ id: name, name, active: false })) } }
  })[u.pathname] };

for (const [width, height] of [[320, 568], [360, 640], [390, 664], [412, 915]]) {
  test(`every screen fits ${width}x${height}`, async () => {
    const page = await app.open(house, { size: { width, height } });
    const fits = async (/** @type {string} */ screen) => assert.deepEqual(await cutOff(page), [], screen);
    await page.waitForSelector("#stage > img");
    await page.click("#settings");
    await page.waitForSelector("#settings-updates");
    await fits("settings");
    for (const row of ["services", "app", "reviews", "zones", "updates"]) {
      await page.click("#settings-" + row);
      // The menu stays up until the next screen has what it needs, and has a button of the same name.
      await page.waitForFunction(() => !document.querySelector(".spinner, #settings-updates"));
      await fits(row);
      await page.click("#set-back");
    }
    await page.click("#settings-app");
    await page.click("[data-app=qobuz]");
    await page.click("[data-app=tidal]");
    await page.click("[data-app=roon]");
    await fits("a third app refused");
    await page.click("#tab-new");
    await page.waitForSelector(".newtile");
    await fits("discover");
    await page.click("#focus-open");
    await page.click("[data-open=alt]");
    await page.click("[data-genre=jazz]");
    await page.click("#focus-mark");
    await fits("focus");
    await page.click("#focus-keep");
    await page.click("#focus-show");
    await page.waitForSelector(".newtile");
    await fits("bookmarks");
    await page.click(".newtile >> nth=1");
    await page.waitForSelector("text=Wikipedia");
    await fits("record");
    assert.deepEqual(page.faults, []);
  });
}

for (const [width, height, fits] of /** @type {[number, number, boolean][]} */ (
  [[320, 568, false], [390, 664, true], [412, 915, true]])) {
  test(`Spotify's buttons and the bar leave everything in reach on ${width}x${height}`, async () => {
    const page = await app.open(withPlayer, { size: { width, height }, before: () => {
      localStorage.setItem("sharecard.preferredService", "spotify");
      localStorage.setItem("sharecard.library", "1");
    } });
    await page.waitForSelector(".home-chance");
    assert.deepEqual(await cutOff(page), [], "home");
    const lines = await page.$$eval(".home-words > b", (/** @type {HTMLElement[]} */ all) => all.map((one) =>
      Math.round(one.getBoundingClientRect().height / parseFloat(getComputedStyle(one).lineHeight))));
    assert.deepEqual([lines[2], lines[3], lines[4]], [1, 1, 1], "a name of one word is broken in two");
    await toNow(page);
    await page.waitForSelector(".np .pause");
    const spare = await page.$eval("#stage", (/** @type {Element} */ e) => e.clientHeight - e.scrollHeight);
    assert.equal(spare, 0, "Now playing has to be scrolled");
    assert.ok((await page.locator(".np-art").boundingBox()).width >= 119, "and its cover is gone");
    await page.click(".np-device");
    await page.waitForSelector(".sheet-row >> nth=7");
    assert.deepEqual(await cutOff(page), [], "the players");
    const beside = await page.locator(".sheet-panel").boundingBox();
    assert.ok(beside.y > 60, "there is nowhere left to put them away");
    await page.keyboard.press("Escape");
    await page.click(".np-tab >> nth=1");
    await page.waitForSelector(".queue-edit");
    assert.deepEqual(await cutOff(page), [], "the queue");
    await page.click(".queue-edit");
    assert.deepEqual(await cutOff(page), [], "changing it");
    assert.ok((await page.locator(".queue-list .queue-words >> nth=0").boundingBox()).width > 70, "the names have no room");
    await page.click(".queue-cancel");

    await page.click('[aria-label="Share card"]');
    await page.waitForSelector(".sim-row button");
    if (fits) assert.deepEqual(await cutOff(page), [], "the card");
    assert.ok((await page.locator("#stage").boundingBox()).height >= 89, "the card is gone");
    // A finger, unlike a test's click, only reaches what can be scrolled to.
    const hidden = await page.evaluate(() => {
      const wrap = /** @type {HTMLElement} */ (document.querySelector(".wrap"));
      const foot = /** @type {HTMLElement} */ (document.querySelector(".foot"));
      wrap.scrollTop = wrap.scrollHeight;
      const last = /** @type {Element} */ (document.querySelector(".sim-row:last-child"));
      return getComputedStyle(wrap).overflowY === "auto"
        ? last.getBoundingClientRect().bottom - foot.getBoundingClientRect().top : NaN;
    });
    assert.ok(hidden <= 0, `the last suggestion is ${hidden} below the screen`);
    await page.click("#tab-new");
    assert.equal(await page.evaluate(() => document.querySelector(".wrap")?.scrollTop), 0, "the next screen starts at its top");
    await page.click(".newtile >> nth=0");
    await page.waitForSelector("text=Play now");
    await page.waitForSelector(".track");
    assert.deepEqual(await cutOff(page), [], "a record");
    assert.ok((await page.locator(".track-words >> nth=0").boundingBox()).width > 120, "a song's name has no room");
    assert.ok((await page.locator(".mini-text").boundingBox()).width > 90, "the bar has no room for the names");
    for (const [n, what] of ["an album", "a playlist"].entries()) {
      await page.click("#tab-library");
      await page.waitForSelector(".newtile");
      assert.deepEqual(await cutOff(page), [], "the library");
      await page.click(`.newtile >> nth=${n}`);
      await page.waitForSelector("text=Back to Library");
      await page.waitForSelector(".track");
      assert.deepEqual(await cutOff(page), [], what);
    }
    await page.click("#tab-library");
    for (const sheet of ["Sort", "Focus"]) {
      await page.click(`#library-${sheet.toLowerCase()}`);
      await page.waitForSelector(sheet === "Sort" ? ".sort-row" : ".focus-chip[data-count]");
      assert.deepEqual(await cutOff(page), [], sheet);
      assert.ok((await page.locator(".sheet-panel").boundingBox()).y > 60, `there is nowhere left to put ${sheet} away`);
      await page.click("#sheet-close");
    }
    await page.click("#tab-search");
    assert.deepEqual(await cutOff(page), [], "an empty search");
    await page.fill(".search-field input", "album");
    await page.waitForSelector(".found:nth-of-type(3) .newtile");
    assert.deepEqual(await cutOff(page), [], "what was found");
  });
}

test("the chips are all one size, however long the name on one is", async () => {
  const page = await app.open({ ...house, extras: { links: [
    { service: "spotify", name: "Spotify", url: "https://spotify.example/x" },
    { service: "tidal", name: "A service with a very long name indeed", url: "https://tidal.example/x" }] } },
  { size: { width: 320, height: 700 } });
  await page.waitForSelector("#links a");
  const heights = await page.$$eval("#links a", (/** @type {Element[]} */ all) =>
    [...new Set(all.map((a) => a.getBoundingClientRect().height))]);
  assert.deepEqual(heights, [44]);
});

test("a few new records are the size of their sleeves, however tall the phone", async () => {
  const page = await app.open(house, { size: { width: 412, height: 915 } });
  await page.click("#tab-new");
  await page.waitForSelector(".newtile");
  const spare = await page.$$eval(".newtile", (/** @type {Element[]} */ tiles) => Math.max(...tiles.map((t) =>
    t.getBoundingClientRect().bottom - (t.lastElementChild?.getBoundingClientRect().bottom ?? 0))));
  assert.ok(spare < 40, `a tile has ${spare}px of nothing in it`);
});
