// @ts-check
/* Nothing on any screen is cut off, down to the smallest phone. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { SERVICES, cutOff, onPhone, start } from "./support.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

const house = { here: onPhone, on: SERVICES.map(([id]) => id) };

for (const [width, height] of [[320, 568], [360, 640], [390, 664], [412, 915]]) {
  test(`every screen fits ${width}x${height}`, async () => {
    const page = await app.open(house, { size: { width, height } });
    const fits = async (/** @type {string} */ screen) => assert.deepEqual(await cutOff(page), [], screen);
    await page.waitForSelector("#stage > img");
    await page.click("#settings");
    await page.waitForSelector("#settings-updates");
    await fits("settings");
    for (const row of ["services", "app", "reviews", "zones", "updates"]) {
      await page.click("#settings-" + row);
      // The menu stays up until the next screen has what it needs, and has a button of the same name.
      await page.waitForFunction(() => !document.querySelector(".spinner, #settings-updates"));
      await fits(row);
      await page.click("#set-back");
    }
    await page.click("#settings-app");
    await page.click("[data-app=qobuz]");
    await page.click("[data-app=tidal]");
    await page.click("[data-app=roon]");
    await fits("a third app refused");
    await page.click("#tab-new");
    await page.waitForSelector(".newtile");
    await fits("discover");
    await page.click("#focus-open");
    await page.click("[data-open=alt]");
    await page.click("[data-genre=jazz]");
    await page.click("#focus-mark");
    await fits("focus");
    await page.click("#focus-keep");
    await page.click("#focus-show");
    await page.waitForSelector(".newtile");
    await fits("bookmarks");
    await page.click(".newtile >> nth=1");
    await page.waitForSelector("text=Wikipedia");
    await fits("record");
    assert.deepEqual(page.faults, []);
  });
}

test("the chips are all one size, however long the name on one is", async () => {
  const page = await app.open({ ...house, extras: { links: [
    { service: "spotify", name: "Spotify", url: "https://spotify.example/x" },
    { service: "tidal", name: "A service with a very long name indeed", url: "https://tidal.example/x" }] } },
  { size: { width: 320, height: 700 } });
  await page.waitForSelector("#links a");
  const heights = await page.$$eval("#links a", (/** @type {Element[]} */ all) =>
    [...new Set(all.map((a) => a.getBoundingClientRect().height))]);
  assert.deepEqual(heights, [44]);
});

test("a few new records are the size of their sleeves, however tall the phone", async () => {
  const page = await app.open(house, { size: { width: 412, height: 915 } });
  await page.click("#tab-new");
  await page.waitForSelector(".newtile");
  const spare = await page.$$eval(".newtile", (/** @type {Element[]} */ tiles) => Math.max(...tiles.map((t) =>
    t.getBoundingClientRect().bottom - (t.lastElementChild?.getBoundingClientRect().bottom ?? 0))));
  assert.ok(spare < 40, `a tile has ${spare}px of nothing in it`);
});
