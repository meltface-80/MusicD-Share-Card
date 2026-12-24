// @ts-check
/* Discover: the wall of sleeves, one record, and the app it opens in. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { cutOff, onPhone, pause, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const house = { here: onPhone, on: ["spotify", "qobuz"], slow: 600 };

/** Discover, with its second sleeve opened. @param {any} page */
async function openRecord(page) {
  await page.waitForSelector("#stage > img");
  await page.click("#tab-new");
  await page.click(".newtile >> nth=1");
  await page.waitForSelector(".newone");
}

const lead = (/** @type {any} */ page) => page.locator("#actions > .primary");

test("a record asks once which app to open in, and then leads with it", async () => {
  const page = await app.open(house);
  await openRecord(page);
  assert.equal(await lead(page).textContent(), "Choose your music app");
  assert.equal(await page.locator("a.preferred").count(), 0, "nothing is ticked before anything is chosen");
  await lead(page).click();
  await page.click("[data-app=tidal]");
  await page.waitForSelector("text=Find on TIDAL");
  assert.equal(await lead(page).getAttribute("href"), "https://tidal.example/search",
    "though TIDAL is switched off for the cards");
  await page.waitForSelector("text=Wikipedia");
  assert.deepEqual(await cutOff(page), []);
});

test("Qobuz opens the album and not its shop's search", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await lead(page).click();
  await page.click("[data-app=qobuz]");
  await page.waitForSelector('#actions a.primary[href="https://open.qobuz.com/album/abc"]');
  assert.ok(app.asked.some((a) => a.includes("/api/qobuz") && a.includes("picked=1")));
  await page.waitForSelector("text=Wikipedia");
  await page.waitForSelector('#links a[data-service=qobuz][href="https://open.qobuz.com/album/abc"]');
  assert.equal(await page.textContent("a.preferred"), "Qobuz");
});

test("Roon is opened with the names, and says so when it is not there", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await lead(page).click();
  await page.click("[data-app=roon]");
  await page.click("text=Open Roon");
  assert.deepEqual(await page.evaluate(() => /** @type {any} */ (window).calls), ["roon Ty Segall|Love Rudiments 1"]);
  assert.match(await page.textContent("#hint"), /copied/);
  await page.evaluate(() => { /** @type {any} */ (window).roonThere = false; });
  await page.click("text=Open Roon");
  assert.match(await page.textContent("#err"), /Roon/);
});

test("the review a record came from is linked once, under its publisher's name", async () => {
  const page = await app.open({ ...house, extras: { reviewUrl: "https://pitchfork.com/x",
    reading: [{ name: "NME", url: "https://www.nme.com/search" }, { name: "AllMusic", url: "https://www.allmusic.com/x" }] } });
  await openRecord(page);
  await page.waitForSelector("text=Wikipedia");
  const chips = await page.$$eval("#links .links-review", (/** @type {HTMLAnchorElement[]} */ all) =>
    all.map((a) => [a.textContent, a.href]));
  assert.deepEqual(chips, [["NME review", "https://www.nme.com/r"],
    ["Wikipedia", "https://en.wikipedia.org/x"], ["AllMusic", "https://www.allmusic.com/x"]]);
});

test("going back does not look again, and Refresh does without leaving", async () => {
  const page = await app.open(house);
  await openRecord(page);
  app.asked.length = 0;
  await page.click("text=Back to Discover");
  await page.waitForSelector(".newtile");
  assert.deepEqual(app.asked.filter((a) => a.includes("/api/new")), ["GET /api/new"]);
  await page.click("#refresh");
  await pause(300);
  assert.ok(app.asked.includes("GET /api/new?refresh=1"));
  assert.ok(!app.asked.some((a) => a.includes("/api/now-playing") || a.includes("/api/zones")), app.asked.join("\n"));
  assert.ok(await page.isVisible(".newgrid"));
  assert.ok(!(await page.isVisible("#links")), "nothing of the card is left under it");
});

test("a card still loading does not draw over Discover", async () => {
  const page = await app.open({ full: onPhone, lan: 700 });
  await page.click("#tab-new");
  await page.waitForSelector(".newgrid");
  await pause(1700);
  assert.ok(await page.isVisible(".newgrid"));
  assert.equal(await page.textContent("#now"), "");
  assert.deepEqual(page.faults, []);
});
