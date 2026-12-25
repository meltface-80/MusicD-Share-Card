// @ts-check
/* The pictures on buttons, and the buttons that have nothing else on them. */

const FILLED = 'fill="currentColor"';
const DRAWN = 'fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round"';

const ICONS = {
  previous: [FILLED, '<path d="M7 5h2v14H7zM20 5v14L10 12z"/>'],
  play: [FILLED, '<path d="M8 5v14l11-7z"/>'],
  pause: [FILLED, '<path d="M7 5h4v14H7zM13 5h4v14h-4z"/>'],
  next: [FILLED, '<path d="M15 5h2v14h-2zM4 5v14l10-7z"/>'],
  speaker: [DRAWN, '<rect x="6" y="3" width="12" height="18" rx="2"/><circle cx="12" cy="14" r="3"/><path d="M12 7h.01"/>'],
  heart: [DRAWN, '<path d="M12 20s-7-4.6-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.4-7 10-7 10z"/>'],
  more: [DRAWN, '<path d="M7 10l5 5 5-5"/>'],
  ribbon: [DRAWN, '<path d="M7 4h10v16l-5-4-5 4z"/>'],
  search: [DRAWN, '<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.35-4.35"/>'],
  back: [DRAWN, '<path d="M14 6l-6 6 6 6"/>'],
  share: [DRAWN, '<circle cx="6" cy="12" r="2.4"/><circle cx="17" cy="6" r="2.4"/><circle cx="17" cy="18" r="2.4"/>' +
    '<path d="M8.2 11l6.6-3.8M8.2 13l6.6 3.8"/>'],
  volume: [DRAWN, '<path d="M4 10v4h4l5 4V6L8 10zM16.5 9a4 4 0 0 1 0 6"/>'],
  shuffle: [DRAWN, '<path d="M4 7h3l9 10h4M4 17h3l3-3.4M13 10l3-3h4M18 5l2 2-2 2M18 15l2 2-2 2"/>'],
  repeat: [DRAWN, '<path d="M5 11V9a2 2 0 0 1 2-2h11M16 5l2 2-2 2M19 13v2a2 2 0 0 1-2 2H6M8 19l-2-2 2-2"/>'],
  list: [DRAWN, '<path d="M4 7h11M4 12h11M4 17h7M18 7v9"/><circle cx="16.5" cy="16.5" r="1.8"/>'],
  disc: [DRAWN, '<circle cx="12" cy="12" r="8.5"/><circle cx="12" cy="12" r="2.5"/>'],
  cross: [DRAWN, '<path d="M7 7l10 10M17 7L7 17"/>'],
  grip: [DRAWN, '<path d="M6 9h12M6 15h12"/>'],
  again: [DRAWN, '<path d="M20 12a8 8 0 1 1-2.35-5.65"/><path d="M20 4v5h-5"/>']
};

/** @typedef {keyof typeof ICONS} Icon */

/** @param {Icon} name */
export function icon(name) {
  const holder = document.createElement("div");
  const [how, shape] = ICONS[name];
  holder.innerHTML = `<svg viewBox="0 0 24 24" ${how} aria-hidden="true">${shape}</svg>`;
  return /** @type {Element} */ (holder.firstElementChild);
}

/** A button that is only a picture, with the words for whoever cannot see it. @param {Icon} name @param {string} label */
export function iconButton(name, label) {
  const b = document.createElement("button");
  b.className = "icon-only " + name;
  b.setAttribute("aria-label", label);
  b.appendChild(icon(name));
  return b;
}
