// @ts-check
/* What is pressed on Spotify: its buttons, its dials, and the player it goes to. */
import { errEl, zoneSel } from "../dom.js";
import { errorText, getJson, send } from "../net.js";
import { save } from "../library/save.js";
import { askControls, isLastTurn, nextTurn } from "./ask.js";
import { look } from "./follow.js";
import { going, isRecord, nowOn, on } from "./on.js";
import { askWhere } from "./where.js";

/**
 * @typedef {import("./on.js").Controls} Controls
 * @typedef {object} Told an answer to a press: what there is to press now, or a question
 * @property {import("./where.js").Device[]} [choose]
 * @property {boolean} changed another record is on
 * @property {any} card that record, as the server says what is playing, or null where it does not know
 * @property {string} said
 * @property {string | null} selected the room the server remembers now
 *
 * @typedef {Told & Controls} Answer
 * @typedef {{ do?: string, to?: string, device?: string, was?: string[], at?: number }} What
 */

/** @param {import("./on.js").Press} what */
export function press(what) {
  if (!on.controls) return;
  tell("player", { do: what }, what === "play" || what === "pause" ? going(on.controls, what === "play") : {});
}

/** @param {import("./on.js").Dial} dial @param {string} to @param {Partial<Controls>} seen what it is then */
export const turnTo = (dial, to, seen) => tell("player", { do: dial, to }, seen);

/** Goes to the song that is `at` that place among those somebody `was` shown. @param {string[]} was @param {number} at */
export const goTo = (was, at) => tell("go-to", { was, at }, {});

/** Which players there are is asked when somebody wants to know: Spotify changes their addresses. */
export async function choosePlayer() {
  errEl.textContent = "";
  try {
    const { devices } = await getJson("/api/spotify/devices");
    askWhere("Play on", devices, (device) => on.controls?.device
      ? tell("devices", { device }, {})
      : tell("player", { do: "play", device }, {}));
  } catch (e) {
    errEl.textContent = errorText(e);
  }
}

/** Saves the album that is on, or takes it out again. */
export function saveOrNot() {
  if (!on.controls) return;
  const { uri, saved: isSaved } = on.controls;
  save({ album: on.playing.album, artist: on.playing.artist, uri }, !isSaved, (saved) => {
    if (on.controls && on.controls.uri === uri) nowOn({ controls: { ...going(on.controls), saved } });
  });
}

/** A question was let go for a press, and whether the album is saved is only in the answer to that. */
let isOwed = false;

/**
 * Shown at once, and put right by the answer. With several presses only the last answer counts: one
 * to a press before it is about a moment that has passed.
 * @param {string} path @param {What} what @param {Partial<Controls>} seen
 */
async function tell(path, what, seen) {
  if (!on.controls) return;
  const { playing } = on;
  const mine = nextTurn();
  const before = going(on.controls);
  const undo = () => nowOn({ controls: before, isPressing: false });
  isOwed = isOwed || on.isAsking;
  errEl.textContent = "";
  nowOn({ controls: { ...before, ...seen }, isAsking: false, isPressing: true });
  try {
    /** @type {Answer} */
    const answer = await send("/api/spotify/" + path, { ...what, album: playing.album, artist: playing.artist });
    if (!isLastTurn(mine)) return;
    if (!answer.choose) {
      arrived(answer);
      if (isOwed) askControls();
      isOwed = false;
      return;
    }
    undo();
    askWhere("Where should it play?", answer.choose, (device) => tell(path, { ...what, device }, seen));
  } catch (e) {
    if (!isLastTurn(mine)) return;
    undo();
    errEl.textContent = errorText(e);
  }
}

/** What Spotify was told to do is done, from here or from a record's own screen. @param {Answer} answer */
export function arrived(answer) {
  // An answer to a question from before it would be the old one.
  nextTurn();
  pickRoom(answer);
  if (!answer.changed && isRecord(on.playing)) {
    const { uri, saved } = on.controls || {};
    nowOn({ controls: { ...answer, uri, saved }, isAsking: false, isPressing: false });
    return;
  }
  nowOn({ controls: null, isAsking: false, isPressing: false, ...(answer.card ? { playing: answer.card } : {}) });
  // With what can be pressed comes whether the new album is saved, which an answer to a press does not say.
  if (answer.card) askControls();
  else look();
}

/** A room somebody chose is left with the music, and "Whatever's playing" stays what it is. @param {Answer} answer */
function pickRoom({ selected }) {
  if (!zoneSel.value) return;
  const isThere = [...zoneSel.options].some((o) => o.value === selected);
  zoneSel.value = isThere && selected || "";
}
