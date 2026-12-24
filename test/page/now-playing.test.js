// @ts-check
/* Now playing, its queue, the bar on the other screens, and the share card behind the share button. */
import assert from "node:assert/strict";
import { after, afterEach, before, test } from "node:test";
import { onPhone, pause, start } from "./support.js";
import { coming, controls, nextUp, onR7, openOn, plays, words } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());
afterEach(() => app.leave());

/** @param {any} page */
const titles = (page) => page.locator(".queue-row b").allTextContents();
/** @param {any} page */
const lit = (page) => page.$eval(".meter > i", (/** @type {HTMLElement} */ i) => parseFloat(i.style.width));

test("the app opens on Now playing where Spotify is connected, and on the card anywhere else", async () => {
  const { page } = await openOn(app, { first: controls(true, { track: "The Whisperers" }) });
  await plays(page, "The Whisperers");
  await page.waitForSelector("text=Rock");
  assert.deepEqual(await words(page), ["The Whisperers", "The The", "Ensoulment · 1991 · Rock"],
    "the song is as Spotify has it, and the year is the record's own");
  assert.equal(await page.textContent(".seek-times"), "1:004:00");
  assert.equal(await page.isVisible("#bar"), false);
  assert.equal(await page.isVisible("#mini"), false, "it says all of that itself");
  assert.deepEqual(page.faults, []);

  const plain = await app.open({ here: onPhone });
  await plain.waitForSelector("#stage > img");
  assert.equal(await plain.isVisible("#back"), false);
  await plain.click("#tab-new");
  await plain.waitForSelector("#mini >> text=Ensoulment");
  assert.equal(await plain.locator("#mini .icon-only").count(), 0, "there is nothing to press");
  await plain.click(".mini-open");
  await plain.waitForSelector("#stage > img");
});

test("the song's place goes on by itself while it plays, and stands still when it is paused", async () => {
  const { page, said } = await openOn(app, { first: controls(true, { atMs: 9000, lengthMs: 20_000 }) });
  await page.waitForSelector(".np .pause");
  const from = await lit(page);
  await pause(2300);
  const asked = app.asked.filter((line) => /now-playing|player/.test(line)).length;
  assert.ok(await lit(page) >= from + 7, `${from} to ${await lit(page)}`);
  said.press = controls(false, { atMs: 5000, lengthMs: 20_000 });
  await page.click(".np .pause");
  await page.waitForFunction(() => document.querySelector(".seek-times")?.textContent === "0:050:20");
  await pause(1300);
  assert.equal(await lit(page), 25);
  await page.click("text=Queue");
  await page.click(".np-tab >> nth=0");
  assert.equal(await lit(page), 25, "drawn again, it is where it was");
  assert.equal(app.asked.filter((line) => /now-playing|player/.test(line)).length, asked + 1, "the clock asks nobody");
});

test("the queue lists what comes next, and is asked for again after a skip", async () => {
  const { page, said } = await openOn(app, { queue: { next: [coming("I Hope <b>You</b> Remember"), coming("Some Days")],
    waiting: [{ album: "Dusk", artist: "The The" }] } });
  await page.click("text=Queue");
  await page.waitForSelector("text=After the last song");
  assert.deepEqual(await titles(page), ["Cloud Cover", "I Hope <b>You</b> Remember", "Some Days", "Dusk"]);
  assert.equal(await page.textContent(".queue-row.on b"), "Cloud Cover");
  assert.equal(await page.locator(".queue-length >> nth=1").textContent(), "3:05");

  said.queue = { next: [coming("Some Days")], waiting: [] };
  said.press = controls(true, { track: "I Hope You Remember" });
  await page.click("text=Now playing >> nth=0");
  await page.click(".np .next");
  await plays(page, "I Hope You Remember");
  await page.click(".np-tab >> text=Queue");
  await page.waitForFunction(() => document.querySelectorAll(".queue-row").length === 2);
  assert.deepEqual(await titles(page), ["I Hope You Remember", "Some Days"]);

  said.queue = { next: [], waiting: [] };
  await page.click(".np-tab >> text=Queue");
  await page.waitForSelector("text=Spotify does not say what comes next.");
  assert.equal(await page.getAttribute(".np-tab >> text=Queue", "aria-selected"), null);
  assert.equal(await page.getAttribute(".np-tab.on", "aria-selected"), "true");
});

test("an answer that comes later leaves the queue open", async () => {
  const { page } = await openOn(app, { queue: { next: [coming("Some Days")], waiting: [] } }, { lan: 600 });
  await page.waitForSelector(".np .pause");
  await page.click("#tab-card");
  await page.click("text=Queue");
  await page.waitForFunction(() => document.querySelectorAll(".queue-row").length === 2);
  await page.waitForFunction(() => !(/** @type {HTMLButtonElement} */ (document.getElementById("refresh")).disabled));
  await pause(100);
  assert.deepEqual(await titles(page), ["Cloud Cover", "Some Days"]);
  assert.equal(app.asked.filter((line) => line.includes("spotify/queue")).length, 1);
});

test("a queue that cannot be read says why", async () => {
  const { page } = await openOn(app, {}, { answer: (_, u) => u.pathname === "/api/spotify/queue"
    ? { status: 400, json: { error: "Spotify did not answer." } } : undefined });
  await page.click("text=Queue");
  await page.waitForSelector("text=Spotify did not answer.");
  assert.deepEqual(await titles(page), ["Cloud Cover"]);
});

test("the share button draws the card without asking what is playing, and back is Now playing", async () => {
  const { page } = await openOn(app);
  await page.waitForSelector(".np .pause");
  app.asked.length = 0;
  await page.click('[aria-label="Share card"]');
  await page.waitForSelector('#stage > img[alt="Share card for Ensoulment by The The"]');
  assert.match(await page.textContent("#now"), /Playing in FiiO R7/);
  assert.equal(await page.isVisible("#mini"), false);
  await page.waitForSelector("#similar a");
  assert.deepEqual(app.asked.filter((line) => line.includes("now-playing")), []);

  app.set({ full: { ...onR7, album: "Burning Blue Soul" } });
  await page.click("#refresh");
  await page.waitForSelector('#stage > img[alt*="Burning Blue Soul"]');
  await page.click("#back");
  await page.waitForSelector(".np-album >> text=Burning Blue Soul");
});

test("the bar is on the other screens, and the way back is to where it was tapped", async () => {
  const { page, sent } = await openOn(app);
  await page.waitForSelector(".np .pause");
  assert.equal(await page.evaluate(() => getComputedStyle(/** @type {Element} */ (document.querySelector("[aria-label=Back]"))).visibility),
    "hidden", "it was not opened from anywhere");
  await page.click("#tab-new");
  await page.waitForSelector(".newtile");
  assert.equal(await page.textContent(".mini-text"), "FiiO R7Cloud CoverThe The · Ensoulment");
  await page.click("#mini .pause");
  await page.waitForSelector("#mini .play");
  assert.deepEqual(sent.map(([, { do: what }]) => what), ["pause"]);
  assert.equal(await page.locator(".newtile").count(), 9, "Discover stays");

  const ways = /** @type {[string, string][]} */ ([
    ["#tab-new", ".newwall"], [".newtile >> nth=2", ".newone"], ["#settings", "#settings-zones"]]);
  for (const [open, there] of ways) {
    await page.click(open);
    await page.waitForSelector(there);
    await page.click(".mini-open");
    await page.waitForSelector(".np .play");
    assert.equal(await page.getAttribute("#tab-card", "aria-selected"), "true");
    await page.click('[aria-label="Back"]');
    await page.waitForSelector(there);
  }
  assert.equal(await page.getAttribute("#settings", "aria-selected"), "true");
  assert.deepEqual(page.faults, []);
});

test("without a record the bar says so, and a tap looks again", async () => {
  const { page } = await openOn(app, {}, { full: { playing: false, settled: true, reason: "Nothing is playing in the house." } });
  await page.waitForSelector("text=Nothing is playing in the house.");
  assert.equal(await page.isVisible("#refresh"), true);
  await page.click("#tab-new");
  await page.waitForSelector("#mini >> text=Tap to look again");
  app.set({ full: { choose: true, settled: true, rooms: [] } });
  await page.click(".mini-open");
  await page.waitForSelector(".rooms");
  await page.click("#tab-new");
  await page.waitForSelector("#mini >> text=Several rooms are playing");
});

test("somebody who leaves before the answer still learns what is on", async () => {
  const { page } = await openOn(app, {}, { full: nextUp, lan: 700 });
  await page.click("#tab-new");
  await page.waitForSelector("#mini >> text=Looking for what’s playing");
  await page.waitForSelector("#mini >> text=The The · Dusk");
  assert.equal(await page.getAttribute("#tab-new", "aria-selected"), "true");
});
