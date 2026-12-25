// @ts-check
/* Asking what is on: this phone first, then the rooms, and what Spotify has to say about it. */
import { zoneSel, zoneWrap } from "../dom.js";
import { state } from "../state.js";
import { getJson, isAborted } from "../net.js";
import { hasPlayer } from "../library/tab.js";
import { going, isRecord, isSameRecord, nowOn, on } from "./on.js";

/**
 * Asks what is playing until the server says that an answer is the last word: first this phone,
 * which needs no network, then the rooms known now, then all there are once the house has been
 * searched. Each answer is shown as it comes, and `show` says null when nobody is waiting any more.
 * @param {boolean} force @param {RequestInit} signal
 * @param {(playing: any) => Promise<void> | null} show
 * @param {boolean} [isItself] nobody has pressed anything
 */
export async function answers(force, signal, show, isItself = false) {
  let isAsked = false;
  const tell = (/** @type {any} */ playing) => {
    // Where Spotify is paused stays on the screen, unless something plays elsewhere.
    const isLess = isItself && !!on.controls && !(isRecord(playing) && playing.playing);
    // Nothing yet is not nothing: the next answer may have more to say.
    if (!isLess && (isRecord(playing) || playing.settled !== false)) isAsked = hear(playing, isAsked, isItself);
    return show(playing);
  };
  const here = zoneSel.value ? { settled: false } : await askHere(signal);
  let shown = tell(here);
  const rooms = showRooms(force, signal);
  // A page that has just opened starts from the room the server remembers.
  if (!force) await rooms;
  let more = here.settled ? null : force ? "refresh" : "now";
  while (shown && more) {
    const params = new URLSearchParams();
    if (zoneSel.value) params.set("zone", zoneSel.value);
    if (more !== "now") params.set(more, "1");
    const playing = await getJson("/api/now-playing?" + params, signal);
    shown = tell(playing);
    more = playing.settled === false && more !== "found" ? "found" : null;
  }
  await shown;
}

/**
 * @param {any} playing @param {boolean} isAsked whether Spotify has been asked in this look
 * @param {boolean} isItself
 * @returns {boolean} whether it has now
 */
function hear(playing, isAsked, isItself) {
  const isSame = isSameRecord(on.playing, playing);
  if (!isRecord(playing)) nextTurn();
  nowOn(isSame ? { playing } : { playing, controls: null, isAsking: false });
  if (isRecord(playing) && !(isSame && isAsked)) askControls({ isItself });
  return isRecord(playing);
}

/** Which question about the controls is the last one. A press makes an answer to an earlier one old. */
let turn = 0;

export const nextTurn = () => ++turn;

/** @param {number} mine */
export const isLastTurn = (mine) => mine === turn;

/**
 * What Spotify would do for the record that is on. What this phone has just told of is waited for,
 * because Spotify may be a moment behind it. Where nobody has pressed anything the server may say
 * that it did not look, and then all stays as it is.
 * @param {{ track?: string, playing?: boolean, isItself?: boolean }} [told]
 * @returns {Promise<boolean | null>} whether there is anything, or null where nobody looked
 */
export async function askControls({ track, playing, isItself = false } = {}) {
  if (!hasPlayer() || !isRecord(on.playing)) return false;
  if (on.isPressing) return true;
  const mine = nextTurn();
  const { album, artist, service } = on.playing;
  const params = new URLSearchParams({ album: album || "", artist: artist || "", service: service || "" });
  if (track) params.set("heard", track);
  if (playing !== undefined) params.set("playing", playing ? "1" : "0");
  if (isItself) {
    params.set("itself", "1");
    params.set("uri", on.controls?.uri || "");
    if (zoneSel.value) params.set("zone", zoneSel.value);
  }
  nowOn({ isAsking: true });
  let answer;
  try {
    answer = await getJson("/api/spotify/player?" + params);
  } catch {
    answer = isItself ? { looked: false, nextMs: null } : { shown: false };
  }
  if (!isLastTurn(mine)) return true;
  if (answer.looked === false) {
    nowOn({ controls: on.controls && { ...going(on.controls), nextMs: answer.nextMs }, isAsking: false });
    return null;
  }
  const { card, ...controls } = answer;
  nowOn({
    controls: controls.shown ? { saved: on.controls?.saved, ...controls } : null, isAsking: false,
    ...(card ? { playing: card } : {})
  });
  return controls.shown;
}

/** What this phone is playing; an app too old to be asked answers with nothing. @param {RequestInit} signal */
export async function askHere(signal) {
  try {
    return await getJson("/api/now-playing?here=1", signal);
  } catch (e) {
    if (isAborted(e)) throw e;
    return { settled: false };
  }
}

/** The rooms known now, and later those that a search still going finds. @param {boolean} force @param {RequestInit} signal */
async function showRooms(force, signal) {
  if ((await listRooms(force ? "?refresh=1" : "", signal))?.searching) listRooms("?found=1", signal);
}

/** @param {string} query @param {RequestInit} signal */
async function listRooms(query, signal) {
  let data;
  try {
    data = await getJson("/api/zones" + query, signal);
  } catch {
    return null;
  }
  fillPicker(data);
  return data;
}

/** @param {any} data */
function fillPicker(data) {
  /** @type {import("../state.js").Zone[]} */
  const zones = data.zones || [];
  zoneWrap.classList.toggle("hidden", zones.length < 2);
  if (zones.length < 2) return;
  // Changed only when the rooms are others, or it would close under somebody's finger.
  const names = JSON.stringify(zones);
  if (zoneSel.dataset.rooms === names) return;
  zoneSel.dataset.rooms = names;

  // The server's remembered room is only a start for a page nobody has touched:
  // an empty picker is also how "Whatever's playing" is chosen.
  const chosen = state.pickerUsed ? zoneSel.value : (zoneSel.value || data.selected || "");
  const manySources = new Set(zones.map((z) => z.source)).size > 1;
  zoneSel.replaceChildren(
    new Option("Whatever’s playing", ""),
    ...zones.map((z) => new Option(
      manySources && z.source ? `${z.name} (${z.source})` : z.name, z.uid)));
  zoneSel.value = zones.some((z) => z.uid === chosen) ? chosen : "";
}
