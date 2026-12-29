import fs from "node:fs";
import assert from "node:assert/strict";
import { addCoreExtras } from "./core-extras.mjs";
const args = process.argv.slice(2);
if (args.length && (args.length !== 1 || args[0] !== "--check"))
  throw new Error("Usage: node scripts/cyberpunk-red/prepare-dictionaries.mjs [--check]");
const path = new URL("../../internal/cyberpunkred/core.json", import.meta.url);
const core = JSON.parse(fs.readFileSync(path, "utf8"));
const original = args.length ? structuredClone(core) : null;
const rules = JSON.parse(fs.readFileSync(
  new URL("../../compose/shared/content/rules/red.json", import.meta.url), "utf8",
));
const descriptions = JSON.parse(fs.readFileSync(new URL("./stat-descriptions.json", import.meta.url), "utf8"));
assert.deepEqual(Object.keys(descriptions).sort(), rules.stats.map(row => row.key).sort());
const roles = new Map(core.items.filter(item => item.kind === "role")
  .map(item => [item.key, item]));
assert.deepEqual([...roles.keys()].sort(), rules.templates.map(t => "role-" + t.key).sort());
for (const template of rules.templates) {
  const role = roles.get("role-" + template.key);
  assert.ok(role?.nameEn && template.description, "Missing RED role " + template.key);
  role.summary = template.description;
}
const rows = (pairs) =>
  pairs.map(([key, name]) => ({ key, name, description: "" }));
for (const item of core.items) {
  if (["role", "criticalInjury"].includes(item.kind)) {
    delete item.facts.price;
    delete item.facts.quantity;
  }
}
core.dictionaries = {
  ...core.referenceDictionaries,
  Характеристики: rules.stats.map((s) => ({ ...s, description: descriptions[s.key] })),
  Навыки: rules.skills.map((s) => ({
    key: s.key,
    name: s.name,
    description: `${s.statKey}; стоимость ×${s.costMultiplier}${s.specializationKind ? "; требуется специализация" : ""}`,
  })),
  Роли: rules.templates.map((r) => ({
    key: r.key,
    name: r.name,
    description: roles.get("role-" + r.key).nameEn,
  })),
  "Группы навыков": rows(Object.entries(rules.groups)),
  Валюта: rows([["eb", "Евробакс"]]),
  "Качество оружия": rows([
    ["poor", "Низкое"],
    ["standard", "Обычное"],
    ["excellent", "Высокое"],
  ]),
  "Места установки": rows([
    ["mall", "Торговый центр"],
    ["clinic", "Клиника"],
    ["hospital", "Госпиталь"],
    ["notApplicable", "Не требуется"],
  ]),
  "Состояния ранений": rows([
    ["healthy", "Без ранений"],
    ["light", "Лёгкое ранение"],
    ["serious", "Тяжёлое ранение"],
    ["mortal", "Смертельное ранение"],
    ["dead", "Смерть"],
  ]),
  Локализации: rows([
    ["head", "Голова"],
    ["body", "Тело"],
    ["left-arm", "Левая рука"],
    ["right-arm", "Правая рука"],
    ["left-leg", "Левая нога"],
    ["right-leg", "Правая нога"],
  ]),
  "Методы создания": rows([
    ["streetrat", "Уличная крыса"],
    ["edgerunner", "Эджраннер"],
    ["complete", "Полный пакет"],
  ]),
  "Категории цен": [10, 20, 50, 100, 500, 1000, 5000, 10000].map(
    (price, i) => ({
      key: String(price),
      name: [
        "Дешёвое",
        "Обычное",
        "Ценное",
        "Премиум",
        "Дорогое",
        "Очень дорогое",
        "Роскошь",
        "Суперроскошь",
      ][i],
      description: `${price} eb${i === 7 ? " и выше" : ""}`,
    }),
  ),
  Действия: rows([
    ["attack", "Атака"],
    ["move", "Перемещение"],
    ["run", "Бег"],
    ["reload", "Перезарядка"],
    ["aim", "Прицельный выстрел"],
    ["grapple", "Захват"],
    ["choke", "Удушение"],
    ["throw", "Бросок"],
    ["stabilize", "Стабилизация"],
    ["hold", "Удержать действие"],
    ["stand", "Встать"],
    ["skill", "Применить навык"],
    ["object", "Использовать предмет"],
  ]),
  "NET-действия": rows(
    [
      "backdoor",
      "cloak",
      "control",
      "eyedee",
      "pathfinder",
      "scanner",
      "slide",
      "virus",
      "zap",
    ].map((x) => [x, x[0].toUpperCase() + x.slice(1)]),
  ),
};
addCoreExtras(core);
if (original) {
  for (const key of new Set([...Object.keys(original), ...Object.keys(core)]))
    assert.deepEqual(core[key], original[key], "Generated RED section changed: " + key);
} else fs.writeFileSync(path, JSON.stringify(core, null, 2) + "\n");
console.log(
  `${Object.keys(core.dictionaries).length} dictionaries, ${Object.values(core.dictionaries).reduce((n, a) => n + a.length, 0)} values`,
);
