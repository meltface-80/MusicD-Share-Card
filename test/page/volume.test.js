// @ts-check
/* The volume slider, which goes with the keys of the phone. */
import assert from "node:assert/strict";
import { after, before, test } from "node:test";
import { pause, start } from "./support.js";
import { controls, openOn } from "./spotify-on.js";

/** @type {Awaited<ReturnType<typeof start>>} */
let app;
before(async () => { app = await start(); });
after(() => app.stop());

/** A phone that tells how loud its Spotify is, or `null` where it does not know. @param {number | null} volume */
function keys(volume, follows = true) {
  let have = 7;
  /** @type {(() => void)[]} */
  const waiting = [];
  return {
    /** @param {number | null} to */
    turn(to) {
      volume = to;
      have++;
      for (const go of waiting.splice(0)) go();
    },
    isHeard: () => waiting.length > 0,
    /** @param {string} _ @param {URL} u */
    async answer(_, u) {
      if (u.pathname !== "/api/spotify/volume") return undefined;
      if (u.searchParams.get("have") === String(have)) await new Promise((resolve) => { waiting.push(() => resolve(null)); });
      return { json: { have, follows, volume } };
    }
  };
}

const loud = (/** @type {any} */ page, /** @type {number} */ to) => page.waitForFunction((/** @type {string} */ is) =>
  /** @type {HTMLInputElement} */ (document.querySelector(".loud input")).value === is &&
  document.querySelector(".loud span")?.textContent === is, String(to));
const asked = (/** @type {string} */ what) => app.asked.filter((line) => line.includes(what)).length;

for (const [where, button] of [["the bar", ".mini .volume"], ["Now playing", ".np .volume"]]) {
  test(`opened from ${where}, the slider goes with the keys of the phone`, async () => {
    const phone = keys(57);
    const { page, sent } = await openOn(app, { staysHome: where === "the bar" }, { answer: phone.answer });
    await page.waitForSelector(button);
    app.asked.length = 0;
    await page.click(button);
    await loud(page, 57);
    phone.turn(60);
    await loud(page, 60);
    phone.turn(0);
    await loud(page, 0);
    assert.equal(await page.getAttribute(button, "aria-label"), "Volume: 0");
    assert.equal(asked("spotify/player"), 0, "and Spotify is not asked");
    assert.deepEqual(sent, [], "nor told");
  });
}

test("a slider under a finger stays there, and what it is let go at is told", async () => {
  const phone = keys(40);
  const { page, sent } = await openOn(app, { press: (/** @type {any} */ { to }) => controls(true, { volume: Number(to) }) },
    { answer: phone.answer });
  await page.click(".np .volume");
  await loud(page, 40);
  const box = await page.locator(".loud input").boundingBox();
  const y = box.y + box.height / 2;
  await page.mouse.move(box.x + box.width * .4, y);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width * .8, y, { steps: 4 });
  const under = await page.inputValue(".loud input");
  assert.ok(Number(under) > 70);
  phone.turn(44);
  await pause(200);
  assert.equal(await page.inputValue(".loud input"), under);
  await page.mouse.up();
  await page.waitForSelector(`.np .volume[aria-label="Volume: ${under}"]`);
  assert.deepEqual(sent.map(([, { do: what, to }]) => [what, to]), [["volume", under]]);
  phone.turn(52);
  await loud(page, 52);
});

test("where the phone does not know, Spotify is asked once how loud it is by now", async () => {
  for (const phone of [keys(null), keys(null, false)]) {
    const { page, said } = await openOn(app, {}, { answer: phone.answer });
    await page.waitForSelector(".np .volume");
    app.asked.length = 0;
    said.first = controls(true, { volume: 71 });
    await page.click(".np .volume");
    await loud(page, 71);
    phone.turn(null);
    await pause(200);
    assert.equal(asked("spotify/player"), 1);
  }
});

test("nothing is waited for once it is closed", async () => {
  const phone = keys(57);
  const { page } = await openOn(app, {}, { answer: phone.answer });
  await page.click(".np .volume");
  await loud(page, 57);
  while (!phone.isHeard()) await pause(10);
  const dropped = page.waitForEvent("requestfailed", (/** @type {any} */ r) => r.url().includes("/api/spotify/volume"));
  await page.keyboard.press("Escape");
  await dropped;
  app.asked.length = 0;
  phone.turn(70);
  await pause(200);
  assert.equal(asked("spotify/volume"), 0);
  await page.click(".np .volume");
  await loud(page, 70);
});
