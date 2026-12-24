// @ts-check
/* One record's card, painted as soon as there is something to paint and again when more is known. */
import { escapeHtml, nowEl, stage } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { claimStage, clearCardRows, showNode, spinner } from "./stage.js";
import { EMPTY, extrasOf, merge, saysMore } from "./extras.js";
import { renderCard } from "./card/render.js";
import { trimReview } from "./card/fields.js";
import { loadImage } from "./card/shapes.js";
import { drawHint } from "./hint.js";
import { buildActions, drawCardHint } from "./actions.js";
import { buildLinks, upgradeQobuz } from "./links.js";
import { buildSimilar } from "./similar.js";
import { buildPlayer } from "./player/row.js";
import { load } from "./playing.js";
import { note } from "./log.js";

/** What the lookups get before the card is painted without them. */
const HEAD_START_MS = 250;
const FONT_WAIT_MS = 2000;

/**
 * @typedef {object} Build one card on its way to the screen, and after
 * @property {number} mine
 * @property {any} playing the server's last answer about it
 * @property {boolean} painted
 * @property {Promise<void>} done when there is nothing more to add to it
 */

/** @type {Build | null} */
let latest = null;

/** @param {Build} build */
const isOver = (build) => build !== latest || build.mine !== state.token;

/**
 * Asked again about the record it is already drawing, only the room under the card changes.
 * @param {number} mine @param {any} playing the server's answer about one room
 */
export function buildCard(mine, playing) {
  if (latest && !isOver(latest) && isSameCard(latest.playing, playing)) {
    latest.playing = playing;
    enterRoom(latest);
    return latest.done;
  }
  const build = { mine, playing, painted: false, done: Promise.resolve() };
  latest = build;
  build.done = draw(build);
  return build.done;
}

/** Spotify was told to play something else, and `playing` is that. @param {any} playing */
export function followMusic(playing) {
  if (playing) buildCard(claimStage(), playing);
  else load(false);
}

/** The music stopped, went on, or went to another room. @param {boolean} isPlaying @param {string} room or empty where it was */
export function roomIs(isPlaying, room) {
  if (!latest || isOver(latest)) return;
  const { playing } = latest;
  latest.playing = { ...playing, playing: isPlaying };
  if (room) Object.assign(latest.playing, { source: "Spotify", zone: { ...playing.zone, name: room } });
  describeRoom(latest.playing);
}

/** @param {any} a @param {any} b */
const isSameCard = (a, b) =>
  ["album", "artist", "art", "service"].every((part) => (a[part] || "") === (b[part] || ""));

/** What the room has to say, and whether a suggestion can be queued in it. @param {Build} build */
function enterRoom({ playing, painted }) {
  const zone = playing.zone || {};
  const before = state.queue.zone;
  state.notice = (playing.notices || []).join(" ");
  state.grantNeeded = !!playing.grant;
  state.queue = { zone: zone.canQueue ? zone.uid || "" : "", where: zone.source || "", canPlay: !!zone.canPlay };
  if (painted) {
    describeRoom(playing);
    drawCardHint();
    if (state.queue.zone && state.queue.zone !== before) buildSimilar(state.token, playing.album || "", playing.artist || "");
  } else if (state.notice || state.grantNeeded) {
    drawHint(state.notice);
  }
}

/** @param {Build} build */
async function draw(build) {
  const { album = "", artist = "", art = "" } = build.playing;
  const from = performance.now();
  if (!state.card) spinner("Building the card…");
  enterRoom(build);
  // On its way while the words are looked up.
  loadImage(art);

  const params = new URLSearchParams({ album: album || "", artist: artist || "" });
  // What is already remembered costs nothing. The rest is on other people's servers, and
  // is drawn as it comes: what they have said within a second, and then all of it.
  const [known] = await Promise.all([lookUp("/api/extras?fast=1&" + params), fontReady()]);
  if (isOver(build)) return;
  const soon = known.whole ? known : lookUp("/api/extras?soon=1&" + params);
  let shown = merge(known, await Promise.race([soon, wait(HEAD_START_MS)]) || known);
  if (isOver(build)) return;
  await paint(build, shown);
  const drawn = performance.now();

  const add = async (/** @type {import("./extras.js").Extras} */ more) => {
    const next = merge(shown, more);
    if (!isOver(build) && saysMore(shown, next)) await paint(build, next);
    shown = next;
  };
  await add(await soon);
  if (!shown.whole && !isOver(build)) await add(await lookUp("/api/extras?" + params));
  trace(build, from, drawn);
}

/** @param {Build} build @param {number} from @param {number} drawn */
function trace(build, from, drawn) {
  if (isOver(build)) return;
  const ms = (/** @type {number} */ to) => Math.round(to - from) + " ms";
  note("info", `card "${build.playing.album}": drawn in ${ms(drawn)}, complete in ${ms(performance.now())}`);
}

/** @param {string} url */
async function lookUp(url) {
  try {
    return extrasOf(await getJson(url));
  } catch {
    return EMPTY;
  }
}

/** @param {number} ms @returns {Promise<null>} */
const wait = (ms) => new Promise((resolve) => { setTimeout(() => resolve(null), ms); });

/**
 * The card is measured in this font, so drawing it early would wrap its words
 * in the wrong places. Not waited for past two seconds.
 */
async function fontReady() {
  if (!document.fonts || !document.fonts.load) return;
  const faces = ["400 33px Manrope", "600 26px Manrope", "700 56px Manrope"];
  await Promise.race([
    Promise.all(faces.map((f) => document.fonts.load(f))).catch(() => null),
    wait(FONT_WAIT_MS)
  ]);
}

/** @param {Build} build @param {import("./extras.js").Extras} extras */
async function paint(build, extras) {
  const { mine, playing } = build;
  const album = playing.album || "";
  const artist = playing.artist || "";
  const blob = await renderCard({
    coverUrl: playing.art || "",
    logoUrl: "/icons/duck-tile.png",
    title: album,
    artist,
    releaseRaw: extras.release,
    review: trimReview(extras.bio),
    reviewSource: extras.bioSource,
    genre: extras.genre,
    service: playing.service || ""
  });
  const img = document.createElement("img");
  // As a data url rather than a blob's: iOS copies the picture from a long
  // press only when the image holds it.
  img.src = await dataUrl(blob);
  img.alt = `Share card for ${album || "this record"}${artist ? " by " + artist : ""}`;
  // Ready to be shown, so that one card gives way to the next without a gap.
  await img.decode().catch(() => null);
  if (isOver(build)) return;

  const first = !build.painted;
  if (first && !(state.card && state.card.album === album && state.card.artist === artist)) clearCardRows();
  build.painted = true;
  showNode(img);
  state.card = { blob, album, artist };
  buildActions(state.card);
  buildLinks(extras);
  upgradeQobuz(mine, album, artist);
  if (!first) return;
  stage.scrollTop = 0;
  // What the room has said since is in the build, and clearing the rows forgot it.
  enterRoom(build);
  buildPlayer(mine, build.playing);
  buildSimilar(mine, album, artist);
}

/** @param {Blob} blob @returns {Promise<string>} */
export function dataUrl(blob) {
  return new Promise((resolve, reject) => {
    const r = new FileReader();
    r.onload = () => resolve(String(r.result || ""));
    r.onerror = () => reject(r.error || new Error("the card could not be read"));
    r.readAsDataURL(blob);
  });
}

/** Which room this is and who said so. Under the card, never on it. @param {any} playing */
function describeRoom(playing) {
  const bits = [];
  if (playing.zone && playing.zone.name) {
    bits.push(`${playing.playing ? "Playing in" : "Last played in"} <b>${escapeHtml(playing.zone.name)}</b>`);
  }
  if (playing.source) bits.push("via " + escapeHtml(playing.source));
  if (playing.stream) bits.push("live stream");
  nowEl.innerHTML = bits.join(" · ");
}
