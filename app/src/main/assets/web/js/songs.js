// @ts-check
/* The songs of a record or a playlist, under its buttons. A tap plays it from that one on. */
import { escapeHtml, tracksEl, wrap } from "./dom.js";
import { state } from "./state.js";
import { errorText, getJson } from "./net.js";
import { spinnerHtml } from "./stage.js";
import { element } from "./tiles.js";
import { clock } from "./now/meter.js";
import { on, whenChanged } from "./now/on.js";
import { playNow } from "./now/play-now.js";
import { arrived } from "./now/press.js";

/**
 * @typedef {object} Song
 * @property {number} at its place, as the server counts them
 * @property {string} uri
 * @property {number} number
 * @property {number} disc nought where there is only one
 * @property {string} title
 * @property {string} artist empty where it is the album's own
 * @property {number} lengthMs
 * @property {boolean} can it be played
 */

/** @param {import("./state.js").Pick} pick */
export async function listSongs(pick) {
  const mine = state.token;
  show(element(spinnerHtml("Asking Spotify…")));
  const { album, artist } = pick;
  const named = new URLSearchParams(pick.uri ? { uri: pick.uri, artist } : { album, artist });
  try {
    /** @type {{ uri: string, songs: Song[] }} */
    const { uri, songs } = await getJson("/api/spotify/songs?" + named);
    if (mine !== state.token) return;
    show(...songs.flatMap((song, n) => [
      ...(song.disc && song.disc !== songs[n - 1]?.disc ? [element(`<h4 class="track-disc">Disc ${song.disc}</h4>`)] : []),
      row(song, () => ({ album, artist, uri, at: song.at }))
    ]));
    light();
  } catch (e) {
    if (mine === state.token) show(note(errorText(e)));
  }
}

/** @param {Element[]} what */
function show(...what) {
  // The picture gives way on a screen that does not scroll. This one does.
  wrap.classList.add("long");
  tracksEl.classList.remove("hidden");
  tracksEl.replaceChildren(element('<h3 class="tracks-head">Tracks</h3>'), ...what);
}

/** @param {string} text */
function note(text) {
  const one = element('<p class="tracks-note"></p>');
  one.textContent = text;
  return one;
}

/** @param {Song} song @param {() => Parameters<typeof playNow>[0]} from what is played, and where it begins */
function row({ uri, number, title, artist, lengthMs, can }, from) {
  const one = /** @type {HTMLButtonElement} */ (element(`<button class="track"><span class="track-number">${number}</span>` +
    `<span class="track-words"><b>${escapeHtml(title)}</b>${artist && `<span>${escapeHtml(artist)}</span>`}</span>` +
    `<span class="track-length">${can ? clock(lengthMs) : "Not available"}</span></button>`));
  one.dataset.song = uri;
  one.disabled = !can;
  one.onclick = () => playNow(from(), (is) => {
    // Another tap would be about the song after this one.
    tracksEl.inert = is === "starting";
    one.classList.toggle("starting", is === "starting");
  }, arrived);
  return one;
}

/** The song that is on is lit, wherever it was started. */
function light() {
  for (const one of /** @type {NodeListOf<HTMLElement>} */ (tracksEl.querySelectorAll(".track"))) {
    const isOn = !!on.controls && one.dataset.song === on.controls.song;
    one.classList.toggle("on", isOn);
    one.classList.toggle("going", isOn && !!on.controls?.playing);
    one.setAttribute("aria-current", String(isOn));
  }
}

whenChanged(light);
