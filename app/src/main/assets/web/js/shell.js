// @ts-check
/*
 * What the Android app can do that a page cannot. Null in every browser, and
 * each use asks for the one method it needs, because the page and the app that
 * holds it may be of different versions.
 */

/**
 * @typedef {object} Shell
 * @property {() => void} [openNotificationAccess]
 * @property {() => void} [openAppInfo]
 * @property {() => boolean} [hasRoon] whether a Roon app is on this phone
 * @property {(artist: string, album: string) => boolean} [openRoon]
 * @property {(base64: string, name: string) => boolean} [copyImage]
 * @property {(text: string, name: string) => string} [saveText] what went wrong, or ""
 */

/** @type {Shell | null} */
export const shell = /** @type {any} */ (window).MusicDShare || null;

export const isIOS = /iP(hone|ad|od)/.test(navigator.platform || "") ||
  (navigator.userAgent.includes("Mac") && "ontouchend" in document);

export function canOpenRoon() {
  return !!(shell?.openRoon && shell.hasRoon?.());
}
