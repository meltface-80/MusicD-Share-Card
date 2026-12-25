// @ts-check
/* Search: the library first, and below it whatever else Spotify has. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, held, pause, start } from "./support.js";
import { ACCOUNT, controls } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** @param {string} id @param {string} name @param {any} [more] */
const album = (id, name, more) => ({ uri: "spotify:album:" + id, album: name, artist: "Sonic Youth", released: "1990-06-26",
  isPlaylist: false, saved: true, art: "/api/art?u=x", ...more });
const MINE = Array.from({ length: 14 }, (_, n) => album("m" + n, "Mine " + n));
const LIST = { uri: "spotify:playlist:p1", album: "Sonic <boom>", artist: "Ada", released: "48 songs", isPlaylist: true, saved: true };
/** What Spotify has, without a year where nobody knows it. */
const THEIRS = Array.from({ length: 95 }, (_, n) => album("t" + n, "Theirs " + n, { saved: false, kind: "" }));

/** @param {any[]} items @param {any} [more] */
const shelf = (items, more) => ({ json: { items, matches: items.length, total: 500, note: "", more: false, have: 1, ...more } });
/** Ten from the place that is asked for on. @param {any[]} all @param {URL} u */
const ten = (all, u) => {
  const at = Number(u.searchParams.get("at"));
  return { json: { items: all.slice(at, at + 10), next: at + 10 < all.length ? at + 10 : null } };
};

/**
 * The page with Search open. `at.albums`, `at.playlists` and `at.search` answer for its three parts, and can be changed later.
 * @param {any} [at] @param {any} [options]
 */
async function open(at = {}, options = {}) {
  const is = {
    albums: (/** @type {URL} */ u) => shelf(MINE.slice(0, Number(u.searchParams.get("many"))), { matches: MINE.length }),
    playlists: () => shelf([LIST]),
    search: (/** @type {URL} */ u) => ten(THEIRS, u), ...at
  };
  const page = await app.open({ full: onPhone, extras: {
    preferred: [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }]
  }, async answer(_, u) {
    if (u.pathname === "/api/spotify") return { json: ACCOUNT };
    if (u.pathname === "/api/spotify/player") return { json: controls(true) };
    if (u.pathname === "/api/spotify/save") return { json: { saved: true, uri: "spotify:album:t1" } };
    if (u.pathname === "/api/spotify/search") return is.search(u);
    if (u.pathname !== "/api/spotify/library") return undefined;
    return u.searchParams.get("shelf") === "albums" ? is.albums(u) : is.playlists(u);
  } }, options);
  await page.waitForSelector("#tab-search:not(.hidden)");
  await page.click("#tab-search");
  return { page, is };
}

/** @typedef {Awaited<ReturnType<typeof open>>["page"]} Page */

const FIELD = ".search-field input";
const asked = (/** @type {string} */ what) => app.asked.filter((line) => line.includes("/api/spotify/" + what))
  .map((line) => line.split("?")[1]);
/** The parts that are there: their headings, and how many sleeves are in each. @param {Page} page */
const parts = (page) => page.$$eval(".found:not(.hidden)", (/** @type {HTMLElement[]} */ all) =>
  all.map((one) => [one.querySelector("h3")?.textContent, one.querySelectorAll(".newtile").length]));
/** @param {Page} page @param {number} many */
const theirs = (page, many) => page.waitForFunction((/** @type {number} */ is) =>
  document.querySelectorAll(".found:nth-of-type(3) .newtile").length === is, many);
/** @param {Page} page */
const down = (page) => page.evaluate(() => {
  const stage = /** @type {HTMLElement} */ (document.querySelector("#stage"));
  stage.scrollTop = stage.scrollHeight;
});

/** @param {Page} page @param {string} words */
async function look(page, words) {
  await page.fill(FIELD, words);
  await page.waitForSelector(".found:nth-of-type(3) .newtile");
  await page.waitForFunction(() => !document.querySelector(".found.old"));
}

test("the magnifying glass opens an empty field to type in, and nothing is asked for yet", async () => {
  const { page } = await open();
  assert.equal(await page.getAttribute("#tab-search", "aria-selected"), "true");
  assert.equal(await page.evaluate(() => document.activeElement?.matches(".search-field input")), true, "the keyboard comes up");
  assert.equal(await page.isVisible(".search-hint"), true);
  assert.deepEqual(await parts(page), []);
  assert.deepEqual([...asked("search"), ...asked("library")], []);
});

test("what is saved comes first, then the playlists, and then the rest of Spotify", async () => {
  const some = [album("t0", "Washing Machine", { saved: false, kind: "" }), album("t1", "Goo", { kind: "" }),
    album("t2", "Superstar", { released: "1994-09-06", saved: false, kind: "Single" }), album("t3", "Unknown", { released: "", kind: "EP" })];
  const { page } = await open({ search: (/** @type {URL} */ u) => ten(some, u) });
  await look(page, "sonic");
  assert.deepEqual(await parts(page), [["In your library", 12], ["Your playlists", 1], ["On Spotify", 4]]);
  assert.deepEqual(await page.locator(".found:nth-of-type(3) .newtile-why").allTextContents(),
    ["1990", "1990 · Saved", "1994 · Single", "EP · Saved"]);
  assert.equal(await page.isVisible(".search-hint"), false);
  await page.click("text=Show all 14");
  await page.waitForSelector("text=Mine 13");
  assert.equal(await page.locator(".found-more").count(), 0);
  assert.deepEqual(asked("search"), ["find=sonic&at=0"]);
});

test("a word is asked for once it is typed, not letter by letter", async () => {
  const { page } = await open();
  await page.type(FIELD, "Rosalía", { delay: 30 });
  await theirs(page, 10);
  await page.press(FIELD, "Enter");
  assert.equal(await page.evaluate(() => document.activeElement === document.body), true, "the keyboard is out of the way");
  assert.deepEqual([...new Set(asked("search").map((line) => line.split("&")[0]))], ["find=Rosal%C3%ADa"]);
  assert.deepEqual(asked("library").map((line) => line.replace("shelf=", "")),
    ["albums&find=Rosal%C3%ADa&many=12", "playlists&find=Rosal%C3%ADa&many=12"]);
  await page.type(FIELD, " ");
  await pause(600);
  assert.equal(asked("library").length, 2, "a space is no other word");
});

test("ten more of Spotify's come as somebody nears the end, and no others", async () => {
  const none = () => shelf([]);
  const { page } = await open({ albums: none, playlists: none });
  await look(page, "sonic");
  await pause(300);
  const first = asked("search").length;
  assert.ok(first < 4, `${first} were asked for before anybody scrolled`);
  for (let drawn = 0; drawn < THEIRS.length;) {
    await down(page);
    await page.waitForFunction((/** @type {number} */ n) => document.querySelectorAll(".newtile").length > n, drawn);
    drawn = await page.locator(".newtile").count();
  }
  await down(page);
  await pause(100);
  assert.deepEqual(asked("search"), Array.from({ length: 10 }, (_, n) => `find=sonic&at=${n * 10}`));
  assert.deepEqual(await page.locator(".newtile-name").allTextContents(), THEIRS.map((one) => one.album));
});

test("where every ten is saved already, Spotify is not asked for all of them at once", async () => {
  const { page } = await open({ search: (/** @type {URL} */ u) => ({ json: { items: [], next: Number(u.searchParams.get("at")) + 10 } }),
    albums: () => shelf(MINE.slice(0, 1)) });
  await page.fill(FIELD, "sonic");
  await page.waitForSelector(".newtile");
  await pause(900);
  assert.equal(asked("search").length, 4);
});

test("a record leads back to what was found, as far down as it was", async () => {
  const { page, is } = await open();
  await look(page, "sonic");
  await down(page);
  await theirs(page, 20);
  await down(page);
  await pause(100);
  const top = await page.$eval("#stage", (/** @type {HTMLElement} */ e) => e.scrollTop);
  // A click would scroll to it first.
  await page.locator(".newtile", { hasText: /^Theirs 1Sonic/ }).dispatchEvent("click");
  await page.waitForSelector("text=Save to Spotify");
  assert.equal(await page.textContent(".foot .on span"), "Search");
  is.search = (/** @type {URL} */ u) => ten(THEIRS.map((one, n) => ({ ...one, saved: n === 1 })), u);
  const drawn = await page.evaluateHandle(() => {
    /** @type {number[]} */
    const seen = [];
    new MutationObserver(() => seen.push(document.querySelectorAll(".found:nth-of-type(3) .newtile").length))
      .observe(/** @type {Element} */ (document.querySelector("#stage")), { childList: true, subtree: true });
    return seen;
  });
  await page.click("text=Back to Search");
  await page.waitForSelector(".found:nth-of-type(3) >> text=1990 · Saved");
  assert.equal(await page.inputValue(FIELD), "sonic");
  assert.deepEqual((await drawn.jsonValue()).filter((/** @type {number} */ n) => n < 20), [], "those that were scrolled to stay");
  assert.ok(Math.abs(await page.$eval("#stage", (/** @type {HTMLElement} */ e) => e.scrollTop) - top) < 2);

  await page.click(".newtile >> text=Theirs 2");
  await page.waitForSelector("text=Back to Search");
  await page.click("#tab-search");
  assert.equal(await page.inputValue(FIELD), "sonic", "the magnifying glass goes back there too");
  await page.click("#tab-home");
  await page.click("#tab-search");
  assert.equal(await page.inputValue(FIELD), "", "and starts anew from anywhere else");
});

test("a playlist opens from there and leads back there", async () => {
  const { page } = await open();
  await look(page, "sonic");
  await page.click("text=Sonic <boom>");
  await page.waitForSelector("text=Open in Spotify");
  assert.equal(await page.textContent(".foot .on span"), "Search");
  await page.click("text=Back to Search");
  assert.equal(await page.inputValue(FIELD), "sonic");
});

test("the cross clears what was typed, and then closes Search", async () => {
  const { page } = await open();
  await page.click("#tab-library");
  await page.waitForSelector(".wall-bar");
  await page.click("#tab-search");
  await look(page, "sonic");
  await page.click(".search-clear");
  assert.equal(await page.inputValue(FIELD), "");
  assert.deepEqual(await parts(page), []);
  assert.equal(await page.isVisible(".search-hint"), true);
  assert.equal(await page.evaluate(() => document.activeElement?.matches(".search-field input")), true);
  await page.click(".search-clear");
  await page.waitForSelector(".wall-bar");
  assert.equal(await page.textContent(".foot .on span"), "Library");
});

test("what was found for other words is dimmed until there is something for these", async () => {
  const { page, is } = await open();
  await look(page, "sonic");
  const slow = held();
  is.search = async () => { await slow.until; return { json: { items: [album("d", "Dirty", { kind: "" })], next: null } }; };
  is.albums = () => shelf([]);
  await page.fill(FIELD, "dirty");
  await page.waitForFunction(() => document.querySelectorAll(".found.old").length === 1);
  assert.deepEqual(await parts(page), [["Your playlists", 1], ["On Spotify", 10]]);
  slow.letGo();
  await theirs(page, 1);
  assert.equal(await page.locator(".found.old").count(), 0);
});

test("an answer for words that have changed since is let go", async () => {
  const { page, is } = await open();
  const slow = held();
  is.search = async (/** @type {URL} */ u) => {
    if (u.searchParams.get("find") === "sonic") await slow.until;
    return ten(u.searchParams.get("find") === "sonic" ? THEIRS : [album("d", "Dirty")], u);
  };
  await page.fill(FIELD, "sonic");
  await page.waitForSelector("text=Asking Spotify…");
  while (!asked("search").length) await pause(10);
  await page.fill(FIELD, "dirty");
  await theirs(page, 1);
  slow.letGo();
  await pause(100);
  assert.deepEqual(await page.locator(".found:nth-of-type(3) .newtile-name").allTextContents(), ["Dirty"]);
  assert.equal(await page.textContent("#err"), "", "a question that was let go is no fault");
});

test("a part that has no answer says why, and the others are there", async () => {
  const refused = () => ({ status: 400, json: { error: "Spotify has been asked too often." } });
  const { page, is } = await open({ search: refused });
  await page.fill(FIELD, "sonic");
  await page.waitForSelector(".found:nth-of-type(3) >> text=Spotify has been asked too often.");
  assert.deepEqual(await parts(page), [["In your library", 12], ["Your playlists", 1], ["On Spotify", 0]]);
  is.search = (/** @type {URL} */ u) => u.searchParams.get("at") === "0" ? ten(THEIRS, u) : refused();
  is.albums = () => ({ status: 400, json: { error: "Your library is not there." } });
  await look(page, "youth");
  await page.waitForSelector(".found:nth-of-type(1) >> text=Your library is not there.");
  is.albums = () => shelf(MINE.slice(0, 1));
  await look(page, "sonic youth");
  await down(page);
  await page.waitForSelector("text=Spotify has been asked too often.");
  assert.deepEqual((await parts(page))[2], ["On Spotify", 10], "those that were found stay");
});

test("without a word from Spotify about the library, the rest of it is searched all the same", async () => {
  const { page } = await open({ albums: () => ({ json: { signIn: true } }), playlists: () => ({ json: { signIn: true } }),
    search: (/** @type {URL} */ u) => ten(THEIRS.slice(0, 10), u) });
  await look(page, "sonic");
  await page.waitForSelector(".found:nth-of-type(1) >> text=Sign in to Spotify");
  assert.deepEqual(await parts(page), [["In your library", 0], ["On Spotify", 10]]);
});

test("nothing found is said once everybody has answered, and a library that is still read may have it yet", async () => {
  const slow = held();
  const { page } = await open({ playlists: () => shelf([]), search: () => ({ json: { items: [], next: null } }),
    async albums(/** @type {URL} */ u) {
      if (!u.searchParams.has("have")) return shelf([], { more: true, note: "Reading your library: 50 of 500 albums." });
      await slow.until;
      return shelf([]);
    } });
  await page.fill(FIELD, "zzz");
  await page.waitForSelector("text=Reading your library: 50 of 500 albums.");
  await pause(700);
  assert.equal(await page.isVisible("text=Nothing is called that."), false);
  slow.letGo();
  await page.waitForSelector("text=Nothing is called that.");
  assert.deepEqual(await parts(page), []);
  await page.fill(FIELD, "");
  assert.equal(await page.isVisible("text=Nothing is called that."), false);
});

test("nothing found is not said before Spotify was asked too", async () => {
  const { page } = await open({ albums: () => shelf([]), playlists: () => shelf([]), search: () => ({ json: { items: [], next: null } }) });
  const said = await page.evaluateHandle(() => {
    /** @type {boolean[]} whether Spotify's part had been there by then */
    const seen = [];
    let wasAsked = false;
    new MutationObserver(() => {
      wasAsked ||= !!document.querySelector(".found:not(.hidden)")?.textContent?.includes("Asking Spotify…");
      if (document.querySelector(".newwall > .placeholder:not(.hidden)")) seen.push(wasAsked);
    }).observe(/** @type {Element} */ (document.querySelector("#stage")), { attributes: true, childList: true, subtree: true });
    return seen;
  });
  await page.fill(FIELD, "zzz");
  await page.waitForSelector("text=Nothing is called that.");
  assert.equal((await said.jsonValue())[0], true);
});

for (const isLaidOver of [false, true]) {
  test(`with the keyboard ${isLaidOver ? "over" : "under"} the page, all that was found can be scrolled to`, async () => {
    const { page } = await open({ search: (/** @type {URL} */ u) => ten(THEIRS.slice(0, 9), u) });
    await look(page, "sonic");
    assert.equal(await page.isVisible(".foot"), true);
    if (isLaidOver) {
      await page.evaluate(() => {
        const view = /** @type {VisualViewport} */ (window.visualViewport);
        Object.defineProperty(view, "height", { value: 420 });
        view.dispatchEvent(new Event("resize"));
      });
    } else await page.setViewportSize({ width: 390, height: 420 });
    await page.waitForFunction(() => document.body.classList.contains("typing"));
    assert.deepEqual([await page.isVisible(".foot"), await page.isVisible("#mini")], [false, false]);
    await down(page);
    const last = await page.locator(".newtile").last().boundingBox();
    assert.ok(last.y + last.height <= 420, "the last one is behind the keyboard");
    await page.press(FIELD, "Enter");
    await page.waitForSelector(".foot");
    assert.equal(await page.evaluate(() => document.body.style.height), "");
  });
}
