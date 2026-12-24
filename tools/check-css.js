#!/usr/bin/env node
// @ts-check
/*
 * The structure of the page's stylesheets. A comment left open, or a brace lost
 * in one, takes the next rules with it, and a browser drops them without a word.
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const FOLDER = fileURLToPath(new URL("../app/src/main/assets/web/css", import.meta.url));

/** @param {string} css everything up to `at` @param {number} at */
const lineAt = (css, at) => css.slice(0, at).split("\n").length;

/**
 * What is wrong with one stylesheet, a line for each fault.
 * @param {string} css
 */
export function faults(css) {
  /** @type {string[]} */
  const found = [];

  // Blanked with the line breaks kept, so that the rules keep their line numbers.
  const rules = css.replace(/\/\*([\s\S]*?)(\*\/|$)/g, (whole, body, end, at) => {
    if (!end) found.push(`${lineAt(css, at)}: a comment is never closed`);
    if (body.split("{").length !== body.split("}").length) {
      found.push(`${lineAt(css, at)}: a comment holds an odd brace, so it may have swallowed a rule`);
    }
    return whole.replace(/[^\n]/g, " ");
  });

  let depth = 0;
  let from = 0;
  for (const brace of rules.matchAll(/[{}]|$/g)) {
    const between = rules.slice(from, brace.index);
    if (depth === 0 && between.includes(";")) {
      found.push(`${lineAt(rules, brace.index)}: a declaration outside any rule: ${between.trim().slice(0, 60)}`);
    }
    from = brace.index + 1;
    if (brace[0] === "{") depth++;
    if (brace[0] === "}" && depth-- === 0) {
      found.push(`${lineAt(rules, brace.index)}: "}" with no rule open`);
      depth = 0;
    }
  }
  if (depth > 0) found.push(`the end: ${depth} rule(s) left open`);
  return found;
}

function main() {
  const files = fs.readdirSync(FOLDER).filter((name) => name.endsWith(".css"));
  const found = files.flatMap((name) =>
    faults(fs.readFileSync(path.join(FOLDER, name), "utf8")).map((fault) => `css/${name}:${fault}`));
  if (files.length === 0) found.push("there are no stylesheets in " + FOLDER);
  if (found.length) {
    console.error(found.join("\n"));
    process.exit(1);
  }
  console.log(`${files.length} stylesheets are whole`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();
