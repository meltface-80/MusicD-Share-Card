// @ts-check
/* The person's Spotify library: its wall, choosing from it and playing it, and the heart on Now playing. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, held, pause, start } from "./support.js";
import { ACCOUNT, controls, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** @param {string} id @param {string} name @param {string} artist */
const album = (id, name, artist) => ({ uri: "spotify:album:" + id, album: name, artist, released: "1990-06-26",
  isPlaylist: false, saved: true, art: "/api/art?u=x" });
const ALBUMS = [album("goo", "Goo", "Sonic Youth"), album("debut", "Début", "Björk"), album("dirty", "Dirty", "Sonic Youth")];
const PLAYLISTS = [{ uri: "spotify:playlist:p1", album: "Drive <home>", artist: "Ada", released: "48 songs",
  isPlaylist: true, saved: true }];

const HOME = { albums: 3, playlists: 1, note: "", more: false, have: 1, random: ALBUMS[0],
  sleeves: { added: [], playlists: [], random: [] } };

/** What the server answers with, of all these. @param {URL} u @param {any[]} all @param {any} [more] */
function found(u, all, more) {
  const [at, many] = ["at", "many"].map((name) => Number(u.searchParams.get(name)));
  return { items: all.slice(at, at + many), matches: all.length, total: all.length, note: "", more: false, have: 1, ...more };
}

/**
 * The page over a library, keeping what it was told to do.
 * @param {any} [at] `account`, `part` for an answer of the library's own, `on` for a command's
 * @param {any} [options]
 */
async function open(at = {}, options = {}) {
  /** @type {[string, any][]} */
  const sent = [];
  const is = { account: ACCOUNT, ...at };
  const page = await app.open({ full: onPhone, ...at.house, extras: {
    preferred: [{ service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }], ...at.extras
  }, async answer(method, u, body) {
    const what = u.pathname.replace("/api/", "");
    if (method === "POST" && /^(spotify|queue)/.test(what)) {
      sent.push([what, JSON.parse(body || "{}")]);
      return is.on?.(what, JSON.parse(body || "{}")) || { json: { said: "Playing on Kitchen", changed: true, card: null, saved: true } };
    }
    if (what === "spotify") return { json: is.account };
    if (what === "spotify/home") return { json: HOME };
    if (what !== "spotify/library") return undefined;
    const own = await is.part?.(u);
    if (own) return own;
    return { json: found(u, u.searchParams.get("shelf") === "playlists" ? PLAYLISTS : ALBUMS) };
  } }, options);
  await page.waitForSelector("#stage > img");
  return { page, sent, is };
}

/** @param {any} page */
const names = (page) => page.$$eval(".newtile:not(.hidden) .newtile-name",
  (/** @type {HTMLElement[]} */ all) => all.map((one) => one.textContent));

/** @param {any} page */
const openTab = async (page) => {
  await page.click("#tab-library");
  await page.waitForSelector(".newtile");
};
/** The playlists are behind their tile on Home. @param {any} page */
const openPlaylists = async (page) => {
  await page.click("#tab-home");
  await page.click(".home-tile >> text=Playlists");
  await page.waitForSelector("text=48 songs");
};
const readings = () => app.asked.filter((line) => line.includes("/api/spotify/library"));
/** @param {any} page */
const heading = (page) => page.textContent(".wall-head");

test("there is a Library and a Search only on the phone, once Spotify is connected", async () => {
  const { page } = await open();
  await page.waitForSelector("#tab-library:not(.hidden)");
  assert.equal(await page.isVisible("#tab-search"), true);
  assert.deepEqual(readings(), [], "it is read when somebody opens it");
  for (const account of [{ ...ACCOUNT, connected: false }, { ...ACCOUNT, onDevice: false }]) {
    const none = await open({ account });
    await none.page.waitForSelector("#similar a");
    assert.equal(await none.page.isVisible("#tab-library"), false);
    assert.equal(await none.page.isVisible("#tab-search"), false);
  }
});

test("the Library is the albums, how many there are over them, and Back leads Home", async () => {
  const { page } = await open();
  await openTab(page);
  assert.equal(await page.getAttribute("#tab-library", "aria-selected"), "true");
  assert.equal(await heading(page), "Library · 3 albums");
  assert.deepEqual(await names(page), ["Goo", "Début", "Dirty"]);
  assert.deepEqual(await page.$$eval(".newtile:first-child span", (/** @type {HTMLElement[]} */ all) =>
    all.map((one) => one.textContent)), ["Goo", "Sonic Youth", "1990"]);
  assert.equal(await page.locator("input:visible").count(), 0, "a field is only there in Search");
  await page.click('.wall-bar [aria-label="Back to Home"]');
  await page.waitForSelector(".home");
});

test("the playlists open from Home, and the Library is the albums again after them", async () => {
  const { page } = await open();
  await openPlaylists(page);
  assert.equal(await heading(page), "Playlists · 1");
  assert.deepEqual(await names(page), ["Drive <home>"]);
  await page.click("#tab-library");
  await page.waitForSelector("text=3 albums");
  assert.deepEqual(await names(page), ["Goo", "Début", "Dirty"]);
});

test("thousands and a single one are counted as they are said", async () => {
  const { page, is } = await open({ part: (/** @type {URL} */ u) => ({ json: found(u, ALBUMS, { total: 17631 }) }) });
  await openTab(page);
  assert.equal(await heading(page), "Library · 17,631 albums");
  is.part = (/** @type {URL} */ u) => ({ json: found(u, ALBUMS.slice(0, 1)) });
  await page.click("#tab-library");
  await page.waitForSelector("text=Library · 1 album");
  assert.equal(await heading(page), "Library · 1 album");
});

const MANY = Array.from({ length: 500 }, (_, n) => album("n" + n, "Album " + n, "Act"));
const scrollTo = (/** @type {any} */ page, /** @type {number} */ top) => page.evaluate((/** @type {number} */ to) => {
  /** @type {HTMLElement} */ (document.querySelector("#stage")).scrollTop = to;
}, top);
const tiles = (/** @type {any} */ page) => page.locator(".newtile").count();
/** Down to where there are 240 of them. */
const deep = async (/** @type {any} */ page) => {
  for (const n of [120, 180, 240]) {
    await scrollTo(page, 1e6);
    await page.waitForFunction((/** @type {number} */ is) => document.querySelectorAll(".newtile").length === is, n);
  }
};

test("only as many sleeves are drawn as somebody has scrolled to", async () => {
  const { page } = await open({ part: (/** @type {URL} */ u) => ({ json: found(u, MANY) }) });
  await openTab(page);
  assert.equal(await tiles(page), 60);
  while (await tiles(page) < 500) {
    const drawn = await tiles(page);
    await scrollTo(page, 1e6);
    await page.waitForFunction((/** @type {number} */ n) => document.querySelectorAll(".newtile").length > n, drawn);
  }
  assert.deepEqual(await names(page), MANY.map((one) => one.album));
  await scrollTo(page, 0);
  await scrollTo(page, 1e6);
  await pause(100);
  assert.equal(readings().filter((line) => line.includes("at=480")).length, 1, "and nothing more is asked for at the end");
});

test("somebody at the end of what is read gets the next ones as they come", async () => {
  /** @type {(value?: unknown) => void} */
  let go = () => {};
  const read = new Promise((resolve) => { go = resolve; });
  const { page } = await open({ async part(/** @type {URL} */ u) {
    if (u.searchParams.has("have")) await read;
    const isMore = !u.searchParams.has("have") && !u.searchParams.has("at");
    return { json: found(u, isMore ? MANY.slice(0, 60) : MANY, { more: isMore }) };
  } });
  await openTab(page);
  await scrollTo(page, 1e6);
  await pause(100);
  assert.equal(await tiles(page), 60);
  go();
  await page.waitForFunction(() => document.querySelectorAll(".newtile").length === 120);
});

test("what somebody scrolled to is not taken away when there is news", async () => {
  /** @type {(value?: unknown) => void} */
  let go = () => {};
  const news = new Promise((resolve) => { go = resolve; });
  const { page } = await open({ async part(/** @type {URL} */ u) {
    const isNews = u.searchParams.has("have");
    if (isNews) await news;
    return { json: found(u, MANY, { more: !isNews && !u.searchParams.has("at"), note: isNews ? "News" : "" }) };
  } });
  await openTab(page);
  await deep(page);
  const drawn = await page.evaluateHandle(() => {
    /** @type {number[]} */
    const seen = [];
    new MutationObserver(() => seen.push(document.querySelectorAll(".newtile").length))
      .observe(/** @type {Element} */ (document.querySelector(".newgrid")), { childList: true });
    return seen;
  });
  go();
  await pause(300);
  assert.deepEqual((await drawn.jsonValue()).filter((/** @type {number} */ n) => n < 240), []);
});

test("while the library is being read it says how far, and the wall grows with it", async () => {
  /** @type {((value?: unknown) => void)[]} */
  const go = [];
  let read = 1;
  const { page } = await open({ async part(/** @type {URL} */ u) {
    if (u.searchParams.has("have")) {
      await new Promise((resolve) => go.push(resolve));
      read++;
    }
    return { json: found(u, ALBUMS.slice(0, read), { more: read < 3, have: read, note: read < 3 ? `Reading: ${read} of 3` : "" }) };
  } });
  await openTab(page);
  await page.waitForSelector("text=Reading: 1 of 3");
  assert.equal(await page.locator(".newwall-end > *").count(), 0, "nothing turns under what is there");
  const gone = await page.evaluateHandle(() => {
    /** @type {string[]} */
    const seen = [];
    new MutationObserver((all) => all.forEach((one) => one.removedNodes.forEach((n) => seen.push(n.textContent || ""))))
      .observe(/** @type {Element} */ (document.querySelector(".newgrid")), { childList: true });
    return seen;
  });
  while (!go.length) await pause(10);
  go.shift()?.();
  await page.waitForSelector("text=Reading: 2 of 3");
  assert.deepEqual(await names(page), ["Goo", "Début"]);
  assert.deepEqual(await gone.jsonValue(), [], "what is there is not drawn again");
  while (!go.length) await pause(10);
  go.shift()?.();
  await page.waitForSelector(".newtile >> nth=2");
  assert.equal(await page.isVisible(".newwall-note"), false, "there is nothing left to say");
});

test("a library that cannot be read says why, and is asked for again the next time", async () => {
  let isBroken = true;
  const { page } = await open({ part: (/** @type {URL} */ u) =>
    isBroken ? { status: 400, json: { error: "Spotify did not answer." } } : { json: found(u, ALBUMS) } });
  await page.click("#tab-library");
  await page.waitForSelector("text=Spotify did not answer.");
  await page.waitForSelector("text=Your library could not be read.");
  assert.equal(await page.locator(".ghost").count(), 0, "nothing is on its way");
  isBroken = false;
  await page.click("#tab-home");
  await openTab(page);
  assert.equal((await names(page)).length, 3);
});

test("at the foot of Sort is a way to have Spotify asked what is new", async () => {
  const { page } = await open();
  await openTab(page);
  app.asked.length = 0;
  await page.click("#library-sort");
  await page.click("text=Look again at Spotify");
  await page.waitForSelector(".newtile");
  assert.equal(await page.isVisible("#sheet"), false);
  assert.deepEqual(readings(), ["GET /api/spotify/library?shelf=albums&refresh=1&many=60"]);
});

test("an album opens with play now, add and save, each naming that very album", async () => {
  const { page, sent } = await open();
  await openTab(page);
  await page.click(".newtile >> nth=1");
  await page.waitForSelector("text=Play now");
  assert.deepEqual(await page.$$eval("#actions > *", (/** @type {HTMLElement[]} */ all) => all.map((b) => b.textContent)),
    ["Play now", "Add to Spotify", "Saved to Spotify ✓", "Back to Library"]);
  await page.click("text=Play now");
  await page.waitForSelector("#actions >> text=Playing on Kitchen");
  await page.click("text=Add to Spotify");
  await page.click("text=Saved to Spotify ✓");
  await page.waitForSelector("text=Save to Spotify");
  const debut = { album: "Début", artist: "Björk", uri: "spotify:album:debut" };
  assert.deepEqual(sent, [["spotify/play", debut], ["queue", { ...debut, zone: "android:this" }],
    ["spotify/save", { ...debut, saved: false }]]);
  await page.route("**/api/spotify/library?**", () => {});
  await page.click("text=Back to Library");
  await page.waitForSelector(".ghost");
  assert.equal(await page.locator(".newtile").count(), 0, "what was taken out is not on the wall as it was");
});

test("back finds the wall as it was left, and what was saved elsewhere since", async () => {
  const all = [...MANY];
  const { page } = await open({ part: (/** @type {URL} */ u) => ({ json: found(u, all) }) });
  await openTab(page);
  await deep(page);
  await page.click(".newtile >> nth=170");
  await page.waitForSelector("text=Play now");
  all.unshift(album("new", "New", "Act"));
  await page.click("text=Back to Library");
  await page.waitForSelector(".newtile >> text=New");
  assert.equal(await tiles(page), 240);
  assert.ok(await page.evaluate(() => /** @type {HTMLElement} */ (document.querySelector("#stage")).scrollTop) > 6000);
});

test("a playlist is played or opened, and there is nothing to look up about it", async () => {
  const { page, sent } = await open();
  await openPlaylists(page);
  app.asked.length = 0;
  await page.click(".newtile");
  await page.click("text=Play now");
  await page.waitForSelector("#actions >> text=Playing on Kitchen");
  assert.deepEqual(sent, [["spotify/play", { album: "Drive <home>", artist: "Ada", uri: "spotify:playlist:p1" }]]);
  assert.equal(await page.getAttribute("a:has-text('Open in Spotify')", "href"), "https://open.spotify.com/playlist/p1");
  assert.deepEqual(app.asked.filter((line) => line.includes("extras")), []);
  await page.click("text=Back to Library");
  await page.waitForSelector("text=48 songs");
});

test("somebody who signed in before is offered the sign-in, here and in Settings", async () => {
  const { page, sent } = await open({ account: { ...ACCOUNT, library: false }, part: () => ({ json: { signIn: true } }),
    on: () => ({ json: { url: "https://accounts.spotify.com/authorize?x=1" } }) });
  await page.route("https://accounts.spotify.com/**", (/** @type {any} */ route) => route.fulfill({ body: "Spotify" }));
  await page.click("#tab-library");
  await page.waitForSelector("text=Sign in to Spotify");
  assert.equal(await page.locator(".ghost").count(), 0, "nothing is on its way");
  const opened = page.waitForRequest("https://accounts.spotify.com/**");
  await page.click("text=Sign in to Spotify");
  await opened;
  assert.deepEqual(sent, [["spotify/sign-in", { clientId: "" }]]);

  const again = await open({ account: { ...ACCOUNT, library: false }, on: () => ({ json: { url: "#signing-in" } }) });
  await again.page.click("#settings");
  await again.page.click("#settings-spotify");
  await again.page.click("#sp-more");
  await again.page.waitForSelector("#sp-done");
  assert.deepEqual(again.sent, [["spotify/sign-in", { clientId: "" }]]);
  const allowed = await open();
  await allowed.page.click("#settings");
  await allowed.page.click("#settings-spotify");
  await allowed.page.waitForSelector("#sp-off");
  assert.equal(await allowed.page.locator("#sp-more").count(), 0);
});

test("the heart says whether the album is saved, saves it, and goes back when it is refused", async () => {
  const { page, sent, said } = await openOn(app, { first: controls(true, { saved: false }), press: { saved: true } });
  await page.click('.np .heart[aria-pressed="false"]');
  await page.waitForSelector('.np .heart[aria-pressed="true"]');
  assert.deepEqual(sent, [["save", { album: "Ensoulment", artist: "The The", uri: "spotify:album:e", saved: true }]]);
  const answer = held();
  said.press = async () => { await answer.until; return { status: 400, json: { error: "Spotify said no." } }; };
  await page.click(".np .heart");
  assert.equal(await page.getAttribute(".np .heart", "aria-pressed"), "false", "seen at once");
  answer.letGo();
  await page.waitForSelector("text=Spotify said no.");
  assert.equal(await page.getAttribute(".np .heart", "aria-pressed"), "true");

  const unknown = await openOn(app, { first: controls(true, { saved: null }) });
  await unknown.page.waitForSelector(".np .pause");
  assert.equal(await unknown.page.locator(".np .heart").count(), 0, "no answer is not a no");
});
