// @ts-check
/*
 * ESLint's recommended rules over the page, the tools and their tests. Run from the
 * repository root with `npm run lint`. A finding is fixed, never switched off.
 */
import js from "@eslint/js";
import globals from "globals";

export default [
  { ignores: ["**/node_modules/**", "**/build/**", ".claude/**", ".gradle/**", "dist/**"] },
  js.configs.recommended,
  {
    files: ["app/src/main/assets/web/js/**/*.js"],
    languageOptions: { ecmaVersion: 2022, sourceType: "module", globals: globals.browser }
  },
  {
    files: ["tools/**/*.js"],
    languageOptions: { ecmaVersion: 2024, sourceType: "module", globals: globals.node }
  },
  {
    // Part of these runs in the page.
    files: ["test/**/*.js", "tools/screenshots.js"],
    languageOptions: {
      ecmaVersion: 2024, sourceType: "module", globals: { ...globals.node, ...globals.browser }
    }
  },
  {
    rules: {
      "eqeqeq": ["error", "always", { null: "ignore" }],
      "no-implicit-globals": "error",
      "no-shadow": "error",
      "no-unused-vars": "error",
      "no-var": "error",
      "prefer-const": "error"
    }
  }
];
