// @ts-check
/* One record's card, painted as soon as there is something to paint and again when more is known. */
import { escapeHtml, nowEl, stage } from "./dom.js";
import { state } from "./state.js";
import { getJson } from "./net.js";
import { showNode, spinner } from "./stage.js";
import { EMPTY, extrasOf, merge, saysMore } from "./extras.js";
import { renderCard } from "./card/render.js";
import { trimReview } from "./card/fields.js";
import { drawHint } from "./hint.js";
import { buildActions } from "./actions.js";
import { buildLinks, upgradeQobuz } from "./links.js";
import { buildSimilar } from "./similar.js";

/** What the lookups get before the card is painted without them. */
const HEAD_START_MS = 700;
const FONT_WAIT_MS = 2000;

/** @param {number} mine @param {any} playing the server's answer about one room */
export async function buildCard(mine, playing) {
  state.notice = (playing.notices || []).join(" ");
  state.grantNeeded = !!playing.grant;
  if (state.notice || state.grantNeeded) drawHint(state.notice);
  spinner("Building the card…");
  const zone = playing.zone || {};
  state.queue = { zone: zone.canQueue ? zone.uid || "" : "", where: zone.source || "" };
  await fontReady();
  if (mine !== state.token) return;

  const params = new URLSearchParams({ album: playing.album || "", artist: playing.artist || "" });
  // What is already remembered costs nothing; the rest is up to three requests
  // to other people's servers, so it is not waited for to the end.
  const known = await lookUp("/api/extras?fast=1&" + params);
  if (mine !== state.token) return;
  if (known.release && known.bio && known.genres.length) {
    await paint(mine, playing, known);
    return;
  }
  const rest = lookUp("/api/extras?" + params);
  const early = await Promise.race([rest, wait(HEAD_START_MS)]);
  if (mine !== state.token) return;
  const painted = early ? merge(known, early) : known;
  await paint(mine, playing, painted);
  const full = merge(painted, await rest);
  if (mine === state.token && saysMore(painted, full)) await paint(mine, playing, full);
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

/** @param {number} mine @param {any} playing @param {import("./extras.js").Extras} extras */
async function paint(mine, playing, extras) {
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
    genres: extras.genres,
    score: extras.score,
    bestNewMusic: extras.isBestNewMusic,
    service: playing.service || ""
  });
  // As a data url rather than a blob's: iOS copies the picture from a long
  // press only when the image holds it.
  const url = await dataUrl(blob);
  if (mine !== state.token) return;

  const img = document.createElement("img");
  img.src = url;
  img.alt = `Share card for ${album || "this record"}${artist ? " by " + artist : ""}`;
  showNode(img);
  stage.scrollTop = 0;
  state.card = { blob, album, artist };
  describeRoom(playing);
  buildActions(state.card);
  buildLinks(extras);
  upgradeQobuz(mine, album, artist);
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
