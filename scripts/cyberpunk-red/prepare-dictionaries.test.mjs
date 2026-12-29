import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { cpSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { test } from "node:test";

test("RED generation is independent of Vue and preserves authored stat descriptions", t => {
  const root = mkdtempSync(join(tmpdir(), "red-catalogue-"));
  t.after(() => rmSync(root, { recursive: true, force: true }));
  for (const file of ["scripts/cyberpunk-red", "compose/shared/content/rules/red.json", "internal/cyberpunkred/core.json"]) {
    const target = join(root, file);
    mkdirSync(dirname(target), { recursive: true });
    cpSync(new URL("../../" + file, import.meta.url), target, { recursive: true });
  }
  const run = (...args) => execFileSync(process.execPath, ["scripts/cyberpunk-red/prepare-dictionaries.mjs", ...args],
    { cwd: root, stdio: "pipe" });
  const path = join(root, "internal/cyberpunkred/core.json");
  const read = () => readFileSync(path, "utf8");
  const original = read();
  run("--check");
  assert.equal(read(), original);
  const draft = JSON.parse(original);
  draft.dictionaries = {};
  writeFileSync(path, JSON.stringify(draft));
  const before = read();
  assert.throws(() => run("--check"));
  assert.equal(read(), before);
  run();
  assert.deepEqual(JSON.parse(read()), JSON.parse(original));
  run("--check");
});
