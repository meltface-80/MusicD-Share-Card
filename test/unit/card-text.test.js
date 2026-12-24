// @ts-check
import assert from "node:assert/strict";
import { test } from "node:test";
import { trimReview } from "../../app/src/main/assets/web/js/card/fields.js";
import { fitText, formatReleaseDate, wrapText } from "../../app/src/main/assets/web/js/card/text.js";
import { FLOOR, WORST_GROUND, contrast } from "../../tools/check-sharecard.js";

test("a date says as much as is known of it", () => {
  assert.equal(formatReleaseDate("1991-09-23"), "23 Sep 1991");
  assert.equal(formatReleaseDate("1991-09"), "Sep 1991");
  assert.equal(formatReleaseDate("1991"), "1991");
});

test("a long write-up is cut at a word, and a short one is left alone", () => {
  assert.equal(trimReview(" An album. "), "An album.");
  assert.equal(trimReview("One. ".repeat(12)), "One.  ".repeat(10).trim());
  const long = trimReview("word ".repeat(400));
  assert.ok(long.length <= 1400 && long.endsWith("word…"), long.slice(-20));
  assert.equal(trimReview(null), "");
});

test("words wrap where they fit, and only the last line is cut", () => {
  const ctx = /** @type {CanvasRenderingContext2D} */ (/** @type {unknown} */ (
    { measureText: (/** @type {string} */ s) => ({ width: s.length }) }));
  assert.deepEqual(wrapText(ctx, "one two three", 7, 3), { lines: ["one two", "three"], overflow: false });
  const cut = fitText(ctx, "one two three four five", 7, 2, 400, [20], 1.2);
  assert.equal(cut.lines.length, 2);
  assert.equal(cut.lines[0], "one two");
  assert.ok(cut.lines[1].endsWith("…"), cut.lines[1]);
});

test("faint ink is told from readable ink", () => {
  assert.ok(contrast("#ffffff", WORST_GROUND) > FLOOR);
  assert.ok(contrast("#8a9099", WORST_GROUND) < FLOOR);
  assert.equal(Math.round(contrast("#ffffff", [0, 0, 0])), 21);
});
