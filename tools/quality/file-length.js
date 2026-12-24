#!/usr/bin/env node
// @ts-check
/*
 * No file over 400 lines. One that needs more is split.
 *
 *   node tools/quality/file-length.js         every tracked text file
 *   node tools/quality/file-length.js hook    Claude Code's PreToolUse, JSON on stdin:
 *                                             turns down an edit that would go over
 */
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const LIMIT = 400;

const ROOT = fileURLToPath(new URL("../..", import.meta.url));

/** Written by a program, so there is nothing to split. */
const GENERATED = new Set(["tools/lint/package-lock.json"]);

/** Being split next. Nothing is ever added here. */
const TO_SPLIT = new Set(["CLAUDE.md"]);

/** Lines as an editor counts them: a newline at the end does not start another. @param {string} text */
export function countLines(text) {
  if (text === "") return 0;
  return text.split("\n").length - (text.endsWith("\n") ? 1 : 0);
}

/** The lines in a file, or 0 for one that is not text. @param {string} file */
function linesIn(file) {
  const bytes = fs.readFileSync(path.join(ROOT, file));
  return bytes.includes(0) ? 0 : countLines(bytes.toString("utf8"));
}

/**
 * @typedef {{ old_string?: string, new_string?: string, replace_all?: boolean }} Edit
 * @typedef {Edit & { file_path?: string, content?: string, edits?: Edit[] }} ToolInput
 */

/** What a file will hold after an edit. @param {ToolInput} input @param {string} before */
export function textAfter(input, before) {
  if (typeof input.content === "string") return input.content;
  return (input.edits ?? [input]).reduce((text, { old_string: from, new_string: to = "", replace_all: all }) => {
    if (typeof from !== "string") return text;
    if (from === "") return to;
    return all ? text.split(from).join(to) : text.replace(from, () => to);
  }, before);
}

/** Why an edit may not be made, or null. Making a long file shorter always may. @param {ToolInput} input */
export function refusal(input) {
  if (typeof input.file_path !== "string") return null;
  const file = path.relative(ROOT, path.resolve(ROOT, input.file_path));
  if (file.startsWith("..") || GENERATED.has(file)) return null;
  const full = path.join(ROOT, file);
  const before = fs.existsSync(full) ? fs.readFileSync(full, "utf8") : "";
  const after = countLines(textAfter(input, before));
  if (after <= LIMIT || after <= countLines(before)) return null;
  return `${file} would be ${after} lines and the limit is ${LIMIT}. Split it first.`;
}

function hook() {
  const why = refusal(JSON.parse(fs.readFileSync(0, "utf8")).tool_input ?? {});
  if (!why) return;
  console.log(JSON.stringify({
    hookSpecificOutput: {
      hookEventName: "PreToolUse", permissionDecision: "deny", permissionDecisionReason: why
    }
  }));
}

function check() {
  const tracked = execFileSync("git", ["ls-files", "-z", "--cached", "--others", "--exclude-standard"],
    { cwd: ROOT, encoding: "utf8" }).split("\0").filter(Boolean);
  const files = tracked.filter((file) => !GENERATED.has(file) && !TO_SPLIT.has(file) && fs.existsSync(path.join(ROOT, file)));
  const long = files.map((file) => ({ file, lines: linesIn(file) })).filter(({ lines }) => lines > LIMIT);
  for (const { file, lines } of long) console.error(`${file}: ${lines} lines, and the limit is ${LIMIT}`);
  if (long.length) process.exitCode = 1;
  else console.log(`${files.length} files, none over ${LIMIT} lines`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  if (process.argv[2] === "hook") hook();
  else check();
}
