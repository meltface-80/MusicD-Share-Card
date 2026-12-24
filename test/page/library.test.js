// @ts-check
/* The person's Spotify library: the tab, choosing from it and playing it, and the heart under the card. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, pause, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const ACCOUNT = { connected: true, onDevice: true, clientId: "0", returnTo: "", addWhen: "now", waiting: [], library: true };

/** @param {string} id @param {string} name @param {string} artist */
const album = (id, name, artist) => ({ uri: "spotify:album:" + id, album: name, artist, released: "1990-06-26",
  isPlaylist: false, saved: true, art: "/api/art?u=x" });
const ALBUMS = [album("goo", "Goo", "Sonic Youth"), album("debut", "Début", "Björk"), album("dirty", "Dirty", "Sonic Youth")];
const PLAYLISTS = [{ uri: "spotify:playlist:p1", album: "Drive <home>", artist: "Ada", released: "48 songs",
  isPlaylist: true, saved: true }];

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
      return is.on?.(what, JSON.parse(body || "{}")) || { json: { said: "Playing on Kitchen", saved: true } };
    }
    if (what === "spotify") return { json: is.account };
    if (what === "spotify/player" && is.player) return { json: is.player };
    if (what !== "spotify/library") return undefined;
    const own = await is.part?.(u);
    if (own) return own;
    const items = u.searchParams.get("shelf") === "playlists" ? PLAYLISTS : ALBUMS;
    return { json: { items, total: items.length, next: null } };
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
const readings = () => app.asked.filter((line) => line.includes("/api/spotify/library"));

test("there is a Library tab only on the phone, once Spotify is connected", async () => {
  const { page } = await open();
  await page.waitForSelector("#tab-library:not(.hidden)");
  assert.deepEqual(readings(), [], "it is read when somebody opens it");
  for (const account of [{ ...ACCOUNT, connected: false }, { ...ACCOUNT, onDevice: false }]) {
    const none = await open({ account });
    await none.page.waitForSelector("#similar a");
    assert.equal(await none.page.isVisible("#tab-library"), false);
  }
});

test("albums and playlists are a wall each, and the one looked at is remembered", async () => {
  const { page } = await open();
  await openTab(page);
  assert.equal(await page.getAttribute("#tab-library", "aria-selected"), "true");
  assert.deepEqual(await names(page), ["Goo", "Début", "Dirty"]);
  await page.click("text=Playlists");
  await page.waitForSelector("text=48 songs");
  assert.deepEqual(await names(page), ["Drive <home>"]);
  await page.click("#tab-card");
  await page.waitForSelector("#stage > img");
  await openTab(page);
  assert.deepEqual(await names(page), ["Drive <home>"]);
  assert.equal(readings().length, 2, "neither is read twice");
});

test("search finds any part of a name or an act, without accents", async () => {
  const { page } = await open();
  await openTab(page);
  const found = [["youth", ["Goo", "Dirty"]], ["YOUTH goo", ["Goo"]], ["bjork", ["Début"]], ["debut", ["Début"]], ["", ["Goo", "Début", "Dirty"]]];
  for (const [typed, wanted] of found) {
    await page.fill(".library-search", typed);
    assert.deepEqual(await names(page), wanted, `"${typed}"`);
  }
  await page.fill(".library-search", "zzz");
  await page.waitForSelector("text=Nothing in your library is called that.");
});

test("a large library is drawn part by part, and what was typed holds for the parts still to come", async () => {
  const { page } = await open({ async part(/** @type {URL} */ u) {
    const from = Number(u.searchParams.get("from"));
    if (from) await pause(400);
    return { json: { items: [ALBUMS[from]], total: 3, next: from < 2 ? from + 1 : null } };
  } });
  await openTab(page);
  assert.deepEqual(await names(page), ["Goo"]);
  await page.fill(".library-search", "dirty");
  await page.waitForFunction(() => document.querySelectorAll(".newtile").length === 3);
  assert.deepEqual(await names(page), ["Dirty"]);
  assert.equal(await page.locator(".newwall-end > *").count(), 0, "nothing turns any more");
});

test("a library that stops half way says so and keeps what came, and goes on from there", async () => {
  let isBroken = true;
  const { page } = await open({ part(/** @type {URL} */ u) {
    const from = Number(u.searchParams.get("from"));
    if (from && isBroken) return { status: 400, json: { error: "Spotify did not answer." } };
    return { json: { items: [ALBUMS[from]], total: 2, next: from ? null : 1 } };
  } });
  await openTab(page);
  await page.waitForSelector("text=Spotify did not answer.");
  assert.deepEqual(await names(page), ["Goo"]);
  isBroken = false;
  await page.click("#tab-card");
  await page.click("#tab-library");
  await page.waitForSelector("text=Début");
  assert.deepEqual(await names(page), ["Goo", "Début"]);
});

test("refresh reads the library again from the start", async () => {
  const { page } = await open({ part: (/** @type {URL} */ u) => {
    const from = Number(u.searchParams.get("from"));
    return { json: { items: [ALBUMS[from]], total: 2, next: from ? null : 1 } };
  } });
  await openTab(page);
  await page.waitForSelector("text=Début");
  app.asked.length = 0;
  await page.click("#refresh");
  await page.waitForSelector("text=Début");
  assert.deepEqual(readings(), ["GET /api/spotify/library?shelf=albums&from=0&refresh=1",
    "GET /api/spotify/library?shelf=albums&from=1"], "forgotten once, and not again for each part");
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
  app.asked.length = 0;
  await page.click("text=Back to Library");
  await page.waitForSelector(".newtile");
  assert.equal(readings().length, 1, "what was taken out is not on the wall as it was");
});

test("back finds the wall as it was left", async () => {
  const many = Array.from({ length: 60 }, (_, n) => album("n" + n, "Album " + n, "Act"));
  const { page } = await open({ part: () => ({ json: { items: many, total: 60, next: null } }) });
  await openTab(page);
  await page.evaluate(() => { /** @type {HTMLElement} */ (document.querySelector("#stage")).scrollTop = 900; });
  await page.click(".newtile >> nth=20");
  await page.waitForSelector("text=Play now");
  await page.click("text=Back to Library");
  await page.waitForSelector(".newtile");
  assert.ok(await page.evaluate(() => /** @type {HTMLElement} */ (document.querySelector("#stage")).scrollTop) > 500);
  assert.equal(readings().length, 1);
});

test("a playlist is played or opened, and there is nothing to look up about it", async () => {
  const { page, sent } = await open();
  await openTab(page);
  await page.click("text=Playlists");
  await page.waitForSelector("text=48 songs");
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
  const player = { shown: true, playing: true, device: "Kitchen", why: null, uri: "spotify:album:e", saved: false,
    buttons: [{ do: "pause", can: true }] };
  const { page, sent, is } = await open({ player });
  await page.click('#player .heart[aria-pressed="false"]');
  await page.waitForSelector('#player .heart[aria-pressed="true"]');
  assert.deepEqual(sent, [["spotify/save", { album: "Ensoulment", artist: "The The", uri: "spotify:album:e", saved: true }]]);
  is.on = async () => { await pause(300); return { status: 400, json: { error: "Spotify said no." } }; };
  await page.click("#player .heart");
  assert.equal(await page.getAttribute("#player .heart", "aria-pressed"), "false", "seen at once");
  await page.waitForSelector("text=Spotify said no.");
  assert.equal(await page.getAttribute("#player .heart", "aria-pressed"), "true");

  const unknown = await open({ player: { ...player, saved: null } });
  await unknown.page.waitForSelector("#player .pause");
  assert.equal(await unknown.page.locator("#player .heart").count(), 0, "no answer is not a no");
});
