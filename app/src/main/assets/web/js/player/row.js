// @ts-check
/* Spotify's buttons under the card. The server says which there are, and whether there are any. */
import { button, errEl, playerEl, whereEl, zoneSel } from "../dom.js";
import { state } from "../state.js";
import { errorText, getJson, send } from "../net.js";
import { followMusic, roomIs } from "../card-screen.js";
import { save } from "../library/save.js";
import { icon, iconButton } from "./icons.js";
import { askWhere, closeWhere } from "./where.js";

/**
 * @typedef {object} Controls
 * @property {boolean} playing
 * @property {string} device empty while Spotify is active on nothing
 * @property {{ do: "previous" | "play" | "pause" | "next", can: boolean }[]} buttons
 * @property {string | null} [why] there are no buttons
 * @property {string} [uri] where Spotify keeps the album
 * @property {boolean | null} [saved] whether that is in the library, or null when it is not known
 */

/**
 * @typedef {object} Answer to a press: what there is to press now, or a question
 * @property {import("./where.js").Device[]} [choose]
 * @property {boolean} changed another record is on
 * @property {any} card that record, as what the next card is drawn from
 * @property {string} said
 * @property {string | null} selected the room the server remembers now
 */

const NAMES = { previous: "Previous song", play: "Play", pause: "Pause", next: "Next song" };

/** The last press. An answer to one before it is about a moment that has passed. */
let last = 0;

/** The album under the heart. By itself, because an answer to a press does not mention it. */
let album = { uri: "", saved: /** @type {boolean | null} */ (null) };

/** @param {number} mine @param {any} playing what the card on screen was drawn from */
export async function buildPlayer(mine, playing) {
  const params = new URLSearchParams({
    album: playing.album || "", artist: playing.artist || "", service: playing.service || ""
  });
  const press = last;
  let controls;
  try {
    controls = await getJson("/api/spotify/player?" + params);
  } catch {
    controls = { shown: false };
  }
  if (mine !== state.token || press !== last) return;
  album = { uri: controls.uri || "", saved: controls.saved ?? null };
  if (controls.shown) draw(playing, controls);
  else playerEl.replaceChildren();
}

/** @param {any} playing @param {Controls} controls */
function draw(playing, controls) {
  const buttons = controls.buttons.map(({ do: what, can }) => {
    const b = iconButton(what, NAMES[what]);
    b.disabled = !can;
    b.onclick = () => {
      draw(playing, pressed(controls, what));
      tell(playing, controls, "player", { do: what });
    };
    return b;
  });
  playerEl.replaceChildren(...buttons, deviceButton(playing, controls));
  if (album.saved !== null) playerEl.append(heart(playing));
  if (controls.why) {
    const why = document.createElement("p");
    why.className = "links-label";
    why.textContent = controls.why;
    playerEl.append(why);
  }
}

/** Shown at once, and put right by the answer. @param {Controls} controls @param {string} what @returns {Controls} */
function pressed(controls, what) {
  if (what !== "play" && what !== "pause") return controls;
  const other = what === "play" ? "pause" : "play";
  return { ...controls, buttons: controls.buttons.map((b) => b.do === what ? { ...b, do: other } : b) };
}

/** Saves the album, or takes it out again. @param {any} playing */
function heart(playing) {
  const b = iconButton("heart", "");
  const show = (/** @type {boolean} */ saved) => {
    album = { ...album, saved };
    b.setAttribute("aria-pressed", String(saved));
    b.setAttribute("aria-label", saved ? "In your library. Take it out" : "Save to your library");
  };
  show(!!album.saved);
  b.onclick = () => save({ album: playing.album, artist: playing.artist, uri: album.uri }, !album.saved, show);
  return b;
}

/** What it plays on, and the way to have it play on another. @param {any} playing @param {Controls} controls */
function deviceButton(playing, controls) {
  const b = button("on-device", controls.device || "Choose where to play");
  if (controls.device) b.setAttribute("aria-label", `Playing on ${controls.device}. Play on something else`);
  b.prepend(icon("speaker"));
  b.append(icon("more"));
  b.onclick = async () => {
    if (whereEl.childElementCount) return closeWhere();
    const mine = state.token;
    errEl.textContent = "";
    try {
      const { devices } = await getJson("/api/spotify/devices");
      if (mine !== state.token) return;
      askWhere("Play on", devices, (device) => controls.device
        ? tell(playing, controls, "devices", { device })
        : tell(playing, controls, "player", { do: "play", device }));
    } catch (e) {
      if (mine === state.token) errEl.textContent = errorText(e);
    }
  };
  return b;
}

/**
 * @param {any} playing @param {Controls} before what is drawn again when it is refused
 * @param {string} path @param {{ do?: string, device?: string }} what
 */
async function tell(playing, before, path, what) {
  const mine = state.token;
  const press = ++last;
  const isOver = () => mine !== state.token || press !== last;
  errEl.textContent = "";
  try {
    /** @type {Answer & Controls} */
    const answer = await send("/api/spotify/" + path, { ...what, album: playing.album, artist: playing.artist });
    if (isOver()) return;
    if (answer.choose) {
      draw(playing, before);
      askWhere("Where should it play?", answer.choose, (device) => tell(playing, before, path, { ...what, device }));
      return;
    }
    arrived(answer);
    if (answer.changed) return;
    roomIs(answer.playing, what.device ? answer.device : "");
    draw(playing, answer);
  } catch (e) {
    if (isOver()) return;
    draw(playing, before);
    errEl.textContent = errorText(e);
  }
}

/** The picker and the card go where the music went. @param {Answer} answer */
export function arrived(answer) {
  pickRoom(answer);
  if (answer.changed) followMusic(answer.card);
}

/** A room somebody chose is left with the music, and "Whatever's playing" stays what it is. @param {Answer} answer */
export function pickRoom({ selected }) {
  if (!zoneSel.value) return;
  const isThere = [...zoneSel.options].some((o) => o.value === selected);
  zoneSel.value = isThere && selected || "";
}
