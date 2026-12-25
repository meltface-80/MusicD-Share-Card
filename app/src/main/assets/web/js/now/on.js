// @ts-check
/* What is on: the record, and where Spotify plays it how far its song is and what can be pressed. */

/**
 * @typedef {"previous" | "play" | "pause" | "next"} Press
 * @typedef {"seek" | "volume" | "shuffle" | "repeat"} Dial
 *
 * @typedef {object} Controls as the server says them
 * @property {boolean} playing
 * @property {string} device empty while Spotify is active on nothing
 * @property {{ do: Press, can: boolean }[]} buttons
 * @property {Dial[]} sets what can be set at the moment
 * @property {string} track
 * @property {string} [song] its address at Spotify
 * @property {number} atMs
 * @property {number} lengthMs
 * @property {number | null} [nextMs] when to look again without being asked to, or null for not at all
 * @property {boolean} shuffle
 * @property {string} repeat "off", "context" or "track"
 * @property {number | null} volume
 * @property {string | null} [why] there are no buttons
 * @property {string} [uri] where Spotify keeps the album
 * @property {boolean | null} [saved] whether that is in the library, or null when it is not known
 */

export const on = {
  /** @type {any} the server's last answer about what is playing. It may be that nothing is */
  playing: null,
  /** @type {Controls | null} */
  controls: null,
  /** The controls are being asked for, so there may be some in a moment. */
  isAsking: false,
  /** Somebody has pressed something, and the answer to that says how it is now. */
  isPressing: false,
  /** When the controls were so, by this page's clock. */
  since: 0
};

/** @type {(() => void)[]} */
const drawers = [];

/** Whatever shows some of it, drawn again with each change. @param {() => void} draw */
export function whenChanged(draw) {
  drawers.push(draw);
}

/** @param {Partial<typeof on>} change */
export function nowOn(change) {
  Object.assign(on, change);
  if (change.controls) on.since = Date.now();
  for (const draw of drawers) draw();
}

/** @param {any} playing */
export const isRecord = (playing) => !!(playing && (playing.album || playing.artist));

/** @param {any} a @param {any} b */
export const isSameRecord = (a, b) => isRecord(a) && isRecord(b) &&
  (a.album || "") === (b.album || "") && (a.artist || "") === (b.artist || "");

/** The words about it. The song is as Spotify has it, which knows of a skip before this phone does. */
export function inWords() {
  const { playing, controls } = on;
  return {
    title: controls?.track || playing.track || playing.album || playing.artist || "",
    artist: playing.artist || "",
    album: playing.album || "",
    room: controls?.device || playing.zone?.name || ""
  };
}

/** How far the song is by now, or null where nobody has said. */
export function place() {
  const { controls } = on;
  if (!controls?.lengthMs) return null;
  const at = controls.atMs + (controls.playing ? Date.now() - on.since : 0);
  return { at: Math.min(at, controls.lengthMs), length: controls.lengthMs };
}

/** The same controls a moment later, and the music going or not. @param {Controls} controls @param {boolean} playing @returns {Controls} */
export function going(controls, playing = controls.playing) {
  const middle = playing ? "pause" : "play";
  return {
    ...controls, playing, atMs: place()?.at ?? controls.atMs,
    nextMs: typeof controls.nextMs === "number" ? Math.max(0, controls.nextMs - (Date.now() - on.since)) : null,
    buttons: controls.buttons.map((b) => b.do === "play" || b.do === "pause" ? { ...b, do: middle } : b)
  };
}
