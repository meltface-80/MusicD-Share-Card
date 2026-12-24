// @ts-check

const MAX_SENTENCES = 10;
const MAX_CHARS = 1400;

/**
 * A review as the card carries it: ten sentences and 1,400 characters at most,
 * cut at a word with "…".
 * @param {string | null | undefined} text
 */
export function trimReview(text) {
  let t = String(text || "").trim();
  const sentences = t.match(/[^.!?]+[.!?]+/g);
  if (sentences && sentences.length > MAX_SENTENCES) {
    t = sentences.slice(0, MAX_SENTENCES).join(" ").trim();
  }
  if (t.length > MAX_CHARS) t = t.slice(0, MAX_CHARS - 2).replace(/\s+\S*$/, "") + "…";
  return t;
}
