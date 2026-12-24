// @ts-check
/* Now playing: the cover, the song and its buttons, and the queue behind the other tab. */
import { button } from "../dom.js";
import { state } from "../state.js";
import { icon, iconButton } from "../icons.js";
import { selectScreen, showNode } from "../stage.js";
import { element } from "../tiles.js";
import { recordFacts } from "../extras.js";
import { showHome } from "../home/screen.js";
import { hasPlayer } from "../library/tab.js";
import { showCard } from "../playing.js";
import { playerButton, pressButton, volumeButton } from "./buttons.js";
import { seekBar } from "./meter.js";
import { inWords, isRecord, isSameRecord, nowOn, on, whenChanged } from "./on.js";
import { saveOrNot, turnTo } from "./press.js";
import { queueList } from "./queue.js";

/**
 * @typedef {"now" | "queue"} Tab
 * @typedef {{ mine: number, back: (() => void) | null, node: HTMLElement, draw: () => void }} Up
 */

/** The screen that was drawn last, and what draws it again. @type {Up | null} */
let up = null;

/** @param {number} mine */
const isUp = (mine) => up?.mine === mine && mine === state.token && up.node.isConnected;

whenChanged(() => {
  if (up && isUp(up.mine) && isRecord(on.playing)) up.draw();
});

/** On a stage that has been claimed. Drawn already, it is left as it is. @param {number} mine @param {(() => void) | null} [back] */
export function drawNow(mine, back = null) {
  if (!isUp(mine)) drawTab(mine, back, "now");
}

/** @param {number} mine @param {(() => void) | null} back @param {Tab} tab */
function drawTab(mine, back, tab) {
  selectScreen("now");
  const node = element('<div class="np"><div class="np-head"></div></div>');
  const head = /** @type {HTMLElement} */ (node.firstElementChild);
  const body = tab === "queue" ? queueList(mine) : record(mine);
  node.append(body.node);
  up = { mine, back, node, draw: () => {
    drawHead(head, tab);
    body.draw();
  } };
  showNode(node);
  // Whatever shows how far the song is, too.
  nowOn({});
}

/** @param {HTMLElement} head @param {string} tab */
function drawHead(head, tab) {
  const back = iconButton("back", "Back");
  back.className = "icon-btn";
  back.classList.toggle("gone", !hasPlayer());
  back.onclick = () => up?.back ? up.back() : showHome(false);
  const share = iconButton("share", "Share card");
  share.className = "icon-btn";
  share.onclick = () => showCard();
  const tabs = document.createElement("div");
  tabs.className = "np-tabs";
  tabs.setAttribute("role", "tablist");
  // Only Spotify tells what comes next.
  const names = on.controls || tab === "queue" ? [["now", "Now playing"], ["queue", "Queue"]] : [["now", "Now playing"]];
  tabs.append(...names.map(([id, name]) => {
    const b = button("np-tab" + (id === tab ? " on" : ""), name);
    b.setAttribute("role", "tab");
    b.setAttribute("aria-selected", String(id === tab));
    b.onclick = () => { if (up) drawTab(up.mine, up.back, /** @type {Tab} */ (id)); };
    return b;
  }));
  head.replaceChildren(back, tabs, share);
}

/** @param {number} mine */
function record(mine) {
  const node = element('<div class="np-body"><div class="np-cover"></div>' +
    '<div class="np-words"><h2></h2><p class="np-artist"></p><p class="np-album"></p></div>' +
    '<div class="np-press"></div><div class="np-foot"></div><p class="np-why"></p></div>');
  const [cover, words, buttons, foot, why] = /** @type {HTMLCollectionOf<HTMLElement>} */ (node.children);
  const seek = seekBar();
  words.after(seek);
  /** @type {any} */
  let shown = null;
  /** The year and the kind of music, once they are known. */
  let facts = "";
  const draw = () => {
    const { title, artist, album, room } = inWords();
    if (!isSameRecord(shown, on.playing)) {
      facts = "";
      recordFacts(on.playing, (said) => {
        if (mine !== state.token || !isSameRecord(shown, on.playing)) return;
        facts = said;
        draw();
      });
    }
    if (shown?.art !== on.playing.art) drawCover(cover, on.playing);
    shown = on.playing;
    const lines = [title, artist, [album === title ? "" : album, facts].filter(Boolean).join(" · ")];
    lines.forEach((line, n) => { words.children[n].textContent = line; });
    const isPending = on.isAsking && !on.controls;
    // Kept free while Spotify is asked, so that the cover does not jump.
    node.classList.toggle("pending", isPending);
    node.classList.toggle("quiet", !on.controls && !isPending);
    why.textContent = on.controls ? on.controls.why || "" : isPending || !room ? ""
      : `${on.playing.playing ? "Playing" : "Last played"} in ${room}`;
    drawButtons(buttons, foot);
  };
  return { node, draw };
}

/** @param {HTMLElement} cover @param {any} playing */
function drawCover(cover, playing) {
  if (!playing.art) {
    cover.innerHTML = '<div class="np-art blank">♪</div>';
    return;
  }
  const img = document.createElement("img");
  img.className = "np-art";
  img.src = playing.art;
  img.alt = "";
  cover.replaceChildren(img);
}

/** @param {HTMLElement} buttons @param {HTMLElement} foot */
function drawButtons(buttons, foot) {
  const { controls } = on;
  if (!controls) return;
  const presses = [pressButton("previous"), pressButton("play", "pause"), pressButton("next")];
  const isShown = (/** @type {Element | null} */ b) => b !== null;
  buttons.replaceChildren(...[
    dial("shuffle", controls.shuffle, controls.shuffle ? "Shuffle is on" : "Shuffle is off",
      () => turnTo("shuffle", String(!controls.shuffle), { shuffle: !controls.shuffle })),
    ...presses,
    repeatButton(controls)
  ].filter((b) => b !== null));
  buttons.classList.toggle("hidden", !presses.some(isShown));
  const device = button("np-device", controls.device || "Choose where to play");
  const speaker = playerButton();
  device.setAttribute("aria-label", speaker.getAttribute("aria-label") || "");
  device.prepend(icon("speaker"));
  device.onclick = speaker.onclick;
  foot.replaceChildren(...[device, heart(controls), volumeButton()].filter((b) => b !== null));
}

/** @param {"shuffle" | "repeat"} what @param {boolean} isOn @param {string} label @param {() => void} turns */
function dial(what, isOn, label, turns) {
  if (!on.controls?.sets.includes(what)) return null;
  const b = iconButton(what, label);
  b.classList.toggle("on", isOn);
  b.onclick = () => turns();
  return b;
}

const REPEATS = [["off", "Repeat is off"], ["context", "Repeats all of it"], ["track", "Repeats this song"]];

/** @param {import("./on.js").Controls} controls */
function repeatButton(controls) {
  const at = REPEATS.findIndex(([id]) => id === controls.repeat);
  const [next] = REPEATS[(at + 1) % REPEATS.length];
  const b = dial("repeat", at > 0, (REPEATS[at] || REPEATS[0])[1], () => turnTo("repeat", next, { repeat: next }));
  b?.classList.toggle("one", controls.repeat === "track");
  return b;
}

/** @param {import("./on.js").Controls} controls */
function heart(controls) {
  if (typeof controls.saved !== "boolean") return null;
  const b = iconButton("heart", controls.saved ? "In your library. Take it out" : "Save to your library");
  b.setAttribute("aria-pressed", String(controls.saved));
  b.onclick = () => saveOrNot();
  return b;
}
