// @ts-check
/* The library in an order and a focus of somebody's own, and the bookmarks that keep both. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, pause, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const GENRES = { genres: [{ key: "alt", title: "Alt. & Indie", styles: ["Shoegaze", "Emo"] },
  { key: "jazz", title: "Jazz", styles: ["Bebop"] }, { key: "metal", title: "Metal", styles: ["Doom Metal"] }],
decades: [1980, 1990, 2000] };
const COUNTS = { alt: 4, "alt:Shoegaze": 3, jazz: 1, 1990: 5 };

/** @param {string} id @param {string} name @param {string} artist @param {string} released */
const album = (id, name, artist, released) =>
  ({ uri: "spotify:album:" + id, album: name, artist, released, isPlaylist: false, saved: true });
const GOO = album("goo", "Goo", "Sonic Youth", "1990-06-26");
const THIRD = album("third", "Third", "Portishead", "2008-04-28");

/**
 * The page over a library that answers with `view` for the albums and `counts` for the genres.
 * @param {{ view?: (asked: URLSearchParams) => any, counts?: (asked: URLSearchParams) => any }} [at] @param {any} [options]
 */
async function open({ view, counts } = {}, options = {}) {
  const page = await app.open({ full: onPhone, async answer(_, u) {
    const asked = u.searchParams;
    if (u.pathname === "/api/spotify") return { json: { connected: true, onDevice: true, library: true } };
    if (u.pathname === "/api/genres") return { json: GENRES };
    if (u.pathname === "/api/spotify/library/genres") {
      return { json: { note: "", more: false, have: 1, ...await counts?.(asked) || { counts: COUNTS } } };
    }
    if (u.pathname !== "/api/spotify/library") return undefined;
    const own = await view?.(asked);
    const items = own?.items || [GOO, THIRD];
    return { json: { matches: items.length, note: "", more: false, have: 1, ...own,
      items: items.slice(Number(asked.get("at"))) } };
  } }, options);
  await page.waitForSelector("#stage > img");
  await page.click("#tab-library");
  await page.waitForSelector(".newtile");
  app.asked.length = 0;
  return page;
}

/** @typedef {Awaited<ReturnType<typeof open>>} Page */

/** @param {Page} page */
const names = (page) => page.$$eval(".newtile:not(.hidden) .newtile-name", (/** @type {HTMLElement[]} */ all) => all.map((one) => one.textContent));
/** What the library was asked for, apart from which shelf. */
const readings = () => app.asked.filter((line) => line.includes("/api/spotify/library?"))
  .map((line) => line.split("?")[1].replace("shelf=albums&", "").replace(/&?many=60/, ""));
/** @param {Page} page */
const pills = (page) => page.$$eval(".library-bars .focusbar:last-child .focus-pill:not(.again)",
  (/** @type {HTMLElement[]} */ all) => all.map((one) => one.textContent + (one.classList.contains("on") ? " (on)" : "")));

/** @param {Page} page @param {string} order */
async function sort(page, order) {
  await page.click("#library-sort");
  await page.click(`[data-order=${order}]`);
  await page.waitForSelector(".newtile");
}

/** @param {Page} page @param {string} genre @param {string} [style] */
const chip = (page, genre, style) =>
  page.locator(`.focus-chip[data-genre=${genre}]` + (style ? `[data-style="${style}"]` : ":not([data-style])"));

/** @param {Page} page */
async function openFocus(page) {
  await page.click("#library-focus");
  await page.waitForSelector(".focus-chip[data-count]");
}

test("an order is chosen, turned round by a second tap, and kept", async () => {
  const page = await open();
  assert.deepEqual(await pills(page), ["Focus", "Recently added ↓", ""]);
  await sort(page, "by");
  assert.deepEqual(await pills(page), ["Focus", "Artist ↑ (on)", ""]);
  await page.click("#library-sort");
  assert.equal(await page.getAttribute('[data-order="by"]', "aria-pressed"), "true");
  await page.waitForSelector("text=A to Z. Tap again to turn it round.");
  await page.click("#set-back");
  await page.waitForSelector(".newtile");
  await sort(page, "by");
  await sort(page, "released");
  await sort(page, "added");
  assert.deepEqual(readings(), ["sort=by&way=up", "sort=by&way=up", "sort=by&way=down", "sort=released&way=down", ""]);
  await sort(page, "name");
  await page.reload();
  await page.waitForSelector(".home");
  await page.click("#tab-library");
  await page.waitForSelector(".newtile");
  assert.equal((await pills(page))[1], "Album ↑ (on)");
});

test("every tap on Random is another shuffle", async () => {
  const page = await open();
  await sort(page, "random");
  await sort(page, "random");
  const seeds = readings().map((line) => new URLSearchParams(line).get("seed"));
  assert.equal(seeds.length, 2);
  assert.notEqual(seeds[0], seeds[1]);
  assert.equal((await pills(page))[1], "Random (on)");
});

test("by release date each sleeve has its year, and a record without one has none", async () => {
  const page = await open({ view: () => ({ items: [THIRD, album("x", "Untitled", "Nobody", "")] }) });
  const last = () => page.$$eval(".newtile-why", (/** @type {HTMLElement[]} */ all) => all.map((one) => one.textContent));
  assert.deepEqual(await last(), ["", ""]);
  await sort(page, "released");
  assert.deepEqual(await last(), ["2008", ""]);
});

test("a year that is found out while somebody looks is written on its sleeve", async () => {
  const page = await open({ view: async (asked) => {
    if (!asked.has("have")) return { items: [album("x", "Untitled", "Nobody", "")], more: asked.has("sort") };
    await pause(200);
    return { items: [album("x", "Untitled", "Nobody", "1987-05-01")] };
  } });
  await sort(page, "released");
  await page.waitForSelector(".newtile >> text=1987");
});

test("the focus says how many albums there are of each, and asks for what was chosen", async () => {
  const page = await open({ view: (asked) => asked.has("with") ? { items: [GOO], note: "1 of 7 albums." } : {} });
  await openFocus(page);
  assert.equal(await page.textContent(".foot .on span"), "Library");
  assert.equal(await chip(page, "alt").getAttribute("aria-label"), "Alt. & Indie, not chosen, 4 saved");
  assert.equal(await chip(page, "metal").getAttribute("data-count"), "0");
  await page.click('[data-open="alt"]');
  assert.equal(await chip(page, "alt", "Shoegaze").isVisible(), true);
  assert.equal(await chip(page, "alt", "Emo").isVisible(), false, "nobody needs a style they have nothing of");
  assert.equal(await page.textContent('[data-end="from"] option:nth-child(3)'), "1990s (5)");
  await chip(page, "alt").click();
  await chip(page, "metal").click();
  await chip(page, "metal").click();
  await page.selectOption('[data-end="from"]', "1980");
  await page.click('[data-saved="90"]');
  await page.click("#focus-show");
  await page.waitForSelector("text=1 of 7 albums");
  assert.deepEqual(readings(), ["with=alt&without=metal&from=1980&saved=90"]);
  assert.deepEqual(await names(page), ["Goo"]);
  assert.equal((await pills(page))[0], "Focus · 4 (on)");
  await openFocus(page);
  assert.equal(await page.getAttribute('[data-saved="90"]', "aria-pressed"), "true");
  await page.click('[data-saved="90"]');
  assert.equal(await page.getAttribute('[data-saved="90"]', "aria-pressed"), "false");
  await page.click("#focus-clear");
  await page.click("#focus-show");
  await page.waitForSelector(".newtile >> nth=1");
  assert.deepEqual(await pills(page), ["Focus", "Recently added ↓", ""]);
});

test("the library's focus is its own, and Discover's stays as it was", async () => {
  const page = await open();
  await openFocus(page);
  await chip(page, "jazz").click();
  await page.click("#tab-new");
  await page.waitForSelector("#focus-open");
  assert.equal(await page.textContent("#focus-open"), "Focus");
});

test("while albums are being looked up it says so, and shows more as they are found", async () => {
  /** @type {(value?: unknown) => void} */
  let found = () => {};
  const more = new Promise((resolve) => { found = resolve; });
  const page = await open({
    counts: async (asked) => {
      if (!asked.has("have")) return { counts: { alt: 1 }, note: "40 to go.", more: true, have: 7 };
      assert.equal(asked.get("have"), "7");
      await more;
      return { counts: { alt: 2 } };
    },
    view: async (asked) => {
      if (!asked.has("with")) return {};
      if (!asked.has("have")) return { items: [GOO], note: "40 to go.", more: true, have: 8 };
      await pause(300);
      return { items: [THIRD, GOO], note: "2 of 80 albums." };
    }
  });
  await page.click("#library-focus");
  await page.waitForSelector("text=40 to go. You can choose already.");
  await chip(page, "alt").click();
  found();
  await page.waitForSelector('.focus-chip[data-genre="alt"][data-count="2"]');
  assert.equal(await page.textContent("#focus-left"), "");
  assert.match(await chip(page, "alt").getAttribute("aria-label") || "", /wanted/, "what was chosen stays chosen");
  await page.click("#focus-show");
  await page.waitForSelector("text=40 to go.");
  await page.waitForSelector(".newtile >> nth=1");
  assert.deepEqual(await names(page), ["Third", "Goo"], "in the order they were given");
  assert.equal(await page.textContent(".newwall-note"), "2 of 80 albums.");
  assert.deepEqual(readings(), ["with=alt", "with=alt&have=8"]);
});

test("it says when a focus is empty, with what the server has to say", async () => {
  const page = await open({ view: (asked) => asked.has("with") ? { items: [], note: "0 of 9 albums." } : {} });
  await openFocus(page);
  await chip(page, "jazz").click();
  await page.click("#focus-show");
  await page.waitForSelector("text=None of your albums are in this focus.");
  assert.equal(await page.textContent(".newwall-note"), "0 of 9 albums.");
});

test("a bookmark keeps the focus and the order, and one tap goes there and back", async () => {
  const page = await open();
  await page.click("#library-marks");
  await page.waitForSelector("text=Choose a focus and an order");
  assert.equal(await page.locator("#mark-save").count(), 0, "there is nothing to keep yet");
  await page.click("#set-back");
  await sort(page, "released");
  await openFocus(page);
  await chip(page, "jazz").click();
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  await page.click("#library-marks");
  assert.equal(await page.inputValue("#mark-save input"), "Release date ↓ · Jazz");
  await page.fill("#mark-save input", "Late <night>");
  await page.click(".set-keep");
  await page.waitForSelector(".mark");
  assert.equal(await page.textContent(".mark"), "Late <night>Release date ↓ · Jazz");
  assert.equal(await page.locator("#mark-save").count(), 0, "this one is kept already");
  await page.click("#set-back");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await pills(page), ["Focus · 1 (on)", "Release date ↓ (on)", "", "Late <night> (on)"]);
  await page.click("text=Late <night>");
  await page.waitForFunction(() => document.querySelector("#library-focus")?.textContent === "Focus");
  assert.deepEqual(await pills(page), ["Focus", "Recently added ↓", "", "Late <night>"]);
  await page.click("#library-marks");
  await page.click(".mark");
  await page.waitForSelector(".newtile");
  assert.equal((await pills(page))[3], "Late <night> (on)");
  await page.click("#library-marks");
  await page.click(".set-list-del");
  assert.equal(await page.locator(".mark").count(), 0);
  await page.click("#set-back");
  await page.waitForSelector(".newtile");
  assert.equal((await pills(page)).length, 3);
});

test("playlists have their own orders, and neither a focus nor bookmarks", async () => {
  const page = await open();
  await sort(page, "name");
  await page.click("text=Playlists");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await pills(page), ["As in Spotify ↓"]);
  await sort(page, "songs");
  assert.deepEqual(await pills(page), ["Number of songs ↓ (on)"]);
  await page.click("text=Albums");
  await page.waitForSelector("#library-focus");
  assert.equal((await pills(page))[1], "Album ↑ (on)");
});

test("what was typed stays when the order is changed, and is gone on the other shelf", async () => {
  const page = await open();
  await page.fill(".library-search", "goo");
  await sort(page, "name");
  await pause(200);
  assert.equal(await page.inputValue(".library-search"), "goo");
  assert.equal(readings().pop(), "sort=name&way=up&find=goo");
  await page.click("text=Playlists");
  assert.equal(await page.inputValue(".library-search"), "");
});

test("a focus that cannot be opened goes back to the albums and says why", async () => {
  const page = await open();
  await page.route("**/api/spotify/library/genres", (/** @type {any} */ route) =>
    route.fulfill({ status: 400, json: { error: "Spotify did not answer." } }));
  await page.click("#library-focus");
  await page.waitForSelector("text=Spotify did not answer.");
  assert.deepEqual(await names(page), ["Goo", "Third"]);
});

test("both rows stay in reach, and the last sleeve is clear of the phone's own buttons", async () => {
  const many = Array.from({ length: 90 }, (_, n) => album("n" + n, "Album " + n, "Act", "1990"));
  const page = await open({ view: () => ({ items: many }) }, { viewport: { width: 390, height: 780 } });
  const at = await page.evaluate(() => {
    const stage = /** @type {HTMLElement} */ (document.querySelector("#stage"));
    // What env(safe-area-inset-bottom) is on a phone with three buttons.
    stage.style.paddingBottom = "48px";
    stage.scrollTop = stage.scrollHeight;
    const last = /** @type {HTMLElement} */ (document.querySelector(".newtile:last-child"));
    return { last: last.getBoundingClientRect().bottom, buttons: stage.getBoundingClientRect().bottom - 48,
      bars: /** @type {HTMLElement} */ (document.querySelector("#library-sort")).getBoundingClientRect().top };
  });
  assert.ok(at.last <= at.buttons, "the last one can be scrolled clear of them");
  assert.ok(at.bars > 0, "and the bars are still there");
});
