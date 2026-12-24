// @ts-check
/* Several rooms playing at once: their covers to choose from, the quiet ones named below. */
import { escapeHtml, stage } from "./dom.js";
import { show } from "./stage.js";

/**
 * @typedef {object} Room
 * @property {string} uid
 * @property {string} name
 * @property {boolean} playing
 * @property {string} [source]
 * @property {string} [art]
 * @property {string} [album]
 * @property {string} [artist]
 * @property {string} [track]
 */

/** @param {Room[]} rooms @param {(uid: string) => void} choose */
export function showChooser(rooms, choose) {
  const live = rooms.filter((r) => r.playing);
  const idle = rooms.filter((r) => !r.playing);
  const manySources = new Set(rooms.map((r) => r.source).filter(Boolean)).size > 1;
  show('<div class="rooms">' +
    `<div class="room-grid">${live.map((r) => tile(r, manySources)).join("")}</div>` +
    (idle.length
      ? `<div class="rooms-idle">${idle.map((r) => quiet(r, manySources)).join("")}</div>`
      : "") +
    "</div>");
  for (const b of stage.querySelectorAll("[data-zone]")) {
    b.addEventListener("click", () => choose(b.getAttribute("data-zone") || ""));
  }
}

/** @param {Room} room @param {boolean} manySources */
function tile(room, manySources) {
  const art = room.art
    ? `<img class="room-art" src="${escapeHtml(room.art)}" alt="">`
    : '<div class="room-art blank">♪</div>';
  const what = [room.album, room.artist].filter(Boolean).join(" — ") || room.track || "";
  return `<button type="button" class="room" data-zone="${escapeHtml(room.uid)}">${art}` +
    `<div class="room-text"><div class="room-name">${escapeHtml(room.name)}</div>` +
    (what ? `<div class="room-what">${escapeHtml(what)}</div>` : "") +
    `${via(room, manySources)}</div></button>`;
}

/** A silent room is still listed, or it reads as gone from the network. @param {Room} room @param {boolean} manySources */
function quiet(room, manySources) {
  return `<button type="button" class="room-idle" data-zone="${escapeHtml(room.uid)}">` +
    `${escapeHtml(room.name)}<div class="room-what">not playing</div>${via(room, manySources)}</button>`;
}

/** @param {Room} room @param {boolean} manySources */
function via(room, manySources) {
  return manySources && room.source ? `<div class="room-src">${escapeHtml(room.source)}</div>` : "";
}
