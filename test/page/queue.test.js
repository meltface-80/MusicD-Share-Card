// @ts-check
/* Going to a song of the queue, taking songs out of it, and putting them in another order. */
import assert from "node:assert/strict";
import { after, afterEach, before, test } from "node:test";
import { held, pause, start } from "./support.js";
import { coming, controls, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());
afterEach(() => app.leave());

/** @param {string} names @param {any} [more] */
const queue = (names, more) => ({ next: names.split(" ").filter(Boolean).map((name) => ({ ...coming(name), can: true })),
  waiting: [], note: "", ...more });
const DONE = ".queue-bar .primary";
const LONG = Array.from({ length: 20 }, (_, n) => "Song" + n).join(" ");
/** @param {string} names */
const uris = (names) => names.split(" ").map((name) => "spotify:track:" + name);

/** @param {any} page */
const titles = async (page) => (await page.locator(".queue-row:not(.on) b").allTextContents()).join(" ");
const asked = () => app.asked.filter((line) => line === "GET /api/spotify/queue").length;

/** The queue, once its songs are there. @param {any} at @param {any} [options] */
async function openQueue(at, options) {
  const opened = await openOn(app, at, {}, options);
  await opened.page.waitForSelector(".np .pause");
  await opened.page.click(".np-tab >> text=Queue");
  await opened.page.waitForSelector(".queue-row:not(.on)");
  return opened;
}

/** @param {any} at @param {any} [options] */
async function openChange(at, options) {
  const opened = await openQueue(at, options);
  await opened.page.click(".queue-edit");
  await opened.page.waitForSelector(".grip");
  return opened;
}

/** Drags a song by its handle, by so many rows. @param {any} page @param {string} title @param {number} rows @param {boolean} [stays] @param {number} [steps] */
async function drag(page, title, rows, stays, steps = 8) {
  const at = await page.locator(`[aria-label="Move ${title}"]`).boundingBox();
  const [x, y] = [at.x + at.width / 2, at.y + at.height / 2];
  await page.mouse.move(x, y);
  await page.mouse.down();
  for (let step = 1; step <= steps; step++) await page.mouse.move(x, y + rows * 65 * step / steps);
  if (!stays) await page.mouse.up();
}

test("a tap goes to that song, and the queue is asked for once it is on", async () => {
  const { page, sent, said } = await openQueue({ queue: queue("One Two Three"), press: async () => {
    await pause(200);
    said.queue = queue("Three");
    return controls(true, { track: "Two", atMs: 0 });
  } });
  await page.click(".queue-row >> text=Two");
  await page.waitForFunction(() => document.querySelector(".queue-row.on b")?.textContent === "Two");
  await page.waitForFunction(() => document.querySelectorAll(".queue-row").length === 2);
  assert.equal(await titles(page), "Three");
  assert.deepEqual(sent, [["go-to", { was: uris("One Two Three"), at: 1, album: "Ensoulment", artist: "The The" }]]);
  assert.equal(asked(), 2);

  said.press = { status: 400, json: { error: "The music has moved on. This is how it is now." } };
  said.queue = queue("Four Five");
  await page.click(".queue-row >> text=Three");
  await page.waitForSelector(".queue-row >> text=Five");
  assert.match(await page.textContent("#err"), /moved on/);
  await page.click(".queue-row >> text=Five");
  assert.equal(sent.length, 3, "and it can be tapped again");
  assert.deepEqual(page.faults, []);
});

test("songs are taken out and moved, and Spotify hears of it once", async () => {
  const { page, sent } = await openChange({ queue: queue("One Two Three Four"),
    press: { json: queue("Four One Three", { note: "As it is now." }) } });
  await page.waitForSelector("text=The sound stops for a moment when you press Done.");
  await page.click('[aria-label="Take out Two"]');
  assert.equal(await page.evaluate(() => document.activeElement?.getAttribute("aria-label")), "Take out Three");
  await page.focus('[aria-label="Move Four"]');
  for (let n = 0; n < 5; n++) await page.keyboard.press("ArrowUp");
  assert.equal(await titles(page), "Four One Three");
  assert.equal(await page.evaluate(() => document.activeElement?.getAttribute("aria-label")), "Move Four", "it stays in hand");
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("ArrowUp");
  assert.deepEqual(sent, []);
  await page.click(DONE);
  await page.waitForSelector("text=As it is now.");
  assert.deepEqual(sent, [["queue", { was: uris("One Two Three Four"), order: [3, 0, 2] }]]);
  assert.equal(await titles(page), "Four One Three");
  assert.equal(await page.locator(".grip").count(), 0);
  await pause(200);
  assert.equal(asked(), 1, "the answer said how it is");
  assert.equal(app.asked.filter((line) => line.includes("spotify/player?")).length, 2, "shuffle may have gone off");
  assert.deepEqual(page.faults, []);
});

test("a song goes with the finger, past the middle of the next one", async () => {
  const { page } = await openChange({ queue: queue("One Two Three Four Five") });
  await drag(page, "One", 0.4);
  assert.equal(await titles(page), "One Two Three Four Five");
  await drag(page, "One", 2.7);
  assert.equal(await titles(page), "Two Three Four One Five");
  await drag(page, "Five", -9);
  assert.equal(await titles(page), "Five Two Three Four One", "no further than the first place");
  await drag(page, "Five", 3, false, 1);
  assert.equal(await titles(page), "Two Three Four Five One", "in one leap");
  await drag(page, "Three", -4, true);
  const top = async (/** @type {string} */ what) => (await page.locator(what).boundingBox()).y;
  assert.equal(Math.round(await top(".queue-row.held")), Math.round(await top(".queue-list")), "it stays within the list");
  await page.mouse.up();
  await drag(page, "Two", 9, true);
  assert.equal(Math.round(await top(".queue-row.held")), Math.round(await top(".queue-row:nth-child(4)") + 65), "at its foot too");
  await page.mouse.up();
  await drag(page, "Two", -3);
  await drag(page, "Two", 1, true);
  const row = await page.locator(".queue-row.held").boundingBox();
  const grip = await page.locator('[aria-label="Move Two"]').boundingBox();
  assert.ok(row && grip.y >= row.y, "it is under the finger");
  assert.equal(await page.$eval(".queue-row.held", (/** @type {HTMLElement} */ e) => Math.abs(new DOMMatrix(e.style.transform).f) < 5), true);
  await page.mouse.up();
  assert.equal(await page.locator(".queue-row.held").count(), 0);
  assert.equal(await page.locator('.queue-row[style*="translate"]').count(), 0, "it lies in its place");
});

test("held at the edge, a song takes the list along", async () => {
  const { page } = await openChange({ queue: queue(LONG) }, { size: { width: 390, height: 664 } });
  const scrolled = () => page.$eval("#stage", (/** @type {Element} */ e) => e.scrollTop);
  const near = await page.$eval('[aria-label="Move Song5"]', (/** @type {Element} */ grip) => {
    const stage = /** @type {Element} */ (document.querySelector("#stage"));
    stage.scrollTop += grip.getBoundingClientRect().top - 62;
    return stage.scrollTop;
  });
  await drag(page, "Song5", 0, true);
  await pause(300);
  assert.equal(await scrolled(), near, "a finger that rests moves nothing");
  await page.mouse.up();
  await page.$eval("#stage", (/** @type {Element} */ stage) => { stage.scrollTop = 0; });
  await drag(page, "Song1", 5.6, true);
  await page.waitForFunction(() => (document.querySelector("#stage")?.scrollTop || 0) > 600);
  await page.waitForFunction(() => document.querySelector(".queue-list")?.lastElementChild?.classList.contains("held"));
  await page.mouse.up();
  const at = await scrolled();
  await pause(200);
  assert.equal(await scrolled(), at, "let go, it stands still");
  const bar = await page.locator(".queue-bar").boundingBox();
  const foot = await page.locator(".foot").boundingBox();
  assert.ok(bar.y + bar.height <= foot.y + 1, "Done is always in reach");
});

test("nothing is sent when nothing was changed, or it was not meant", async () => {
  const { page, sent, said } = await openChange({ queue: queue("One Two") });
  await page.click(DONE);
  assert.equal(await page.locator(".grip").count(), 0);
  await page.click(".queue-edit");
  await page.click('[aria-label="Take out Two"]');
  assert.equal(await page.evaluate(() => document.activeElement?.getAttribute("aria-label")), "Take out One");
  assert.equal(await page.locator("text=Nothing comes after this song.").count(), 0);
  await page.click('[aria-label="Take out One"]');
  await page.waitForSelector("text=Nothing comes after this song.");
  await page.click("text=Cancel");
  assert.equal(await titles(page), "One Two");
  assert.deepEqual(sent, []);
  assert.equal(asked(), 1);

  await page.click(".queue-edit");
  said.first = controls(true, { track: "One" });
  await page.evaluate("import('/js/now/ask.js').then((m) => m.askControls())");
  await page.waitForFunction(() => document.querySelector(".queue-row.on b")?.textContent === "One");
  await pause(100);
  assert.equal(asked(), 1, "nothing changes under the finger");
  said.queue = queue("Two");
  await page.click("text=Cancel");
  await page.waitForFunction(() => document.querySelectorAll(".queue-row").length === 2);
  assert.equal(asked(), 2);
});

test("an answer that was asked for before does not take the change away", async () => {
  let isSlow = false;
  const { page, said } = await openOn(app, { queue: queue("One Two") }, { answer: async (_, u) => {
    if (u.pathname === "/api/spotify/queue" && isSlow) await pause(300);
    return undefined;
  } });
  await page.click(".np-tab >> text=Queue");
  await page.waitForSelector(".queue-edit");
  isSlow = true;
  said.first = controls(true, { track: "One" });
  await page.evaluate("import('/js/now/ask.js').then((m) => m.askControls())");
  await page.click(".queue-edit");
  await page.click('[aria-label="Take out One"]');
  await pause(500);
  assert.equal(asked(), 2);
  assert.equal(await titles(page), "Two");
  assert.equal(await page.locator(".grip").count(), 1);
});

test("a change that is refused is not lost", async () => {
  const { page, sent, said } = await openChange({ queue: queue("One Two"),
    press: { status: 400, json: { error: "Spotify is paused. Press play first." } } });
  await page.click('[aria-label="Take out One"]');
  await page.click(DONE);
  await page.waitForSelector("text=Spotify is paused. Press play first.");
  assert.equal(await titles(page), "Two");
  said.press = { json: queue("Two") };
  await page.click(DONE);
  await page.waitForSelector(".queue-edit");
  assert.equal(sent.length, 2);
  assert.equal(await page.textContent("#err"), "");
});

test("an answer that comes after the screen was left is let go of", async () => {
  const answer = held();
  const { page } = await openChange({ queue: queue("One Two"), press: async () => { await answer.until; return { json: queue("Two") }; } });
  await page.click('[aria-label="Take out One"]');
  await page.click(DONE);
  await page.waitForSelector("text=Changing…");
  await page.click("#tab-new");
  await page.waitForSelector(".newtile");
  app.asked.length = 0;
  answer.letGo();
  await pause(500);
  assert.deepEqual(app.asked.filter((line) => line.includes("player")), []);
  assert.deepEqual(page.faults, []);
});

test("what cannot be changed is told apart, and said why", async () => {
  const mixed = queue("Own One Two Else");
  mixed.next[0].can = mixed.next[3].can = false;
  const { page, said } = await openQueue({ queue: { ...mixed, note: "The music ends with the last one.", waiting: [{ album: "Dusk", artist: "The The" }] } });
  const parts = () => page.$$eval(".queue-part, .queue-row:not(.on) b", (/** @type {HTMLElement[]} */ all) => all.map((e) => e.textContent));
  assert.deepEqual(await parts(), ["Now playing", "Added in Spotify", "Own", "Next", "One", "Two", "Then Spotify goes on with", "Else",
    "After the last song", "Dusk"]);
  await page.click(".queue-edit");
  assert.deepEqual(await parts(), ["Now playing", "Change what comes next", "One", "Two"]);
  assert.equal(await page.textContent(".queue-note"), "The music ends with the last one.");
  await page.click('[aria-label="Take out One"]');
  said.press = { json: { next: [], waiting: [], note: "What was waiting for the last song <b>comes next</b>." } };
  await page.click(DONE);
  await page.waitForSelector("text=What was waiting for the last song <b>comes next</b>.");

  said.queue = { next: [{ ...coming("One"), can: false }], waiting: [], note: "They cannot be changed here." };
  await page.click(".np-tab >> text=Queue");
  await page.waitForSelector("text=They cannot be changed here.");
  assert.deepEqual(await parts(), ["Now playing", "Next", "One"]);
  assert.equal(await page.locator(".queue-edit").count(), 0);
});
