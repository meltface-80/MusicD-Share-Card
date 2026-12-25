// @ts-check
/* Home: an album by chance and the ways into the library, what was played last and Discover. */
import assert from "node:assert/strict";
import { after, afterEach, before, test } from "node:test";
import { held, pause, start } from "./support.js";
import { ACCOUNT, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());
afterEach(() => app.leave());

/** @param {string} id @param {string} album */
const kept = (id, album) => ({ uri: "spotify:album:" + id, album, artist: "Low & Slow", released: "1994-08-01",
  isPlaylist: false, saved: true, art: "/api/art?u=" + id });
/** @param {string} from */
const four = (from) => [1, 2, 3, 4].map((n) => `/api/art?u=${from}${n}`);
const HOME = { albums: 17631, playlists: 1, note: "", more: false, have: 1, random: kept("r", "Hex <1>"),
  sleeves: { added: four("a"), playlists: ["/api/art?u=p1", "/api/art?u=p2"], random: four("r") } };
const MARKS = [
  { name: "Evenings", view: { focus: { with: ["jazz"], without: [], from: 0, to: 0 }, sort: "by", down: false } },
  { name: "Old & loud", view: { focus: { with: ["rock"], without: [], from: 0, to: 0 }, sort: "added", down: true } }];

/**
 * The page on Home. `at.home` and `at.played` answer for the two halves of it, and can be changed later.
 * @param {any} [at] @param {any} [options] @param {any} [house]
 */
async function open(at = {}, options = {}, house = {}) {
  const is = { home: HOME, played: { items: [kept("x", "Laughing Stock"), { ...kept("y", "Spiderland"), saved: false }] }, ...at };
  const own = async (/** @type {any} */ said, /** @type {URL} */ u) => {
    const answer = typeof said === "function" ? await said(u) : said;
    return answer.status ? answer : { json: answer };
  };
  const opened = await openOn(app, { staysHome: true }, { ...house, async answer(/** @type {string} */ method, /** @type {URL} */ u) {
    const given = house.answer?.(method, u);
    if (given) return given;
    if (u.pathname === "/api/spotify/home") return own(is.home, u);
    if (u.pathname === "/api/spotify/played") return own(is.played, u);
    if (u.pathname !== "/api/spotify/library") return undefined;
    return { json: { items: [kept("l", "In the library")], matches: 1, total: 1, note: "", more: false, have: 1 } };
  } }, options);
  return { ...opened, is };
}

/** @param {any} page @param {number} n */
const tile = (page, n) => page.locator(".home-tile").nth(n);
/** The words on the tiles. @param {any} page */
const tiles = (page) => page.$$eval(".home-words", (/** @type {HTMLElement[]} */ all) =>
  all.map((one) => [...one.children].map((part) => part.textContent).join(": ")));
/** @param {any} page */
const lit = (page) => page.locator(".foot .on span").allTextContents();
const homes = () => app.asked.filter((line) => line.includes("/spotify/home"));
const views = () => app.asked.filter((line) => line.includes("/spotify/library")).map((line) => line.split("?")[1]);

test("the app opens on Home where Spotify is connected, with what is behind each tile", async () => {
  const { page } = await open();
  await page.waitForSelector(".home-chance");
  await page.waitForSelector("#mini >> text=Cloud Cover");
  assert.deepEqual(await lit(page), ["Home"]);
  assert.deepEqual(await page.locator(".foot-go:visible span").allTextContents(), ["Home", "Library", "Search", "Discover", "Settings"]);
  assert.deepEqual(await tiles(page), ["Recently played: On Spotify, any player", "Recently added: 17,631 albums",
    "Bookmarks: None yet", "Playlists: 1 playlist", "Discover: Records like yours", "Random albums: Out of your library"]);
  assert.deepEqual(await page.$$eval(".home-sleeves", (/** @type {HTMLElement[]} */ all) =>
    all.map((one) => one.querySelectorAll("img").length)), [1, 4, 0, 1, 0, 4], "four in a square, one that fills it, or a picture");
  assert.equal(await page.textContent(".home-about > b"), "Hex <1>");
  assert.equal(await page.textContent(".home-about > p:nth-of-type(2)"), "Low & Slow · 1994");
  assert.equal(homes().length, 1);
  assert.match(homes()[0], /home\?pick=\d+$/);
  assert.deepEqual(page.faults, []);
});

test("it greets by the phone's own clock", async () => {
  for (const [hour, words] of /** @type {[number, string][]} */ ([[4, "Good evening"], [5, "Good morning"], [12, "Good afternoon"],
    [18, "Good evening"]])) {
    const { page } = await open({}, { size: { width: 390, height: 844 }, clock: new Date(2026, 11, 3, hour, 5) });
    await page.waitForSelector(".home-hello");
    assert.equal(await page.textContent(".home-hello"), words, String(hour));
    assert.match(await page.textContent(".home-day"), /^Thursday,? 3 December$/);
  }
});

test("each tile opens what it says", async () => {
  const { page } = await open();
  await page.waitForSelector(".home-chance");
  /** @param {number} n */
  const opens = async (n) => {
    app.asked.length = 0;
    await tile(page, n).click();
    await page.waitForSelector(".newtile");
    const now = [await lit(page), views()[0]?.replace(/seed=\d+/, "seed=n")];
    await page.click("#tab-home");
    await page.waitForSelector(".home-chance");
    return now;
  };
  assert.deepEqual(await opens(5), [["Library"], "shelf=albums&sort=random&way=down&seed=n&many=60"]);
  assert.deepEqual(await opens(1), [["Library"], "shelf=albums&many=60"], "whatever order it was left in");
  assert.deepEqual(await opens(3), [["Library"], "shelf=playlists&many=60"]);
  assert.deepEqual(await opens(4), [["Discover"], undefined]);
  await page.waitForFunction(() => document.querySelectorAll(".home-tile")[4].querySelectorAll("img").length > 0);
  await page.reload();
  await page.waitForSelector(".home-tile:nth-child(5) img");
  assert.deepEqual(page.faults, []);
});

test("bookmarks have a tile of their own, which leads back to Home or on to the albums", async () => {
  const marked = { ...HOME, sleeves: { ...HOME.sleeves, marked: four("m") } };
  const { page } = await open({ home: (/** @type {URL} */ u) => u.searchParams.has("mark") ? marked : HOME });
  await page.waitForSelector(".home-chance");
  await page.evaluate((/** @type {any} */ all) => localStorage.setItem("sharecard.library.bookmarks", JSON.stringify(all)), MARKS);
  await page.reload();
  await page.waitForSelector(".home-tile:nth-child(3) .four");
  assert.match(homes()[1], /home\?pick=\d+&mark=1&sort=by&way=up&with=jazz$/, "the first one's sleeves are asked for");
  assert.equal((await tiles(page))[2], "Bookmarks: Evenings, Old & loud");
  await tile(page, 2).click();
  await page.click("#set-back");
  await page.waitForSelector(".home-chance");
  await tile(page, 3).click();
  await page.waitForSelector(".newtile");
  await page.click("#tab-home");
  await tile(page, 2).click();
  app.asked.length = 0;
  await page.click('[data-mark="Evenings"]');
  await page.waitForSelector(".newtile");
  assert.deepEqual(views(), ["shelf=albums&sort=by&way=up&with=jazz&many=60"], "albums, though it was at the playlists");
});

test("the album by chance stays while somebody looks at it, and is another one at the next visit", async () => {
  const { page, sent } = await open({ home: (/** @type {URL} */ u) =>
    ({ ...HOME, random: kept("r", "Album " + u.searchParams.get("pick")) }) });
  await page.waitForSelector(".home-chance");
  const name = () => page.textContent(".home-about > b");
  const first = await name();
  await page.click(".home-sleeve");
  await page.waitForSelector(".newone");
  assert.equal(await page.textContent(".newone-name"), first);
  assert.deepEqual(await lit(page), ["Home"]);
  await page.click(".mini-open");
  await page.waitForSelector(".np");
  await page.click('.np [aria-label="Back"]');
  await page.click("text=Back to Home");
  assert.equal(await name(), first);
  await page.click("text=Play now");
  await page.waitForSelector(".home-play >> text=/^Playing$/");
  assert.deepEqual(sent.map(([what, { uri }]) => [what, uri]), [["play", "spotify:album:r"]]);
  await page.click("#tab-home");
  await page.waitForFunction((/** @type {string} */ was) =>
    ![was, undefined].includes(document.querySelector(".home-about > b")?.textContent), first);
});

test("while the library is being read the numbers go up, and the album stays the one it was", async () => {
  const second = held();
  const { page } = await open({ home: async (/** @type {URL} */ u) => {
    if (!u.searchParams.has("have")) return { ...HOME, albums: 50, more: true, have: 7, note: "Reading your library." };
    await second.until;
    return { ...HOME, albums: 100, random: kept("s", "Another") };
  } });
  await page.waitForSelector("text=Reading your library.");
  assert.equal((await tiles(page))[1], "Recently added: 50 albums");
  second.letGo();
  await page.waitForSelector("text=100 albums");
  assert.match(homes()[1], /&have=7$/);
  assert.equal(await page.textContent(".home-about > b"), "Hex <1>");
  assert.equal(await page.locator("text=Reading your library.").count(), 0);
});

test("without an album its place is not kept, and an answer for a screen that is gone is let go", async () => {
  const empty = { ...HOME, albums: 0, playlists: 0, random: null, sleeves: { added: [], playlists: [], random: [] } };
  const { page, is } = await open({ home: empty });
  await page.waitForSelector(".home-pick", { state: "hidden" });
  assert.deepEqual([(await tiles(page))[1], (await tiles(page))[3]], ["Recently added: ", "Playlists: "]);
  is.home = async () => { await pause(300); return { ...HOME, more: true }; };
  await page.click("#tab-home");
  await page.click("#settings");
  await page.waitForSelector("#settings-zones");
  const asked = homes().length;
  await pause(800);
  assert.equal(homes().length, asked, "nobody waits for the rest");
  assert.equal(await page.locator(".home").count(), 0);
  assert.deepEqual(page.faults, []);
});

test("what was played last is a wall, and a record goes back to it", async () => {
  const { page } = await open({}, {}, { extras: { preferred: [
    { service: "spotify", name: "Spotify", url: "https://spotify.example/s", queue: "android:this" }] } });
  await page.waitForSelector(".home-tile:nth-child(1) img");
  await tile(page, 0).click();
  await page.waitForSelector(".newtile >> nth=1");
  assert.deepEqual(await page.locator(".newtile-name").allTextContents(), ["Laughing Stock", "Spiderland"]);
  assert.equal(app.asked.filter((line) => line.includes("played")).length, 1, "Home has just asked");
  assert.deepEqual(await page.locator(".newtile-why").allTextContents(), ["1994", "1994"]);
  await page.click(".newtile >> nth=1");
  await page.click("text=Save to Spotify");
  await page.waitForSelector("text=Saved to Spotify ✓");
  await page.click("#actions >> text=/^Back$/");
  await page.waitForSelector("text=Laughing Stock");
  await page.click(".newtile >> nth=1");
  await page.waitForSelector("text=Saved to Spotify ✓");
  await page.click("#actions >> text=/^Back$/");
  await page.click('[aria-label="Back to Home"]');
  await page.waitForSelector(".home-chance");
});

test("nothing played, or a Spotify that does not answer, is said on the wall", async () => {
  const { page, is } = await open({ played: { status: 400, json: { error: "Spotify did not answer." } } });
  await page.waitForSelector(".home-chance");
  await tile(page, 0).click();
  await page.waitForSelector("text=Spotify could not be asked.");
  await page.waitForSelector("text=Spotify did not answer.");
  is.played = { items: [] };
  await page.click('[aria-label="Back to Home"]');
  await tile(page, 0).click();
  await page.waitForSelector("text=Nothing was played lately.");
});

test("signed in before there was a Home, that one tile asks for it", async () => {
  const { page } = await open({ played: { signIn: true } }, {}, { answer: (/** @type {string} */ _, /** @type {URL} */ u) =>
    u.pathname === "/api/spotify/sign-in" ? { json: { url: "#" } } : undefined });
  await page.waitForSelector("text=Tap to sign in once more");
  assert.equal(await page.locator(".home-chance").count(), 1, "the rest is there");
  await tile(page, 0).click();
  await page.waitForSelector("text=I have signed in");
  assert.ok(app.asked.some((line) => line === "POST /api/spotify/sign-in"), app.asked.join());
});

test("signed in before there was a library, Home asks for it", async () => {
  const { page } = await open({ home: { signIn: true } });
  await page.waitForSelector("text=Spotify has to ask you once more.");
  assert.equal(await page.locator(".home-tile").count(), 0);
  assert.equal(await page.isVisible("text=Sign in to Spotify"), true);
});

test("once Spotify is let go of there is no Home, and the card is there instead", async () => {
  const { page } = await open({}, {}, { answer: (/** @type {string} */ _, /** @type {URL} */ u) =>
    u.pathname === "/api/spotify" ? { json: { ...ACCOUNT, connected: false } } : undefined });
  await page.waitForSelector("#stage > img");
  assert.deepEqual(await page.locator(".foot-go:visible span").allTextContents(), ["Playing", "Discover", "Settings"]);
  assert.equal(await page.isVisible("#back"), false);
});

test("music this phone may not see is told of in the bar, which leads to the steps", async () => {
  const refused = { playing: false, settled: true, grant: true, reason: "" };
  const { page } = await open({}, {}, { here: refused, full: refused });
  await page.click("#mini >> text=Tap for what to do");
  await page.waitForSelector(".grant");
});
