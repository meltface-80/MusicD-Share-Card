// @ts-check
/* Discover narrowed to some genres, and the bookmarks that bring a choice back. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { PICKS, onPhone, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const house = { here: onPhone };

/** @param {any} page */
async function openFocus(page) {
  await page.waitForSelector("#stage > img");
  await page.click("#tab-new");
  await page.click("#focus-open");
  await page.waitForSelector(".genre");
}

/** Every request for new records since the page was opened. */
const looked = () => app.asked.filter((a) => a.includes("/api/new")).map((a) => a.replace(/[?&]have=0$/, ""));

/** @param {any} page the bar, a lit pill in brackets */
const bar = (page) => page.$$eval(".focus-pill:not(.again)", (/** @type {Element[]} */ all) =>
  all.map((p) => p.classList.contains("on") ? `[${p.textContent}]` : p.textContent));

/** Jazz, shoegaze and no metal. @param {any} page */
async function choose(page) {
  await page.click("[data-genre=jazz]");
  await page.click("[data-genre=metal]");
  await page.click("[data-genre=metal]");
  await page.click("[data-open=alt]");
  await page.click("[data-style=Shoegaze]");
}

test("the genres chosen are what Discover asks for", async () => {
  const page = await app.open(house);
  await openFocus(page);
  assert.ok(!(await page.isVisible("[data-style=Shoegaze]")), "styles are folded away");
  assert.equal(await page.textContent(".foot .on span"), "Discover");
  await choose(page);
  assert.equal(await page.getAttribute("[data-genre=metal]", "aria-label"), "Metal, left out");
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  assert.equal(looked().at(-1), "GET /api/new?with=jazz%2Calt%3AShoegaze&without=metal");
  assert.deepEqual(await bar(page), ["[Focus · 3]"]);
  await page.click(".focus-pill.again");
  await page.waitForSelector(".newtile");
  assert.equal(looked().at(-1), "GET /api/new?with=jazz%2Calt%3AShoegaze&without=metal&refresh=1");
});

test("a genre switched off takes its styles, and a style does not take its genre", async () => {
  const page = await app.open(house);
  await openFocus(page);
  await page.click("[data-open=alt]");
  const lit = () => page.$$eval(".focus-chip.on", (/** @type {Element[]} */ all) => all.map((c) => c.textContent));
  await page.click("[data-genre=alt]:not([data-style])");
  assert.deepEqual(await lit(), ["Alt. & Indie", "Emo", "Post-Punk", "Shoegaze"]);
  await page.click("[data-style=Emo]");
  assert.deepEqual(await lit(), ["Alt. & Indie", "Post-Punk", "Shoegaze"]);
  await page.click("[data-genre=alt]:not([data-style])");
  assert.deepEqual(await lit(), []);
  assert.equal(await page.locator(".focus-chip.not").count(), 4);
});

test("a bookmark brings a focus back with one tap, and a second tap clears it", async () => {
  const page = await app.open(house);
  await openFocus(page);
  assert.ok(await page.isDisabled("#focus-mark"), "nothing is chosen yet");
  await choose(page);
  await page.click("#focus-mark");
  assert.equal(await page.inputValue("#focus-name"), "Jazz, Shoegaze, no Metal");
  await page.fill("#focus-name", "Evenings");
  await page.press("#focus-name", "Enter");
  assert.equal(await page.textContent("#focus-mark"), "Bookmarked");
  await page.click("#focus-clear");
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await bar(page), ["Focus", "Evenings"]);
  await page.click("text=Evenings");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await bar(page), ["[Focus · 3]", "[Evenings]"]);
  assert.match(looked().at(-1) || "", /without=metal/);
  await page.click("text=Evenings");
  await page.waitForSelector(".newtile");
  assert.equal(looked().at(-1), "GET /api/new");
  assert.deepEqual(await bar(page), ["Focus", "Evenings"]);
});

test("the focus and the bookmarks are there the next time the app is opened", async () => {
  const page = await app.open(house);
  await openFocus(page);
  await page.click("[data-genre=jazz]");
  await page.click("#focus-mark");
  await page.click("#focus-keep");
  await page.reload();
  await page.click("#tab-new");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await bar(page), ["[Focus · 1]", "[Jazz]"]);
  await page.click("#focus-open");
  await page.click("[data-mark=Jazz]");
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await bar(page), ["[Focus · 1]"], "removing a bookmark leaves the focus alone");
});

test("the decades chosen go with the genres, into Discover and into a bookmark", async () => {
  const page = await app.open(house);
  await openFocus(page);
  const ends = () => page.$$eval("[data-end]", (/** @type {Element[]} */ all) =>
    all.map((e) => /** @type {HTMLSelectElement} */ (e).value));
  assert.deepEqual(await ends(), ["0", "0"], "any year until somebody says");
  await page.click("[data-genre=jazz]");
  await page.selectOption("[data-end=from]", "1980");
  await page.selectOption("[data-end=to]", "2010");
  await page.click("#focus-mark");
  assert.equal(await page.inputValue("#focus-name"), "Jazz, 1980s to 2010s");
  await page.click("#focus-keep");
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  assert.equal(looked().at(-1), "GET /api/new?with=jazz&from=1980&to=2010");
  assert.deepEqual(await bar(page), ["[Focus · 2]", "[Jazz, 1980s to 2010s]"]);
  await page.click(".bookmark");
  await page.click(".bookmark");
  await page.waitForSelector(".newtile");
  await page.click("#focus-open");
  assert.deepEqual(await ends(), ["1980", "2010"], "and the bookmark brings them back");
  await page.selectOption("[data-end=from]", "2020");
  assert.deepEqual(await ends(), ["2020", "2020"]);
  await page.click("#focus-clear");
  assert.deepEqual(await ends(), ["0", "0"]);
});

test("a bookmark from before there were years still works", async () => {
  const page = await app.open(house);
  await page.evaluate(() => localStorage.setItem("sharecard.bookmarks",
    JSON.stringify([{ name: "Me", focus: { with: ["jazz"], without: [] } }])));
  await page.reload();
  await page.click("#tab-new");
  await page.click(".bookmark");
  await page.waitForSelector(".newtile");
  assert.equal(looked().at(-1), "GET /api/new?with=jazz");
  assert.deepEqual(await bar(page), ["[Focus · 1]", "[Me]"]);
});

test("a name somebody typed is only ever text", async () => {
  const page = await app.open(house);
  await openFocus(page);
  await page.click("[data-genre=jazz]");
  await page.click("#focus-mark");
  const name = '"><img src=x onerror=alert(1)>';
  await page.fill("#focus-name", name);
  await page.click("#focus-keep");
  assert.equal(await page.textContent(".set-list-name"), name);
  await page.click("#focus-show");
  await page.waitForSelector(".newtile");
  assert.deepEqual(await bar(page), ["[Focus · 1]", `[${name}]`]);
  assert.equal(await page.locator("img[src=x]").count(), 0);
});

test("nothing for a focus, and no answer about one, are told apart", async () => {
  /** @type {any} */
  let answer = { picks: [] };
  const page = await app.open({ ...house, answer: (_, u) => u.pathname === "/api/new" ? { json: answer } : undefined });
  await openFocus(page);
  await page.click("[data-genre=jazz]");
  await page.click("#focus-show");
  await page.waitForSelector("text=Nothing found for this focus.");
  assert.deepEqual(await bar(page), ["[Focus · 1]"], "the way out is still there");
  answer = { picks: [], notice: "Some of this could not be looked up." };
  await page.click(".focus-pill.again");
  await page.waitForSelector("text=Some of this could not be looked up.");
  assert.ok(!(await page.isVisible("text=Nothing found")));
  answer = { picks: PICKS, notice: "Some of this could not be looked up." };
  await page.click(".focus-pill.again");
  await page.waitForSelector(".newtile");
  assert.ok(await page.isVisible("text=Some of this could not be looked up."));
});
