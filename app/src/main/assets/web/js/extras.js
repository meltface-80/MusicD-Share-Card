// @ts-check
/* What the lookups found about a record: its date, write-up and links. */
import { getJson } from "./net.js";

/**
 * @typedef {{ service?: string, name: string, url: string, queue?: string }} Link `queue` is where a tap adds the record
 * @typedef {object} Extras
 * @property {string} release
 * @property {string} bio
 * @property {string} bioSource
 * @property {string} bioUrl
 * @property {string} genre
 * @property {{ url: string, name: string }} [review] where the record was found, for one from Discover
 * @property {Link[]} links
 * @property {Link[]} preferred the services this device chose, asked for by name
 * @property {boolean} whole nothing more is to be found by asking again
 */

/** @type {Extras} */
export const EMPTY = {
  release: "", bio: "", bioSource: "", bioUrl: "", genre: "",
  links: [], preferred: [], whole: false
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
    genre: answer.genre || "",
    links: list(answer.links).filter((l) => l && l.url && l.name),
    preferred: list(answer.preferred).filter((l) => l && l.url && l.name),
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
    genre: b.genre || a.genre,
    links: b.links.length ? b.links : a.links,
    preferred: b.preferred.length ? b.preferred : a.preferred,
    whole: b.whole || a.whole
  };
}

/** Whether `next` would change the card or the links under it. @param {Extras} was @param {Extras} next */
export function saysMore(was, next) {
  const shown = (/** @type {Extras} */ e) =>
    JSON.stringify([e.release, e.bio, e.genre, e.bioUrl]);
  return shown(was) !== shown(next);
}

/** @param {string} query what is asked, with the record in it @returns {Promise<Extras>} nothing found where nobody answers */
export async function lookUp(query) {
  try {
    return extrasOf(await getJson("/api/extras?" + query));
  } catch {
    return EMPTY;
  }
}

/**
 * The year and the kind of music, as one line. What is remembered first, and then what is found.
 * @param {{ album?: string, artist?: string }} record @param {(line: string) => void} say
 */
export async function recordFacts({ album, artist }, say) {
  const params = new URLSearchParams({ album: album || "", artist: artist || "" });
  const line = (/** @type {Extras} */ e) => [e.release.slice(0, 4), e.genre].filter(Boolean).join(" · ");
  const known = await lookUp("fast=1&" + params);
  say(line(known));
  if (!known.whole) say(line(merge(known, await lookUp(String(params)))));
}
