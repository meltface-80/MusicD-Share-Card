// @ts-check
import { state } from "./state.js";

/**
 * @param {string} url
 * @param {RequestInit} [options]
 * @returns {Promise<any>}
 */
export async function getJson(url, options) {
  return answerOf(await fetch(url, { cache: "no-store", ...options }));
}

/**
 * Anything that changes something, carrying the PIN when one was typed.
 * @param {string} url
 * @param {object} [body]
 */
export async function send(url, body) {
  return answerOf(await fetch(url + pinParam(), {
    method: "POST",
    cache: "no-store",
    headers: body === undefined ? {} : { "Content-Type": "application/json" },
    body: JSON.stringify(body)
  }));
}

/** @param {Response} response */
async function answerOf(response) {
  const body = await response.json().catch(() => null);
  if (response.ok && body !== null) return body;
  throw new Error((body && body.error) || `The card server answered ${response.status}.`);
}

/** The PIN off the screen, or the one typed on an earlier one. */
export function pinParam() {
  const field = /** @type {HTMLInputElement | null} */ (document.getElementById("set-pin"));
  if (field && field.value) state.pin = field.value.trim();
  return state.pin ? "?pin=" + encodeURIComponent(state.pin) : "";
}

/** @param {unknown} e */
export function errorText(e) {
  return e instanceof Error && e.message ? e.message : String(e);
}

/** Whether a request was dropped by the page itself. @param {unknown} e */
export function isAborted(e) {
  return e instanceof Error && e.name === "AbortError";
}
