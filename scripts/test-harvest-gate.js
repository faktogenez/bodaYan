"use strict";

// Модульные тесты логики активации эвента «Жатва» (порог по % готовности сбора).
// Запуск: node scripts/test-harvest-gate.js  (или `npm test`).
const assert = require("assert");
const gate = require("./harvest-gate");

let passed = 0;
function check(name, fn) {
  fn();
  passed++;
  console.log(`  PASS ${name}`);
}

function reqs() {
  return [
    { name: "Пшеница", count: 500 },
    { name: "Тростник", count: 500 }
  ];
}

console.log("harvest-gate tests");

// --- computeReadiness: базовые проверки ------------------------------------
check("пустой сбор: percent 0, done false", () => {
  const s = gate.computeReadiness([], []);
  assert.strictEqual(s.percent, 0);
  assert.strictEqual(s.done, false);
  assert.strictEqual(s.need, 0);
});

check("нулевой прогресс: percent 0, done false", () => {
  const s = gate.computeReadiness(reqs(), [0, 0]);
  assert.strictEqual(s.percent, 0);
  assert.strictEqual(s.have, 0);
  assert.strictEqual(s.need, 1000);
  assert.strictEqual(s.done, false);
});

check("половина сбора: percent 50", () => {
  const s = gate.computeReadiness(reqs(), [500, 0]);
  assert.strictEqual(s.percent, 50);
  assert.strictEqual(s.done, false);
});

check("полный сбор: percent 100, done true", () => {
  const s = gate.computeReadiness(reqs(), [500, 500]);
  assert.strictEqual(s.percent, 100);
  assert.strictEqual(s.done, true);
});

check("переполнение срезается до 100%", () => {
  const s = gate.computeReadiness(reqs(), [9999, 9999]);
  assert.strictEqual(s.percent, 100);
  assert.strictEqual(s.have, 1000);
});

check("нехватка (999 из 1000) floor -> 99%", () => {
  const s = gate.computeReadiness(reqs(), [500, 499]);
  assert.strictEqual(s.percent, 99);
  assert.strictEqual(s.done, false);
});

check("totals короче reqs: недостающее = 0", () => {
  const s = gate.computeReadiness(reqs(), [500]);
  assert.strictEqual(s.percent, 50);
  assert.strictEqual(s.resources[1].have, 0);
});

check("отрицательные значения приводятся к 0", () => {
  const s = gate.computeReadiness(reqs(), [-100, -5]);
  assert.strictEqual(s.percent, 0);
  assert.strictEqual(s.have, 0);
});

check("норма 0 считается выполненной", () => {
  const s = gate.computeReadiness([{ name: "A", count: 0 }, { name: "B", count: 10 }], [0, 5]);
  assert.strictEqual(s.resources[0].done, true);
  assert.strictEqual(s.percent, 50); // 5 из 10
});

check("все нормы 0: need 0 -> percent 0, done false", () => {
  const s = gate.computeReadiness([{ name: "A", count: 0 }], [0]);
  assert.strictEqual(s.need, 0);
  assert.strictEqual(s.percent, 0);
  assert.strictEqual(s.done, false);
});

check("remain считает остаток до нормы", () => {
  const s = gate.computeReadiness(reqs(), [500, 200]);
  assert.strictEqual(s.resources[0].remain, 0);
  assert.strictEqual(s.resources[1].remain, 300);
});

// --- evaluateActivation: условие срабатывания ------------------------------
check("ниже порога -> блок (below_threshold)", () => {
  const d = gate.evaluateActivation(reqs(), [400, 400], 100); // 80%
  assert.strictEqual(d.ready, false);
  assert.strictEqual(d.blocked, true);
  assert.strictEqual(d.percent, 80);
  assert.strictEqual(d.reason, "below_threshold");
});

check("ровно на пороге -> готово", () => {
  const d = gate.evaluateActivation(reqs(), [500, 400], 90); // 90%
  assert.strictEqual(d.ready, true);
  assert.strictEqual(d.blocked, false);
  assert.strictEqual(d.reason, "threshold_met");
});

check("выше порога -> готово", () => {
  const d = gate.evaluateActivation(reqs(), [500, 500], 80); // 100%
  assert.strictEqual(d.ready, true);
});

check("порог 0 при непустом сборе -> готово", () => {
  const d = gate.evaluateActivation(reqs(), [1, 0], 0);
  assert.strictEqual(d.ready, true);
  assert.strictEqual(d.thresholdPercent, 0);
});

check("порог 0, но сбор пуст -> блок (empty_collection)", () => {
  const d = gate.evaluateActivation([], [], 0);
  assert.strictEqual(d.ready, false);
  assert.strictEqual(d.reason, "empty_collection");
});

check("порог > 100 срезается до 100", () => {
  const d = gate.evaluateActivation(reqs(), [500, 499], 150); // 99%
  assert.strictEqual(d.thresholdPercent, 100);
  assert.strictEqual(d.ready, false);
});

check("отрицательный порог срезается до 0", () => {
  const d = gate.evaluateActivation(reqs(), [0, 0], -50);
  assert.strictEqual(d.thresholdPercent, 0);
  assert.strictEqual(d.ready, true); // 0% >= 0%
});

check("порог null/undefined -> значение по умолчанию 100", () => {
  assert.strictEqual(gate.evaluateActivation(reqs(), [500, 500], null).thresholdPercent, 100);
  assert.strictEqual(gate.evaluateActivation(reqs(), [500, 500], undefined).thresholdPercent, 100);
  assert.strictEqual(gate.evaluateActivation(reqs(), [500, 499], null).ready, false);
});

check("нечисловой порог -> значение по умолчанию 100", () => {
  const d = gate.evaluateActivation(reqs(), [500, 500], "abc");
  assert.strictEqual(d.thresholdPercent, 100);
  assert.strictEqual(d.ready, true);
});

check("все нормы 0 -> блок (zero_norm)", () => {
  const d = gate.evaluateActivation([{ name: "A", count: 0 }], [0], 100);
  assert.strictEqual(d.ready, false);
  assert.strictEqual(d.reason, "zero_norm");
});

check("reqs null -> блок (empty_collection)", () => {
  const d = gate.evaluateActivation(null, null, 100);
  assert.strictEqual(d.ready, false);
  assert.strictEqual(d.reason, "empty_collection");
});

// --- formatLogLine ----------------------------------------------------------
check("лог: блок содержит процент, порог и причину", () => {
  const d = gate.evaluateActivation(reqs(), [400, 400], 100);
  const line = gate.formatLogLine(d, "БЛОК");
  assert.match(line, /\[Мельник→Жатва\] БЛОК/);
  assert.match(line, /готовность 80% \/ порог 100%/);
  assert.match(line, /сдано 800 из 1000/);
});

check("лог: запуск помечается ЗАПУСК", () => {
  const d = gate.evaluateActivation(reqs(), [500, 500], 100);
  const line = gate.formatLogLine(d, "ЗАПУСК");
  assert.match(line, /ЗАПУСК/);
  assert.match(line, /порог достигнут/);
});

check("лог: пустой сбор -> причина «сбор пуст»", () => {
  const d = gate.evaluateActivation([], [], 100);
  assert.match(gate.formatLogLine(d), /сбор пуст/);
});

console.log(`\n${passed} проверок пройдено.`);
