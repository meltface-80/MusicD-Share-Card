// @ts-check
import assert from "node:assert/strict";
import { test } from "node:test";
import { going, nowOn, on } from "../../app/src/main/assets/web/js/now/on.js";

const CONTROLS = { playing: true, device: "FiiO R7", buttons: [], sets: [], track: "Goo", atMs: 10_000, lengthMs: 60_000,
  shuffle: false, repeat: "off", volume: null, nextMs: 52_000 };

test("the same controls a moment later are as much nearer to the end of the song", (t) => {
  t.mock.timers.enable({ apis: ["Date"], now: 1_000_000 });
  nowOn({ controls: CONTROLS });
  t.mock.timers.setTime(1_020_000);
  const { atMs, nextMs } = going(CONTROLS);
  assert.deepEqual([atMs, nextMs], [30_000, 32_000]);
  t.mock.timers.setTime(1_090_000);
  assert.equal(going(CONTROLS).nextMs, 0, "a time that has passed is now");
  assert.equal(going({ ...CONTROLS, nextMs: null }).nextMs, null, "and never stays never");
  nowOn({ controls: null });
  assert.equal(on.controls, null);
});
