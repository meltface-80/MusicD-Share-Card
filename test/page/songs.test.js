// @ts-check
/* The songs of a record under its buttons, and playing it from one of them. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { cutOff, onPhone, held, pause, start } from "./support.js";
import { controls, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const GOO = { uri: "spotify:album:goo", album: "Goo", artist: "Sonic Youth", released: "1990", isPlaylist: false, saved: true };
const MIX = { uri: "spotify:playlist:mix", album: "Drive", artist: "Ada", released: "3 songs", isPlaylist: true, saved: true };

/** @param {number} at @param {any} [more] */
const song = (at, more) => ({ at, uri: "spotify:track:" + at, number: at + 1, disc: 0, title: `Song <i>${at + 1}</i>`, artist: "",
  lengthMs: 185_000 + at * 1000, can: true, ...more });
const SONGS = [song(0), song(1, { artist: "Sonic Youth / Chuck D" }), song(2), song(3, { can: false })];

/**
 * A phone where Spotify plays, and one album and one playlist in its library.
 * @param {any} [at] what `openOn` takes, and `songs` for the answer about those @param {any} [options]
 */
async function open(at = {}, options = {}) {
  const its = { songs: { json: { uri: GOO.uri, songs: SONGS } }, ...at };
  const opened = await openOn(app, { staysHome: true, press: { ...controls(true, { song: "spotify:track:2" }), changed: true }, ...at }, {
    extras: { preferred: [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }], ...at.extras },
    answer: (/** @type {string} */ _, /** @type {URL} */ u) => {
      if (u.pathname === "/api/spotify/songs") return typeof its.songs === "function" ? its.songs() : its.songs;
      return u.pathname === "/api/spotify/library"
        ? { json: { items: [GOO, MIX], matches: 2, total: 2, note: "", more: false, have: 1 } } : undefined;
    } }, options);
  return { ...opened, its };
}

/** @param {any} page @param {number} [n] the album, or the playlist after it */
async function openRecord(page, n = 0) {
  await page.click("#tab-library");
  await page.click(`.newtile >> nth=${n}`);
}

/** @param {any} page */
const rows = (page) => page.$$eval(".track", (/** @type {HTMLElement[]} */ all) =>
  all.map((one) => [...one.children].map((part) => [...(part.children.length ? part.children : [part])].map((e) => e.textContent).join("|"))));
const asked = () => app.asked.filter((line) => line.includes("/songs"));
const lit = (/** @type {any} */ page) => page.$$eval(".track", (/** @type {HTMLElement[]} */ all) =>
  all.flatMap((one, n) => one.classList.contains("on") ? [[n, one.classList.contains("going")]] : []));

test("an album from the library lists its songs, with how long they are and who else is on them", async () => {
  const { page } = await open();
  await openRecord(page);
  await page.waitForSelector(".track");
  assert.deepEqual(await rows(page), [
    ["1", "Song <i>1</i>", "3:05"], ["2", "Song <i>2</i>|Sonic Youth / Chuck D", "3:06"], ["3", "Song <i>3</i>", "3:07"],
    ["4", "Song <i>4</i>", "Not available"]
  ]);
  assert.deepEqual(asked(), ["GET /api/spotify/songs?uri=spotify%3Aalbum%3Agoo&artist=Sonic+Youth"]);
  assert.equal(await page.isDisabled(".track >> nth=3"), true);
  assert.equal(await page.locator(".track-disc").count(), 0);
  await page.click("text=Back to Library");
  await page.waitForSelector(".newtile");
  assert.equal(await page.isVisible("#tracks"), false, "and they go with it");
});

test("an album of two discs says where the second begins", async () => {
  const { page } = await open({ songs: { json: { uri: GOO.uri, songs: [song(0, { disc: 1 }), song(1, { disc: 1 }), song(2, { disc: 2, number: 1 })] } } });
  await openRecord(page);
  await page.waitForSelector(".track");
  assert.deepEqual(await page.$$eval("#tracks > *", (/** @type {HTMLElement[]} */ all) => all.map((one) => one.className)),
    ["tracks-head", "track-disc", "track", "track", "track-disc", "track"]);
});

test("a tap plays the album from that song, and that one is lit once it is on", async () => {
  const { until, letGo } = held();
  const { page, sent, said } = await open({ first: controls(true, { song: "spotify:track:0" }) });
  await openRecord(page);
  await page.waitForSelector(".track.on");
  assert.deepEqual(await lit(page), [[0, true]]);
  const { press } = said;
  said.press = async () => { await until; return press; };
  said.first = controls(true, { song: "spotify:track:2" });
  await page.click(".track >> nth=2");
  await page.waitForSelector(".track.starting");
  assert.equal(await page.$eval("#tracks", (/** @type {HTMLElement} */ e) => e.inert), true, "one at a time");
  letGo();
  await page.waitForFunction(() => document.querySelectorAll(".track")[2]?.classList.contains("on"));
  assert.deepEqual(sent, [["play", { album: "Goo", artist: "Sonic Youth", uri: GOO.uri, at: 2 }]]);
  assert.deepEqual(await lit(page), [[2, true]]);
  assert.equal(await page.locator(".track.starting").count(), 0);
  assert.equal(await page.$eval("#tracks", (/** @type {HTMLElement} */ e) => e.inert), false);
});

test("whoever leaves before a song has started can tap one of the next record", async () => {
  const { until, letGo } = held();
  const { page } = await open({ press: async () => { await until; return controls(true); } });
  await openRecord(page);
  await page.click(".track >> nth=0");
  await page.waitForSelector(".track.starting");
  await openRecord(page, 1);
  await page.waitForSelector(".track");
  assert.equal(await page.$eval("#tracks", (/** @type {HTMLElement} */ e) => e.inert), false);
  letGo();
});

test("a song that is paused is lit and stands still, and where Spotify has to be told where to play it asks", async () => {
  const { page, sent, said } = await open({ first: controls(false, { song: "spotify:track:1" }) });
  await openRecord(page);
  await page.waitForSelector(".track.on");
  assert.deepEqual(await lit(page), [[1, false]]);
  said.press = (/** @type {any} */ asks) => asks.device ? { ...controls(true), changed: true } : { choose: [{ id: "k", name: "Kitchen", active: false }] };
  await page.click(".track >> nth=0");
  await page.click(".sheet-row");
  await page.waitForFunction(() => !(/** @type {HTMLElement} */ (document.querySelector("#tracks")).inert));
  assert.deepEqual(sent.map(([, asks]) => [asks.at, asks.device]), [[0, undefined], [0, "k"]]);
});

test("what goes wrong is said where somebody can see it, and the buttons stay", async () => {
  const { page, said, its } = await open({ songs: { status: 400, json: { error: "Spotify did not answer." } } });
  await openRecord(page);
  await page.waitForSelector(".tracks-note");
  assert.equal(await page.textContent(".tracks-note"), "Spotify did not answer.");
  assert.equal(await page.isVisible("text=Play now"), true);
  its.songs = { json: { uri: GOO.uri, songs: Array.from({ length: 40 }, (_, n) => song(n)) } };
  said.press = { json: { error: "Spotify is not open anywhere." }, status: 400 };
  await openRecord(page);
  await page.click(".track >> nth=30");
  await page.waitForSelector("text=Spotify is not open anywhere.");
  const [err, foot] = await Promise.all(["#err", "#mini"].map((what) => page.locator(what).boundingBox()));
  assert.ok(err.y + err.height <= foot.y + 1 && err.y > 0, "however far down the list");
  assert.equal(await page.$eval("#tracks", (/** @type {HTMLElement} */ e) => e.inert), false, "and another can be tapped");
});

test("songs that come late do not get onto the next screen", async () => {
  const { until, letGo } = held();
  const answers = [{ json: { uri: GOO.uri, songs: SONGS } }, { status: 400, json: { error: "Spotify did not answer." } }];
  const { page } = await open({ songs: async () => { const answer = answers.shift(); await until; return answer; } });
  while (answers.length) {
    await openRecord(page);
    await page.waitForSelector("text=Asking Spotify…");
    await page.click("text=Back to Library");
    await page.waitForSelector(".newtile");
  }
  letGo();
  await pause(150);
  assert.equal(await page.isVisible("#tracks"), false);
  assert.equal(await page.locator(".track, .tracks-note").count(), 0);
});

test("a record from Discover is looked for by its names, and only where this phone may tell Spotify what to do", async () => {
  const { page, sent } = await open();
  await page.click("#tab-new");
  const name = await page.textContent(".newtile-name >> nth=0");
  await page.click(".newtile >> nth=0");
  await page.waitForSelector(".track");
  assert.equal(new URL("http://x" + asked()[0].slice(4)).searchParams.get("album"), name);
  await page.click(".track >> nth=1");
  await page.waitForSelector("#tracks:not([inert])");
  assert.equal(sent[0][1].uri, GOO.uri, "found once is found");

  const none = await app.open({ full: onPhone });
  await none.click("#tab-new");
  await none.click(".newtile >> nth=0");
  await none.waitForSelector("text=Back to Discover");
  await pause(100);
  assert.deepEqual(asked(), []);
  assert.equal(await none.isVisible("#tracks"), false);
});

test("a playlist lists its songs too", async () => {
  const { page, sent } = await open();
  await openRecord(page, 1);
  await page.click(".track >> nth=1");
  while (!sent.length) await pause(10);
  assert.equal(asked()[0], "GET /api/spotify/songs?uri=spotify%3Aplaylist%3Amix&artist=Ada");
  assert.equal(sent[0][1].at, 1);
});

for (const [width, height] of [[320, 568], [412, 915]]) {
  test(`the picture keeps its size and the last song is within reach on ${width}x${height}`, async () => {
    const { page } = await open({}, { size: { width, height } });
    await openRecord(page);
    await page.waitForSelector(".track");
    assert.equal((await page.locator(".newone-art").boundingBox()).height, 240);
    assert.deepEqual(await cutOff(page), []);
    const below = await page.evaluate(() => {
      const wrap = /** @type {HTMLElement} */ (document.querySelector(".wrap"));
      wrap.scrollTop = wrap.scrollHeight;
      return /** @type {Element} */ (document.querySelector(".track:last-child")).getBoundingClientRect().bottom - wrap.getBoundingClientRect().bottom;
    });
    assert.ok(below <= 0, `the last song is ${below} below the screen`);
  });
}
