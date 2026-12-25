// @ts-check
/*
 * Going on with the music. Android tells the app when this phone moves on to another song, and one
 * question waits for that. What it does not tell of is looked at when somebody comes back, and when
 * the song is over: again.js says when.
 */
import { zoneSel } from "../dom.js";
import { getJson, isAborted } from "../net.js";
import { answers, askControls, askHere } from "./ask.js";
import { isSeen } from "./seen.js";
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

/**
 * What is playing, for the bar alone: the screen that is up is about something else.
 * @param {boolean} [isItself] nobody has pressed anything
 */
export async function look(isItself = false) {
  try {
    await answers(false, newLook(), () => Promise.resolve(), isItself);
  } catch (e) {
    if (!isAborted(e) && !on.playing) nowOn({ playing: {} });
  }
}

/**
 * Another song is on, or the music stopped or went on. Only what may have changed is asked for, and
 * behind another app only this phone.
 */
async function moveOn() {
  // The answer to the press says it all, and so will the first one.
  if (on.isPressing || !on.playing) return;
  const room = zoneSel.value;
  if (isRecord(on.playing)) {
    const here = await ofThisPhone();
    if (!here) return;
    if (isRecord(here) && isAbout(here, room)) {
      goOnWith(here);
      if (isSeen()) await askControls(here);
      return;
    }
  }
  if (!isSeen()) return;
  const wasSpotifys = !!on.controls;
  if (wasSpotifys && await askControls(room ? {} : { playing: false })) return;
  if (!room || wasSpotifys) await look();
}

/** Somebody is back, and anything may have happened meanwhile. */
export async function comeBack() {
  // The answer that is on its way is new enough.
  if (on.isPressing || on.isAsking || !on.playing) return;
  const here = isRecord(on.playing) ? await ofThisPhone() : {};
  if (!here) return;
  // A player that is paused on this phone says nothing about what plays elsewhere.
  const isHere = isRecord(here) && here.playing && isAbout(here, zoneSel.value);
  if (isHere) goOnWith(here);
  if (isHere || on.controls) {
    const isShown = await askControls({ ...(isHere ? here : {}), isItself: true });
    if (isHere || isShown === null || isShown && on.controls?.playing) return;
  }
  await look(true);
}

/** The song that was on ought to be over. */
export async function goOn() {
  // The answer that is on its way says when to look next.
  if (on.isPressing || on.isAsking) return;
  if (await askControls({ isItself: true }) === false) await look(true);
}

/** What this phone says is on, or null when another look has begun since. */
async function ofThisPhone() {
  try {
    return await askHere(newLook());
  } catch {
    return null;
  }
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
