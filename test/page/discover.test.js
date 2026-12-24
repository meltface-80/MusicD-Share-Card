// @ts-check
/* Discover: the wall of sleeves, one record, and the app it opens in. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { cutOff, onPhone, pause, PICKS, start } from "./support.js";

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

/** From a record, by its own button. @param {any} page @param {string[]} apps tapped in this order */
async function choose(page, ...apps) {
  await page.click("#actions >> text=/^(Choose your music app|Change apps)$/");
  for (const id of apps) await page.click(`[data-app=${id}]`);
  await page.click("#set-back");
  await page.waitForSelector(".newone");
}

/** The apps with a tick to be seen. @param {any} page @returns {Promise<string[]>} */
const ticked = (page) => page.$$eval("[data-app] > .set-tick", (/** @type {Element[]} */ all) =>
  all.filter((tick) => getComputedStyle(tick).visibility === "visible")
    .map((tick) => tick.parentElement?.dataset.app));

test("a record asks once which app to open in, and then leads with it", async () => {
  const page = await app.open(house);
  await openRecord(page);
  assert.equal(await lead(page).textContent(), "Choose your music app");
  assert.equal(await page.locator("a.preferred").count(), 0, "nothing is ticked before anything is chosen");
  await choose(page, "tidal");
  await page.waitForSelector("text=Find on TIDAL");
  assert.equal(await lead(page).getAttribute("href"), "https://tidal.example/search",
    "though TIDAL is switched off for the cards");
  await page.waitForSelector("text=Wikipedia");
  assert.deepEqual(await cutOff(page), []);
});

test("Qobuz opens the album and not its shop's search", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await choose(page, "qobuz");
  await page.waitForSelector('#actions a.primary[href="https://open.qobuz.com/album/abc"]');
  assert.ok(app.asked.some((a) => a.includes("/api/qobuz") && a.includes("picked=1")));
  await page.waitForSelector("text=Wikipedia");
  await page.waitForSelector('#links a[data-service=qobuz][href="https://open.qobuz.com/album/abc"]');
  assert.equal(await page.textContent("a.preferred"), "Qobuz");
});

test("two apps can be chosen, and a record has a button for each", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await choose(page, "spotify", "tidal");
  await page.waitForSelector("text=Find on TIDAL");
  assert.deepEqual(await page.$$eval("#actions > .primary", (/** @type {HTMLAnchorElement[]} */ all) =>
    all.map((a) => [a.textContent, a.href])),
  [["Find on Spotify", "https://spotify.example/search"], ["Find on TIDAL", "https://tidal.example/search"]]);
  const tops = await page.$$eval("#actions > *", (/** @type {Element[]} */ all) =>
    all.map((b) => b.getBoundingClientRect().top));
  assert.ok(tops[0] === tops[1] && tops[1] < tops[2] && tops[2] === tops[3], "two rows of two: " + tops);
  await page.waitForSelector("text=Wikipedia");
  assert.deepEqual(await page.$$eval("a.preferred", (/** @type {Element[]} */ all) => all.map((a) => a.textContent)),
    ["Spotify"], "TIDAL has no chip here");
  assert.deepEqual(await cutOff(page), []);
});

test("a third app is refused with the reason, and one can be taken off for it", async () => {
  const page = await app.open(house);
  await page.waitForSelector("#stage > img");
  await page.click("#settings");
  await page.click("#settings-app");
  await page.waitForSelector("[data-app]");
  const first = () => page.textContent("#app-first");
  assert.match(await first(), /open in Spotify/, "which is where they go until somebody chooses");
  const height = () => page.$eval("[data-app=qobuz]", (/** @type {Element} */ row) => row.getBoundingClientRect().height);
  const tall = await height();
  await page.click("[data-app=qobuz]");
  await page.click("[data-app=roon]");
  await page.click("[data-app=tidal]");
  assert.deepEqual(await ticked(page), ["qobuz", "roon"]);
  assert.match(await page.textContent("#err"), /Two at most/);
  assert.match(await first(), /open in Qobuz/);
  assert.equal(await height(), tall, "a row does not move the next one when it is chosen");
  await page.click("[data-app=qobuz]");
  assert.equal(await page.textContent("#err"), "");
  assert.match(await first(), /open in Spotify/, "Roon has no link for a suggestion");
  await page.click("[data-app=tidal]");
  await page.reload();
  await page.waitForSelector("#stage > img");
  await page.click("#settings");
  await page.click("#settings-app");
  await page.waitForSelector("[data-app]");
  assert.deepEqual(await ticked(page), ["tidal", "roon"], "kept on this device");
});

test("holding a chip puts it first and keeps the other app", async () => {
  const page = await app.open({ ...house, on: ["spotify", "qobuz", "tidal"] });
  await openRecord(page);
  await choose(page, "spotify", "qobuz");
  await page.waitForSelector("text=Wikipedia");
  const buttons = () => page.$$eval("#actions > .primary", (/** @type {Element[]} */ all) => all.map((a) => a.textContent));
  const hold = (/** @type {string} */ id) => page.dispatchEvent(`#links a[data-service=${id}]`, "contextmenu");
  await hold("qobuz");
  assert.deepEqual(await buttons(), ["Find on Qobuz", "Find on Spotify"], "the two change places");
  assert.equal(await page.locator("a.preferred").count(), 2);
  await hold("tidal");
  assert.deepEqual(await buttons(), ["Find on TIDAL", "Find on Spotify"], "a new one takes the first one's place");
});

test("Roon is opened with the names, and says so when it is not there", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await choose(page, "roon");
  await page.click("text=Open Roon");
  assert.deepEqual(await page.evaluate(() => /** @type {any} */ (window).calls), ["roon Ty Segall|Love Rudiments 1"]);
  assert.match(await page.textContent("#hint"), /copied/);
  await page.evaluate(() => { /** @type {any} */ (window).roonThere = false; });
  await page.click("text=Open Roon");
  assert.match(await page.textContent("#err"), /Roon/);
});

/** The apps offered in Settings. @param {any} page */
async function offered(page) {
  await page.waitForSelector("#stage > img");
  await page.click("#settings");
  await page.click("#settings-app");
  await page.waitForSelector("[data-app]");
  return page.$$eval("[data-app]", (/** @type {HTMLElement[]} */ all) => all.map((row) => row.dataset.app));
}

test("only the apps on the phone are offered, and one that has gone leaves room for another", async () => {
  const noRoon = () => {
    /** @type {any} */ (window).roonHere = false;
    localStorage.setItem("sharecard.preferredService", "tidal,roon");
  };
  const page = await app.open({ ...house, apps: ["qobuz", "spotify"] }, { before: noRoon });
  assert.deepEqual(await offered(page), ["qobuz", "spotify"]);
  assert.deepEqual(await ticked(page), []);
  await page.click("[data-app=qobuz]");
  await page.click("[data-app=spotify]");
  assert.deepEqual(await ticked(page), ["qobuz", "spotify"]);
  assert.deepEqual(await offered(await app.open(house)), ["qobuz", "tidal", "spotify", "roon"]);
});

test("a choice is not forgotten because the server did not answer", async () => {
  const page = await app.open({ ...house, answer: (_, u) => u.pathname === "/api/settings" ? { json: {}, status: 500 } : undefined },
    { before: () => localStorage.setItem("sharecard.preferredService", "tidal,qobuz") });
  assert.deepEqual(await offered(page), ["roon"]);
  assert.equal(await page.evaluate(() => localStorage.getItem("sharecard.preferredService")), "tidal,qobuz");
});

test("the review a record came from is linked under its publisher's name", async () => {
  const page = await app.open(house);
  await openRecord(page);
  await page.waitForSelector("text=Wikipedia");
  const chips = await page.$$eval("#links .links-review", (/** @type {HTMLAnchorElement[]} */ all) =>
    all.map((a) => [a.textContent, a.href]));
  assert.deepEqual(chips, [["NME review", "https://www.nme.com/r"], ["Wikipedia", "https://en.wikipedia.org/x"]]);
});

test("going back does not look again, and Refresh does without leaving", async () => {
  const page = await app.open(house);
  await openRecord(page);
  app.asked.length = 0;
  await page.click("text=Back to Discover");
  await page.waitForSelector(".newtile");
  assert.deepEqual(app.asked.filter((a) => a.includes("/api/new")), ["GET /api/new?have=0"]);
  await page.click(".focus-pill.again");
  await pause(300);
  assert.ok(app.asked.includes("GET /api/new?refresh=1&have=0"));
  assert.ok(!app.asked.some((a) => a.includes("/api/now-playing") || a.includes("/api/zones")), app.asked.join("\n"));
  assert.ok(await page.isVisible(".newgrid"));
  assert.ok(!(await page.isVisible("#links")), "nothing of the card is left under it");
});

test("sleeves are shown as they are found, and stay where they are", async () => {
  const picks = PICKS.map((pick) => ({ ...pick, artist: "Act of " + pick.album }));
  /** @type {any} */
  let last = { picks, more: false };
  const answer = async (/** @type {any} */ _, /** @type {URL} */ u) => {
    if (u.pathname !== "/api/new") return undefined;
    const have = Number(u.searchParams.get("have"));
    if (have) await pause(500);
    return { json: have < 6 ? { picks: picks.slice(0, have + 3), more: true } : last };
  };
  const page = await app.open({ ...house, answer });
  await page.click("#tab-new");
  await page.waitForSelector(".newtile >> nth=2");
  assert.ok(await page.isVisible("text=Looking for music…"), "it says that there is more to come");
  await page.evaluate(() => { document.querySelectorAll(".newtile")[1].id = "there"; });
  await page.waitForSelector(".newtile >> nth=8");
  await page.waitForSelector(".spinner", { state: "detached" });
  assert.deepEqual(app.asked.filter((a) => a.includes("/api/new")),
    ["GET /api/new?have=0", "GET /api/new?have=3", "GET /api/new?have=6"]);
  assert.equal(await page.locator(".newtile").count(), 9);
  assert.equal(await page.locator(".newtile >> nth=1").getAttribute("id"), "there", "it was not drawn again");

  last = { picks: picks.slice(2), more: false, notice: "Some of this could not be looked up." };
  await page.click("#tab-new");
  await page.waitForSelector(".newwall-note");
  assert.equal(await page.locator(".newtile").count(), 7, "an answer about something else takes its place");
  assert.ok((await page.textContent(".newtile"))?.includes(picks[2].album));
  assert.deepEqual(await cutOff(page), []);
});

test("a record opened while others are being looked for is left alone", async () => {
  const answer = async (/** @type {any} */ _, /** @type {URL} */ u) => {
    if (u.pathname !== "/api/new") return undefined;
    if (u.searchParams.get("have") === "0") return { json: { picks: PICKS.slice(0, 3), more: true } };
    await pause(400);
    return { json: { picks: PICKS, more: true } };
  };
  const page = await app.open({ ...house, answer });
  await openRecord(page);
  await pause(900);
  assert.ok(await page.isVisible(".newone"));
  assert.equal(app.asked.filter((a) => a.includes("/api/new")).length, 2, "and nothing more is asked for");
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
