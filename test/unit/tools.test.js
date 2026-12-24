// @ts-check
/* The checks themselves: each finds the fault it is for, and says nothing without one. */
import assert from "node:assert/strict";
import { test } from "node:test";
import { faults } from "../../tools/check-css.js";
import { LIMIT, countLines, refusal, textAfter } from "../../tools/quality/file-length.js";

test("a stylesheet's lost brace and open comment are found, with their lines", () => {
  assert.deepEqual(faults("/* a */\n.a { color: red; }\n@media x { .b { top: 0; } }\n"), []);
  assert.match(faults(".a { color: red;")[0], /left open/);
  assert.match(faults(".a { }\n}\n")[0], /^2: "}" with no rule open/);
  assert.match(faults(".a { }\n/* never closed\n.b { }")[0], /^2: a comment is never closed/);
  assert.match(faults("/* .a { */ color: red; }")[0], /odd brace/);
  assert.match(faults(".a { }\ncolor: red;\n.b { }")[0], /^3: a declaration outside any rule/);
});

test("lines are counted as an editor counts them", () => {
  assert.deepEqual(["", "a", "a\n", "a\nb"].map(countLines), [0, 1, 1, 2]);
});

test("an edit is judged by the file it leaves", () => {
  assert.equal(textAfter({ content: "new" }, "old"), "new");
  assert.equal(textAfter({ old_string: "a", new_string: "$&b" }, "a a"), "$&b a");
  assert.equal(textAfter({ old_string: "a", new_string: "b", replace_all: true }, "a a"), "b b");
  assert.equal(textAfter({ edits: [{ old_string: "a", new_string: "b" }, { old_string: "b", new_string: "c" }] }, "a"), "c");
});

test("a file may reach the limit and not pass it", () => {
  const file = "tools/not-there.js";
  assert.equal(refusal({ file_path: file, content: "x\n".repeat(LIMIT) }), null);
  assert.match(refusal({ file_path: file, content: "x\n".repeat(LIMIT + 1) }) ?? "", /401 lines/);
  assert.equal(refusal({ file_path: "/tmp/elsewhere.js", content: "x\n".repeat(LIMIT + 1) }), null);
});
