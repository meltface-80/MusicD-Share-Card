// @ts-check
/* While somebody types, the page is only as tall as the keyboard leaves it, and what is at its foot makes room. */

/** With less of the height left than this, a keyboard is up. */
const KEYS = 0.8;
const FIELD = "input:not([type=range]):not([type=checkbox])";

export function makeRoomForKeys() {
  // Newer phones lay the keyboard over the page and only say so here.
  const view = window.visualViewport;
  const height = () => view ? view.height * view.scale : window.innerHeight;
  let tallest = 0;
  const look = () => {
    const now = height();
    tallest = Math.max(tallest, now);
    const field = document.activeElement?.matches(FIELD) ? document.activeElement : null;
    const isUp = !!field && now < tallest * KEYS;
    const { body } = document;
    if (!isUp && !body.classList.contains("typing")) return;
    body.classList.toggle("typing", isUp);
    body.style.height = isUp ? `${Math.floor(now)}px` : "";
    if (isUp) field.scrollIntoView({ block: "nearest" });
  };
  look();
  (view || window).addEventListener("resize", look);
  document.addEventListener("focusin", look);
  // Nothing has the focus yet when it is only just gone.
  document.addEventListener("focusout", () => setTimeout(look));
}
