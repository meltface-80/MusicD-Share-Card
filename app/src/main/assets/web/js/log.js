// @ts-check
/*
 * What goes wrong on the page is written into the app's own log, where a saved
 * diagnostics file can carry it. Only the device running the app may write
 * there; from any other browser the server refuses and nothing is lost but a
 * line.
 */

const MAX_NOTES = 50;
let sent = 0;

/** @param {"error" | "info"} level @param {string} text */
export function note(level, text) {
  // A fault that repeats must not push everything else out of the log.
  if (level === "error" && sent++ >= MAX_NOTES) return;
  fetch("/api/log", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ level, text: text.slice(0, 1000) })
  }).catch(() => {});
}

export function noteFaults() {
  window.addEventListener("error", (e) => {
    note("error", `${e.message} at ${e.filename}:${e.lineno}:${e.colno}`);
  });
  window.addEventListener("unhandledrejection", (e) => {
    const why = e.reason instanceof Error ? e.reason.stack || e.reason.message : String(e.reason);
    note("error", "nothing handled: " + why);
  });
}
