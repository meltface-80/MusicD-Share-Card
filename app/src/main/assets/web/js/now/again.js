// @ts-check
/*
 * Looking without anybody having pressed anything: when somebody comes back to the app, and when the
 * song is over. The server says when that will be, and how often it may be. Out of sight nothing is asked.
 */
import { comeBack, goOn } from "./follow.js";
import { on, whenChanged } from "./on.js";
import { isSeen, whenSeenOrNot } from "./seen.js";

/** @type {ReturnType<typeof setTimeout> | undefined} */
let timer;

function plan() {
  clearTimeout(timer);
  const nextMs = on.controls?.nextMs;
  if (!isSeen() || typeof nextMs !== "number") return;
  timer = setTimeout(goOn, Math.max(0, on.since + nextMs - Date.now()));
}

export function lookByItself() {
  whenChanged(plan);
  // What is found on coming back says when to look next.
  whenSeenOrNot(() => isSeen() ? comeBack() : plan());
}
