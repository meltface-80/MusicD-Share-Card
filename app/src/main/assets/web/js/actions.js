// @ts-check
/* The buttons under the card: copy it, download it, post it. */
import { actions, button, errEl, flash, relabel } from "./dom.js";
import { state } from "./state.js";
import { errorText, send } from "./net.js";
import { isIOS, shell } from "./shell.js";
import { drawHint } from "./hint.js";
import { dataUrl } from "./card-screen.js";
import { note } from "./log.js";

/** @typedef {{ blob: Blob, album: string, artist: string }} Card */

/** @param {Card} card */
export function buildActions(card) {
  actions.replaceChildren();
  const copy = copier(card);
  if (copy) {
    const b = button("primary", "Copy image");
    b.onclick = async () => {
      errEl.textContent = "";
      try {
        await copy();
        flash(b, "Copied!");
      } catch (e) {
        errEl.textContent = "Could not copy: " + errorText(e);
        note("error", "copying the card failed: " + errorText(e));
      }
    };
    actions.appendChild(b);
  }
  // An iPhone saves the picture from a long press, and a WebView's download
  // link writes no file.
  if (!isIOS && !shell) actions.appendChild(downloadLink(card));
  for (const hook of state.webhooks) {
    const b = button("", hook.name);
    b.onclick = () => post(hook, card, b);
    actions.appendChild(b);
  }
  drawHint(state.notice ||
    (isIOS ? "Press and hold the card to copy it, save it to Photos or share it." : ""));
}

/**
 * How to copy the card here, or null. In the app it is Android that copies: the
 * WebView's own clipboard says it worked and pastes nothing.
 * @param {Card} card @returns {(() => Promise<void>) | null}
 */
function copier(card) {
  if (shell) {
    if (!shell.copyImage) return null;
    return async () => {
      const url = await dataUrl(card.blob);
      if (!shell?.copyImage?.(url.slice(url.indexOf(",") + 1), fileName(card))) {
        throw new Error("Android would not take the picture.");
      }
    };
  }
  if (!window.ClipboardItem || !navigator.clipboard || !navigator.clipboard.write) return null;
  return () => navigator.clipboard.write([new ClipboardItem({ "image/png": card.blob })]);
}

/** @param {Card} card */
function downloadLink(card) {
  const a = document.createElement("a");
  a.href = URL.createObjectURL(card.blob);
  a.download = fileName(card);
  const label = document.createElement("span");
  label.textContent = "Download";
  a.appendChild(label);
  return a;
}

/** @param {Card} card */
function fileName(card) {
  const part = (/** @type {string} */ s, /** @type {string} */ fallback) =>
    s.replace(/[^a-z0-9]+/gi, "_").replace(/^_+|_+$/g, "") || fallback;
  return `${part(card.artist, "artist")}-${part(card.album, "album")}.png`;
}

/** @param {import("./state.js").Webhook} hook @param {Card} card @param {HTMLButtonElement} b */
async function post(hook, card, b) {
  errEl.textContent = "";
  b.disabled = true;
  relabel(b, "Posting…");
  try {
    await send(`/api/webhooks/${encodeURIComponent(hook.id)}/post`, "POST", card.blob);
    relabel(b, hook.name);
    flash(b, "Posted");
  } catch (e) {
    relabel(b, hook.name);
    errEl.textContent = errorText(e);
  } finally {
    b.disabled = false;
  }
}
