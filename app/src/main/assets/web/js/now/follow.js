// @ts-check
/*
 * Going on with the music. Android tells the app when this phone moves on to another song, and one
 * question waits for that. Nothing is asked on a timer, or because somebody came back to the page.
 */
import { zoneSel } from "../dom.js";
import { getJson, isAborted } from "../net.js";
import { answers, askControls, askHere } from "./ask.js";
import { going, inWords, isRecord, isSameRecord, nowOn, on } from "./on.js";

/** How often the music had moved on, as the server counts it, or null before it has said. @type {number | null} */
let have = null;
let isWaiting = false;

/** Goes on until the server is gone or has nothing to tell, and starts again when somebody looks. */
export async function follow() {
  if (isWaiting) return;
  isWaiting = true;
  try {
    for (let follows = true; follows;) {
      const answer = await getJson("/api/changes" + (have === null ? "" : "?have=" + have));
      const isNews = have !== null && answer.have !== have;
      ({ have, follows } = answer);
      if (isNews) await moveOn();
    }
  } catch {
    // What is on the screen stays as it is.
  }
  isWaiting = false;
}

/** @type {AbortController | null} the look that is going on */
let looking = null;

function newLook() {
  looking?.abort();
  looking = new AbortController();
  return { signal: looking.signal };
}

/** What is playing, for the bar alone: the screen that is up is about something else. */
export async function look() {
  try {
    await answers(false, newLook(), () => Promise.resolve());
  } catch (e) {
    if (!isAborted(e) && !on.playing) nowOn({ playing: {} });
  }
}

/** Another song is on, or the music stopped or went on. Only what may have changed is asked for. */
async function moveOn() {
  // The answer to the press says it all, and so will the first one.
  if (on.isPressing || !on.playing) return;
  const room = zoneSel.value;
  if (isRecord(on.playing)) {
    let here;
    try {
      here = await askHere(newLook());
    } catch {
      return;
    }
    if (isRecord(here) && isAbout(here, room)) {
      goOnWith(here);
      await askControls(here);
      return;
    }
  }
  const wasSpotifys = !!on.controls;
  if (wasSpotifys && await askControls(room ? {} : { playing: false })) return;
  if (!room || wasSpotifys) await look();
}

/**
 * Whether what this phone tells is what the screen shows. In a room that was chosen it may be music
 * of its own, but Spotify plays one thing at a time, and this phone may only be steering it.
 * @param {any} here @param {string} room
 */
const isAbout = (here, room) => !room || here.zone?.uid === room ||
  !!on.controls && !here.zone?.name && isSameService(here, on.playing);

/** @param {any} a @param {any} b */
const isSameService = (a, b) => (a.service || "") === (b.service || "");

/** What this phone says is on. Where it is not named, the room is the one it was. @param {any} here */
function goOnWith(here) {
  const { playing, controls } = on;
  const isSong = isSameRecord(playing, here) && inWords().title === here.track;
  nowOn({
    playing: here.zone?.name ? here : { ...here, zone: playing.zone, source: playing.source },
    controls: controls && isSameService(here, playing) ? {
      ...going(controls, !!here.playing), track: here.track || "",
      ...(isSong ? {} : { atMs: 0, lengthMs: 0 }),
      ...(isSameRecord(playing, here) ? {} : { uri: "", saved: null })
    } : null
  });
}
