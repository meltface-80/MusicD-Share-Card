// @ts-check
/* Going on with the music: told by the phone, and never by asking again and again. */
import assert from "node:assert/strict";
import { after, afterEach, before, test } from "node:test";
import { held, onPhone, pause, start } from "./support.js";
import { R7, coming, controls, lookAgain, onR7, openOn, plays, words } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());
afterEach(() => app.leave());

/** A phone that tells when its music moves on, as the server passes it on. @param {any} rooms */
function phone(rooms) {
  let have = 4;
  /** @type {(() => void)[]} */
  let waiting = [];
  return {
    /** What it plays itself. @type {any} */
    here: null,
    /** What the rooms play, once that is not what the page was opened with. @type {any} */
    full: null,
    /** @param {boolean} [isNews] false where the wait was long enough, and nothing happened */
    tell(isNews = true) {
      if (isNews) have++;
      for (const go of waiting) go();
      waiting = [];
    },
    /** @param {URL} u */
    async answer(u) {
      if (u.pathname === "/api/now-playing" && u.searchParams.has("here") && this.here) return { json: this.here };
      if (u.pathname === "/api/now-playing" && !u.searchParams.has("here") && this.full) return { json: this.full };
      if (u.pathname === "/api/zones" && rooms) return { json: { selected: null, zones: rooms } };
      if (u.pathname !== "/api/changes") return undefined;
      if (u.searchParams.get("have") === String(have)) await new Promise((resolve) => { waiting.push(() => resolve(null)); });
      return { json: { have, follows: true } };
    }
  };
}

/** @param {any} [at] @param {any} [house] `account.connected` says whether Spotify is @param {any} [rooms] */
async function openWith(at, house = {}, rooms) {
  const its = phone(rooms);
  const isOff = house.account?.connected === false;
  const opened = await openOn(app, at, { ...house, answer: (_, u) => isOff && u.pathname === "/api/spotify"
    ? { json: house.account } : its.answer(u) }, isOff ? { before: undefined } : {});
  return { ...opened, its };
}

/** What was asked, without the waiting and what a new record is looked up for. */
const asked = () => app.asked.filter((line) => /now-playing|player|zones/.test(line)).map((line) => line.replace("GET /api/", ""));

const own = { ...onR7, zone: { uid: "android:this", name: "", source: "" }, source: "" };

/** What Android's WebView and a browser say when somebody goes to another app and comes back. @param {any} page */
const leaveAndReturn = (page) => page.evaluate(() => {
  for (const isHidden of [true, false]) {
    Object.defineProperty(document, "hidden", { configurable: true, get: () => isHidden });
    document.dispatchEvent(new Event("visibilitychange"));
    window.dispatchEvent(new Event(isHidden ? "blur" : "focus"));
    window.dispatchEvent(new Event(isHidden ? "pagehide" : "pageshow"));
  }
});

test("the phone tells of the next song, and only the phone and Spotify are asked about it", async () => {
  const { page, said, its } = await openWith();
  await plays(page, "Cloud Cover");
  await page.waitForSelector(".np .pause");
  app.asked.length = 0;
  its.here = { ...own, track: "Zen and the Art of Dating" };
  said.first = async () => { await pause(300); return controls(true, { track: "Zen & The Art Of Dating", atMs: 1000 }); };
  its.tell();
  await plays(page, "Zen and the Art of Dating");
  assert.equal(await page.textContent(".np-device"), "FiiO R7", "the room is the one it was");
  await plays(page, "Zen & The Art Of Dating");
  assert.deepEqual(asked(), ["now-playing?here=1",
    "spotify/player?album=Ensoulment&artist=The+The&service=spotify&heard=Zen+and+the+Art+of+Dating&playing=1"]);

  its.here = { ...own, album: "Dusk", track: "Dogs of Lust" };
  said.first = async () => { await pause(300); return controls(true, { track: "Dogs of Lust", saved: false }); };
  its.tell();
  await plays(page, "Dogs of Lust");
  assert.equal(await page.locator(".np .heart").count(), 0, "whether this one is saved is not known yet");
  await page.waitForSelector('.np .heart[aria-pressed="false"]');
  assert.match((await words(page))[2], /^Dusk/);

  await page.click("text=Queue");
  await page.waitForSelector("text=Spotify does not say what comes next.");
  said.queue = { next: [coming("Slow Emotion Replay")], waiting: [] };
  its.here = { ...own, album: "Dusk", track: "Helpline Operator" };
  said.first = controls(true, { track: "Helpline Operator" });
  its.tell();
  await page.waitForSelector(".queue-row >> text=Slow Emotion Replay");
  assert.equal(await page.textContent(".queue-row.on b"), "Helpline Operator");
  assert.deepEqual(page.faults, []);
});

test("a pause on the phone is seen here, and Spotify is told that it was one", async () => {
  const { page, said, its } = await openWith();
  await page.waitForSelector(".np .pause");
  app.asked.length = 0;
  said.first = controls(false);
  its.tell();
  await page.waitForSelector(".np .play");
  assert.deepEqual(asked(), ["now-playing?here=1", "spotify/player?album=Ensoulment&artist=The+The&service=spotify&playing=0"]);

  said.first = controls(true);
  its.here = own;
  its.tell();
  await page.waitForSelector(".np .pause");
  its.here = { ...own, playing: false };
  said.first = () => new Promise(() => {});
  its.tell();
  await page.waitForSelector(".np .play");
});

test("an answer from before a press is let go, and what it had to say is asked for again", async () => {
  let n = 0;
  const { page, its } = await openWith({ first: async () => {
    if (++n === 1) return controls(true, { saved: null });
    if (n > 2) return controls(false);
    await pause(500);
    return controls(true);
  }, press: controls(false) });
  await page.waitForSelector(".np .pause");
  its.here = own;
  its.tell();
  await page.waitForFunction(() => performance.getEntriesByType("resource").filter((e) => e.name.includes("here=1")).length === 2);
  await page.click(".np .pause");
  await page.waitForSelector('.np .heart[aria-pressed="true"]');
  await pause(600);
  assert.equal(await page.locator(".np .play").count(), 1);
});

test("a speaker the phone steers keeps its name, which the phone does not know", async () => {
  const speaker = { ...onPhone, track: "Cloud Cover", zone: { uid: "upnp:w", name: "WiiM", source: "UPnP" }, source: "UPnP" };
  const { page, said, its } = await openWith({ first: { shown: false } }, { full: speaker });
  await page.waitForSelector("text=Playing in WiiM");
  said.first = async () => { await pause(300); return { shown: false }; };
  its.here = { ...own, service: undefined, track: "Zen and the Art of Dating" };
  its.tell();
  await plays(page, "Zen and the Art of Dating");
  // Nothing is said of the room until Spotify has answered.
  await page.waitForSelector("text=Playing in WiiM");
});

test("while a button is being answered, what the phone tells is not asked about", async () => {
  const answer = held();
  const { page, its } = await openWith({ press: async () => { await answer.until; return controls(false); } });
  await page.click(".np .pause");
  app.asked.length = 0;
  its.tell();
  await pause(300);
  answer.letGo();
  await pause(300);
  assert.deepEqual(asked(), []);
  assert.equal(await page.locator(".np .play").count(), 1);
});

test("coming back is not a request, and neither is a song that is over", async () => {
  const { page, its } = await openWith({ first: controls(true, { atMs: 9500, lengthMs: 10_000 }) });
  await page.waitForSelector(".np .pause");
  await page.waitForFunction(() => performance.getEntriesByName(location.origin + "/api/changes").length === 1);
  await pause(100);
  assert.deepEqual(app.asked.filter((line) => line.includes("changes")), ["GET /api/changes", "GET /api/changes?have=4"]);
  assert.equal(asked().filter((line) => line.includes("here=1")).length, 1, "the first count is no news");
  await lookAgain(page);
  await pause(300);
  assert.equal(app.asked.filter((line) => line.includes("changes")).length, 2, "one question waits, however often somebody looks");
  app.asked.length = 0;
  its.tell(false);
  await pause(300);
  assert.deepEqual(app.asked, ["GET /api/changes?have=4"], "no news is asked about nowhere");
  app.asked.length = 0;
  await leaveAndReturn(page);
  await pause(2500);
  assert.deepEqual(app.asked, []);
  assert.equal(await page.textContent(".seek-times"), "0:100:10", "the clock stands at the end");
});

test("in a room somebody chose, only its own music is followed", async () => {
  const kitchen = { ...onPhone, zone: { uid: "sonos:2", name: "Kitchen", source: "Sonos" }, source: "Sonos", service: "" };
  const { page, said, its } = await openWith({}, {}, [R7, kitchen.zone]);
  await page.waitForSelector(".np .pause");
  await page.click('[aria-label="Share card"]');
  await page.selectOption("#zone", R7.uid);
  await page.waitForSelector("#similar a");
  await page.click("#back");
  app.asked.length = 0;
  its.here = { ...own, track: "Life After Life" };
  said.first = controls(true, { track: "Life After Life" });
  its.tell();
  await plays(page, "Life After Life");
  await pause(200);
  assert.equal(asked().length, 2);
  assert.match(asked()[1], /heard=Life\+After\+Life/);
  assert.equal(await page.textContent(".np-device"), "FiiO R7");

  said.first = { shown: false };
  its.full = kitchen;
  await page.click('[aria-label="Share card"]');
  await page.selectOption("#zone", "sonos:2");
  await page.click("#back");
  await page.waitForSelector("text=Playing in Kitchen");
  await pause(200);
  app.asked.length = 0;
  its.here = { ...own, track: "Ghosts" };
  its.tell();
  await pause(400);
  assert.deepEqual(asked(), ["now-playing?here=1"], "no speaker is asked about this phone's music");
  assert.equal(await page.textContent(".np-why"), "Playing in Kitchen");
});

test("music that is put on while nothing played is shown, and a card stays after its music", async () => {
  const silence = { playing: false, settled: true, reason: "No players found on the network." };
  const { page, its } = await openWith({}, { full: silence });
  await page.waitForSelector("text=Find my speakers");
  await pause(300);
  its.here = { ...onPhone, track: "Cognitive Dissident" };
  its.tell();
  await page.waitForSelector(".np-album >> text=Ensoulment");
  assert.equal(await page.locator("text=Find my speakers").count(), 0, "what was said about nothing is gone");

  await page.click('[aria-label="Share card"]');
  await page.waitForSelector("#similar a");
  its.here = null;
  its.tell();
  await pause(500);
  assert.equal(await page.locator("#stage > img").count(), 1);
  await lookAgain(page);
  await page.waitForSelector("text=Find my speakers");
});

test("where Spotify is not connected a card stays after its music, and Now playing does not", async () => {
  for (const connected of [false, true]) {
    const { page, its } = await openWith({ first: { shown: false }, staysHome: !connected }, { full: { playing: false, settled: true, reason: "Nothing is playing." },
      account: { connected } });
    its.here = onPhone;
    await (connected ? lookAgain(page) : page.click("#tab-card"));
    await page.waitForSelector(connected ? ".np-words >> text=Ensoulment" : "#similar a");
    await pause(200);
    its.here = null;
    its.tell();
    await pause(500);
    assert.equal(await page.locator("#stage > img").count(), connected ? 0 : 1);
    assert.equal(await page.isVisible("text=Nothing is playing."), connected);
  }
});

test("a page that is told nothing asks once", async () => {
  const { page } = await openOn(app);
  await page.waitForSelector(".np .pause");
  await pause(500);
  const waits = () => app.asked.filter((line) => line.includes("changes"));
  assert.deepEqual(waits(), ["GET /api/changes"]);
  await page.click("#tab-home");
  await pause(300);
  assert.equal(waits().length, 2, "Android may tell by now, and whoever looks finds out");
});
