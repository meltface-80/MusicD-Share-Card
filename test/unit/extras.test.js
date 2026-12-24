// @ts-check
import assert from "node:assert/strict";
import { test } from "node:test";
import { EMPTY, extrasOf, merge, saysMore } from "../../app/src/main/assets/web/js/extras.js";

test("a later lookup that found nothing takes nothing away", () => {
  const first = extrasOf({ release: "1991", bio: "An album.", genres: ["Rock"], score: 9.4,
    links: [{ name: "Qobuz", url: "https://q" }] });
  assert.deepEqual(merge(first, EMPTY), first);
  assert.equal(merge(first, extrasOf({ release: "1991-09-23" })).release, "1991-09-23");
  assert.equal(merge(first, extrasOf({ score: 0 })).score, 0);
});

test("an answer missing half its fields is still one", () => {
  assert.deepEqual(extrasOf(null), EMPTY);
  assert.deepEqual(extrasOf({ links: [{ name: "Qobuz" }, null], score: "9" }), EMPTY);
});

test("the card is drawn again only for something that shows on it", () => {
  const one = extrasOf({ bio: "An album." });
  assert.equal(saysMore(one, { ...one, links: [{ name: "Qobuz", url: "https://q" }] }), false);
  assert.equal(saysMore(one, { ...one, genres: ["Rock"] }), true);
});
