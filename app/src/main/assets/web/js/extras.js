// @ts-check
/* What the lookups found about a record: its date, write-up, score and links. */

/**
 * @typedef {{ service?: string, name: string, url: string }} Link
 * @typedef {object} Extras
 * @property {string} release
 * @property {string} bio
 * @property {string} bioSource
 * @property {string} bioUrl
 * @property {string[]} genres
 * @property {number | null} score
 * @property {boolean} isBestNewMusic
 * @property {string} reviewUrl
 * @property {string} [reviewName] whose review it is, where that is known
 * @property {Link[]} reading
 * @property {Link[]} links
 * @property {Link | null} preferred
 * @property {boolean} whole nothing more is to be found by asking again
 */

/** @type {Extras} */
export const EMPTY = {
  release: "", bio: "", bioSource: "", bioUrl: "", genres: [], score: null,
  isBestNewMusic: false, reviewUrl: "", reading: [], links: [], preferred: null, whole: false
};

/** @param {any} j @returns {Extras} */
export function extrasOf(j) {
  const answer = j || {};
  const list = (/** @type {unknown} */ v) => Array.isArray(v) ? v : [];
  return {
    release: answer.release ? String(answer.release) : "",
    bio: answer.bio || "",
    bioSource: answer.bioSource || "",
    bioUrl: answer.bioUrl || "",
    genres: list(answer.genres).map(String),
    score: typeof answer.score === "number" ? answer.score : null,
    isBestNewMusic: !!answer.isBestNewMusic,
    reviewUrl: answer.reviewUrl || "",
    reading: list(answer.reading).filter((r) => r && r.url && r.name),
    links: list(answer.links).filter((l) => l && l.url && l.name),
    preferred: answer.preferred || null,
    whole: !!answer.whole
  };
}

/**
 * The later answer over the earlier one. A lookup that found nothing this time
 * never takes away what is already on the card.
 * @param {Extras} a @param {Extras} b @returns {Extras}
 */
export function merge(a, b) {
  return {
    release: b.release || a.release,
    bio: b.bio || a.bio,
    bioSource: b.bioSource || a.bioSource,
    bioUrl: b.bioUrl || a.bioUrl,
    genres: b.genres.length ? b.genres : a.genres,
    score: b.score ?? a.score,
    isBestNewMusic: b.isBestNewMusic || a.isBestNewMusic,
    reviewUrl: b.reviewUrl || a.reviewUrl,
    reading: b.reading.length ? b.reading : a.reading,
    links: b.links.length ? b.links : a.links,
    preferred: b.preferred || a.preferred,
    whole: b.whole || a.whole
  };
}

/** Whether `next` would change the card or the links under it. @param {Extras} was @param {Extras} next */
export function saysMore(was, next) {
  const shown = (/** @type {Extras} */ e) =>
    JSON.stringify([e.release, e.bio, e.score, e.genres, e.reviewUrl, e.bioUrl]);
  return shown(was) !== shown(next);
}
