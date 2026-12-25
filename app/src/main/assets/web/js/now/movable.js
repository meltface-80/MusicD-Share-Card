// @ts-check
/* Moving the rows of a list by their handles, with a finger or with the arrow keys. */
import { stage } from "../dom.js";

/** So near an edge of the screen the list moves along, by so much a frame. */
const EDGE = 90;
const STEP = 8;
/** A finger that only rests on a handle is not moving anything. */
const REST = 6;

/** @param {HTMLElement} list each row of it has a handle with the class "grip" */
export function movable(list) {
  list.addEventListener("pointerdown", (e) => {
    const { grip, row } = held(e);
    if (!grip || !row || e.button) return;
    e.preventDefault();
    carry(list, row, grip, e);
  });
  list.addEventListener("keydown", (e) => {
    const { grip, row } = held(e);
    if (!grip || !row || (e.key !== "ArrowUp" && e.key !== "ArrowDown")) return;
    e.preventDefault();
    swap(row, e.key === "ArrowUp" ? row.previousElementSibling : row.nextElementSibling);
    row.scrollIntoView({ block: "center" });
  });
}

/** @param {Event} e @returns {{ grip?: HTMLElement | null, row?: HTMLElement | null }} */
function held(e) {
  const grip = /** @type {HTMLElement} */ (e.target).closest(".grip");
  return { grip: /** @type {HTMLElement | null} */ (grip), row: grip?.closest(".queue-row") };
}

/** The other one is moved: a row taken out of the page for a moment would drop out of the hand. @param {Element} row @param {Element | null} other */
function swap(row, other) {
  if (!other) return;
  if (other === row.previousElementSibling) row.after(other);
  else row.before(other);
}

/** @param {HTMLElement} list @param {HTMLElement} row @param {HTMLElement} grip @param {PointerEvent} start */
function carry(list, row, grip, start) {
  const into = start.clientY - row.getBoundingClientRect().top;
  let y = start.clientY;
  let hasMoved = false;
  const follow = () => {
    const most = list.clientHeight - row.offsetHeight;
    const top = Math.max(0, Math.min(most, y - into - list.getBoundingClientRect().top));
    for (let other = passed(row, top); other; other = passed(row, top)) swap(row, other);
    row.style.transform = `translateY(${top - row.offsetTop}px)`;
  };
  const scroll = () => {
    if (!row.isConnected || !row.classList.contains("held")) return;
    const { top, bottom } = stage.getBoundingClientRect();
    const by = y < top + EDGE ? -STEP : y > bottom - EDGE ? STEP : 0;
    if (hasMoved && by) {
      stage.scrollTop += by;
      follow();
    }
    requestAnimationFrame(scroll);
  };
  /** @param {PointerEvent} e */
  const move = (e) => {
    y = e.clientY;
    hasMoved = hasMoved || Math.abs(y - start.clientY) > REST;
    if (hasMoved) follow();
  };
  grip.setPointerCapture(start.pointerId);
  row.classList.add("held");
  grip.addEventListener("pointermove", move);
  grip.addEventListener("lostpointercapture", () => {
    grip.removeEventListener("pointermove", move);
    row.classList.remove("held");
    row.style.transform = "";
  }, { once: true });
  requestAnimationFrame(scroll);
}

/** The neighbour whose middle the row has gone past, when its top is there. @param {HTMLElement} row @param {number} top */
function passed(row, top) {
  const [above, below] = /** @type {(HTMLElement | null)[]} */ ([row.previousElementSibling, row.nextElementSibling]);
  if (above && top < middle(above)) return above;
  return below && top + row.offsetHeight > middle(below) ? below : null;
}

/** @param {HTMLElement} row */
const middle = (row) => row.offsetTop + row.offsetHeight / 2;
