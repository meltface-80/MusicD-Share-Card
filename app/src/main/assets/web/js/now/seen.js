// @ts-check
/* Whether anybody can see the page. Behind another app, or with the screen off, nobody can. */

export const isSeen = () => !document.hidden;

/** @param {() => void} then */
export function whenSeenOrNot(then) {
  document.addEventListener("visibilitychange", () => then());
}
