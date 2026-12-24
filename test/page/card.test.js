// @ts-check
/* The card itself, the buttons under it, and the links and suggestions below those. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { onPhone, pause, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const record = { here: { ...onPhone, album: "Screamadelica", artist: "Primal Scream", service: "qobuz" } };
const labels = (/** @type {any} */ page) =>
  page.$$eval("#actions > *", (/** @type {Element[]} */ all) => all.map((b) => b.textContent));

/** Every word the card draws is kept, in the order it is drawn. */
function spyOnCanvas() {
  const draw = CanvasRenderingContext2D.prototype.fillText;
  const drawn = /** @type {any} */ (window).drawn = /** @type {string[]} */ ([]);
  CanvasRenderingContext2D.prototype.fillText = function fillText(text, x, y) {
    drawn.push(text);
    draw.call(this, text, x, y);
  };
}

test("the card says the date, the record, the act, its genre and the review", async () => {
  const page = await app.open(record, { before: spyOnCanvas });
  await page.waitForFunction(() => /** @type {any} */ (window).drawn.includes("Rock"));
  await page.waitForSelector("#stage img");
  const drawn = await page.evaluate(() => /** @type {any} */ (window).drawn);
  for (const text of ["RELEASED 23 SEP 1991", "Screamadelica", "by Primal Scream", "Rock",
    "An album.", "Wikipedia"]) {
    assert.ok(drawn.includes(text), `${text} is not among ${drawn}`);
  }
  const size = await page.$eval("#stage img", (/** @type {HTMLImageElement} */ i) => [i.naturalWidth, i.naturalHeight]);
  assert.equal(size[0], 1200);
  assert.ok(size[1] >= 600);
  assert.deepEqual(page.faults, []);
});

test("a genre not looked up before is added to a card that was remembered", async () => {
  const known = { release: "1991-09-23", bio: "An album.", links: [] };
  const page = await app.open({ ...record, answer: (_, u) => u.pathname !== "/api/extras" ? undefined :
    { json: u.searchParams.get("fast") ? { ...known, whole: false } : { ...known, genre: "Rock", whole: true } }
  }, { before: spyOnCanvas });
  await page.waitForFunction(() => /** @type {any} */ (window).drawn.includes("Rock"));
});

test("the words do not wait for the date, and what is whole is not asked for again", async () => {
  const words = { release: "", bio: "An album.", genre: "", links: [], whole: false };
  let late = true;
  const answer = async (/** @type {any} */ _, /** @type {URL} */ u) => {
    if (u.pathname !== "/api/extras") return undefined;
    if (u.searchParams.has("fast")) return { json: { ...words, bio: "" } };
    await pause(400);
    if (late && u.searchParams.has("soon")) return { json: words };
    return { json: { ...words, release: "1991-09-23", genre: "Rock", whole: true } };
  };
  const page = await app.open({ ...record, answer }, { before: spyOnCanvas });
  await page.waitForFunction(() => /** @type {any} */ (window).drawn.includes("RELEASED 23 SEP 1991"));
  const drawn = await page.evaluate(() => /** @type {any} */ (window).drawn);
  assert.ok(drawn.indexOf("An album.") < drawn.indexOf("RELEASED 23 SEP 1991"));
  assert.equal(drawn.filter((/** @type {string} */ t) => t === "Screamadelica").length, 3, "drawn once for each answer");

  late = false;
  app.asked.length = 0;
  await page.reload();
  await page.waitForFunction(() => /** @type {any} */ (window).drawn.includes("RELEASED 23 SEP 1991"));
  await pause(200);
  assert.equal(app.asked.filter((a) => a.startsWith("GET /api/extras")).length, 2, "nothing was missing");
});

test("a card remembered whole is not looked up again", async () => {
  const page = await app.open({ ...record, extras: { whole: true } });
  await page.waitForSelector("#similar a");
  assert.equal(await page.textContent("#similar .links-label"), "Similar to this record");
  assert.deepEqual(app.asked.filter((a) => a.startsWith("GET /api/extras") && !a.includes("fast=1")), []);
});

test("in the app, Copy hands over the picture on screen and says so", async () => {
  const page = await app.open(record);
  await page.waitForSelector("#actions button");
  await pause(300);
  assert.deepEqual(await labels(page), ["Copy image"]);
  await page.click("text=Copy image");
  await page.waitForSelector("text=Copied!");
  const same = await page.evaluate(() => {
    const src = /** @type {HTMLImageElement} */ (document.querySelector("#stage img")).src;
    const { base64, name } = /** @type {any} */ (window).copied;
    return { picture: src === "data:image/png;base64," + base64, name };
  });
  assert.deepEqual(same, { picture: true, name: "Primal_Scream-Screamadelica.png" });

  await page.evaluate(() => { /** @type {any} */ (window).copyWorks = false; });
  await page.click("#actions button >> nth=0");
  await page.waitForFunction(() => document.getElementById("err")?.textContent?.includes("Could not copy"));
});

test("an app that cannot copy never falls back to the WebView's clipboard", async () => {
  const page = await app.open(record, { shell: false, before: () => {
    /** @type {any} */ (window).MusicDShare = {};
  } });
  await page.waitForSelector("#similar button, #similar a");
  assert.ok(await page.evaluate(() => !!window.ClipboardItem), "there is one to be tempted by");
  assert.deepEqual(await labels(page), []);
});

test("a browser copies to its own clipboard and can download", async () => {
  const page = await app.open(record, { shell: false, size: { width: 1200, height: 900 },
    context: { permissions: ["clipboard-read", "clipboard-write"] } });
  await page.waitForSelector("text=Copy image");
  await pause(300);
  assert.deepEqual(await labels(page), ["Copy image", "Download"]);
  await page.click("text=Copy image");
  await page.waitForSelector("text=Copied!");
  const types = await page.evaluate(async () => (await navigator.clipboard.read())[0].types);
  assert.deepEqual(types, ["image/png"]);
});

test("reviews and services keep to rows of their own, and Qobuz opens the album", async () => {
  const page = await app.open({ ...record, on: ["qobuz", "spotify"] }, { before: () =>
    localStorage.setItem("sharecard.preferredService", "qobuz") });
  await page.waitForFunction(() => document.querySelectorAll(".links-row").length === 2 &&
    document.querySelector(".links-row a")?.textContent === "Wikipedia");
  const rows = await page.$$eval("#links .links-row", (/** @type {Element[]} */ all) =>
    all.map((r) => [...r.children].map((a) => a.textContent)));
  assert.deepEqual(rows, [["Wikipedia"], ["Qobuz", "Spotify"]]);
  await page.waitForSelector('#links a[href="https://open.qobuz.com/album/abc"]');
  await page.waitForSelector('#similar a[href="https://open.qobuz.com/album/abc"]');
});

test("holding a chip chooses it, and the suggestions follow", async () => {
  const page = await app.open({ ...record, on: ["qobuz", "spotify"] });
  await page.waitForSelector("text=Sonic Youth");
  assert.equal(await page.textContent("#links a.preferred"), "Spotify", "the one that is always there");
  await page.dispatchEvent("#links a[data-service=qobuz]", "contextmenu");
  await page.waitForSelector('#similar a[href="https://open.qobuz.com/album/abc"]');
  assert.equal(await page.textContent("#links a.preferred"), "Qobuz");
  await page.reload();
  await page.waitForSelector("#links a.preferred");
  assert.equal(await page.textContent("#links a.preferred"), "Qobuz", "kept on this device");
});

test("a suggestion joins the room's queue, or opens with the reason why not", async () => {
  let queued = true;
  const zone = { uid: "roon:s", name: "Study", source: "Roon", canQueue: true };
  /** @type {string[]} */
  const bodies = [];
  const page = await app.open({ full: { ...onPhone, zone, source: "Roon" }, on: ["spotify"], answer(_, u, body) {
    if (u.pathname !== "/api/queue") return undefined;
    bodies.push(body);
    return { json: queued ? { queued: true } : { queued: false, detail: "Not in your library" } };
  } });
  await page.click(".sim-queue");
  await page.waitForSelector("text=Queued in Roon");
  assert.deepEqual(JSON.parse(bodies[0]), { album: "Goo", artist: "Sonic Youth", zone: "roon:s" });
  queued = false;
  await page.click("#refresh");
  await page.waitForSelector("text=Sonic Youth · Goo (1990)");
  const popup = page.waitForEvent("popup");
  await page.click(".sim-queue");
  await popup;
  assert.equal(await page.textContent("#err"), "Not in your library");
});
