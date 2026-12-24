// @ts-check
/* What a tap on a genre or a style does to the focus. */
import assert from "node:assert/strict";
import { test } from "node:test";
import { asQuery, choiceOf, count, dated, everything, inWords, same, stylesChosen, tapped }
  from "../../app/src/main/assets/web/js/focus/choices.js";

/** @typedef {import("../../app/src/main/assets/web/js/focus/choices.js").Focus} Focus */

/** Tap each of these in turn: "alt", or "alt:Shoegaze". @param {...string} taps @returns {Focus} */
const after = (...taps) => taps.reduce((focus, t) => {
  const [key, style] = t.split(":");
  return tapped(focus, key, style);
}, everything());

test("a genre goes from wanted, to left out, to neither", () => {
  assert.deepEqual(after("jazz"), { ...everything(), with: ["jazz"], without: [] });
  assert.deepEqual(after("jazz", "jazz"), { ...everything(), with: [], without: ["jazz"] });
  assert.deepEqual(after("jazz", "jazz", "jazz"), everything());
});

test("a style shows its genre's choice until it has one of its own", () => {
  assert.equal(choiceOf(after("alt"), "alt", "Emo"), "on");
  assert.equal(choiceOf(after("alt", "alt"), "alt", "Emo"), "not");
  assert.equal(choiceOf(after("alt"), "jazz", "Bebop"), "off");
});

test("taking a style out leaves its genre wanted, and a second tap puts it back", () => {
  const focus = after("alt", "alt:Emo");
  assert.deepEqual(focus, { ...everything(), with: ["alt"], without: ["alt:Emo"] });
  assert.equal(choiceOf(focus, "alt"), "on");
  assert.equal(choiceOf(focus, "alt", "Shoegaze"), "on");
  assert.deepEqual(after("alt", "alt:Emo", "alt:Emo"), after("alt"));
});

test("a style can be the exception to a genre that is left out", () => {
  const focus = after("alt", "alt", "alt:Shoegaze");
  assert.deepEqual(focus, { ...everything(), with: ["alt:Shoegaze"], without: ["alt"] });
  assert.deepEqual(after("alt", "alt", "alt:Shoegaze", "alt:Shoegaze"), after("alt", "alt"));
});

test("a style on its own goes from wanted, to left out, to neither", () => {
  assert.deepEqual(after("alt:Emo"), { ...everything(), with: ["alt:Emo"], without: [] });
  assert.deepEqual(after("alt:Emo", "alt:Emo"), { ...everything(), with: [], without: ["alt:Emo"] });
  assert.deepEqual(after("alt:Emo", "alt:Emo", "alt:Emo"), everything());
});

test("a tap on a genre takes its styles with it, and no other genre's", () => {
  const focus = after("alt", "alt:Emo", "jazz:Bebop", "alt", "alt");
  assert.deepEqual(focus, { ...everything(), with: ["jazz:Bebop"], without: [] });
  assert.equal(stylesChosen(focus, "alt"), 0);
  assert.equal(stylesChosen(focus, "jazz"), 1);
});

test("the order things were tapped in does not make another focus", () => {
  assert.ok(same(after("alt", "jazz"), after("jazz", "alt")));
  assert.ok(!same(after("alt"), after("alt", "alt")));
});

test("a focus is named by what is in it, and asked for by its keys", () => {
  const focus = after("jazz", "metal", "metal", "alt:Shoegaze");
  const all = [{ key: "jazz", title: "Jazz", styles: [] }, { key: "metal", title: "Metal", styles: [] }];
  assert.equal(inWords(focus, all), "Jazz, Shoegaze, no Metal");
  assert.equal(asQuery(focus), "with=jazz%2Calt%3AShoegaze&without=metal");
  assert.equal(asQuery(everything()), "");
});

test("the years are kept through a tap on a genre, and are one choice", () => {
  const eighties = dated(dated(after("jazz"), "from", 1980), "to", 2010);
  assert.deepEqual(eighties, { with: ["jazz"], without: [], from: 1980, to: 2010 });
  assert.equal(count(eighties), 2);
  assert.deepEqual(tapped(eighties, "metal"), { ...eighties, with: ["jazz", "metal"] });
  assert.ok(!same(eighties, after("jazz")));
  assert.ok(!same(eighties, dated(eighties, "to", 2000)));
});

test("one end of the years takes the other along rather than pass it", () => {
  const range = dated(dated(everything(), "from", 1980), "to", 1990);
  assert.deepEqual(dated(range, "from", 2000), { ...everything(), from: 2000, to: 2000 });
  assert.deepEqual(dated(range, "to", 1970), { ...everything(), from: 1970, to: 1970 });
  assert.deepEqual(dated(range, "to", 0), { ...everything(), from: 1980 });
});

test("the years are said in words, and asked for by their decades", () => {
  const range = dated(after("jazz"), "from", 1980);
  const words = (/** @type {Focus} */ focus) => inWords(focus, []);
  assert.equal(words(range), "jazz, from the 1980s");
  assert.equal(words(dated(range, "to", 2010)), "jazz, 1980s to 2010s");
  assert.equal(words(dated(range, "to", 1980)), "jazz, 1980s");
  assert.equal(words(dated(everything(), "to", 1990)), "to the 1990s");
  assert.equal(asQuery(dated(range, "to", 2010)), "with=jazz&from=1980&to=2010");
  assert.equal(asQuery(dated(everything(), "to", 1990)), "to=1990");
});
