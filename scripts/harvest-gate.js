"use strict";

// ============================================================================
//  harvest-gate.js — ЧИСТАЯ ЛОГИКА активации эвента «Великая Жатва».
//
//  Правило: эвент запускается ТОЛЬКО когда «процент готовности» серверного
//  сбора у Мельника достиг заданного порога (#harvest-threshold в
//  miller_quests.tsv). Если ресурсов накоплено меньше — активация блокируется.
//
//  Модуль НЕ зависит от Bukkit/Java/Nashorn: это чистые функции, поэтому он
//  покрыт модульными тестами (scripts/test-harvest-gate.js, `npm test`).
//
//  ВАЖНО (определение истины): тот же алгоритм продублирован в
//  world/customnpcs/scripts/ecmascript/miller_npc.js (блок «HARVEST GATE») —
//  CustomNPCs исполняет один скрипт на НПС и не подключает внешние модули,
//  поэтому рантайм-копия неизбежна. При правке правил правьте ОБА места.
// ============================================================================

// Порог по умолчанию — 100% (эвент стартует только при полностью собранном
// сборе, что совпадает с прежним поведением). Значение читается из директивы
// #harvest-threshold в miller_quests.tsv.
var DEFAULT_THRESHOLD_PERCENT = 100;

// --- Внутренние хелперы -----------------------------------------------------
function toInt(value) {
    var n = Number(value);
    return isFinite(n) ? Math.floor(n) : 0;
}
function clampInt(value, lo, hi) {
    var n = toInt(value);
    if (n < lo) n = lo;
    if (n > hi) n = hi;
    return n;
}
function safeString(value) {
    return (value === undefined || value === null) ? "" : String(value);
}

// --- Расчёт готовности сбора -------------------------------------------------
// reqs   — массив требуемых ресурсов: [{ name, item, count }]
// totals — массив уже сданного сервером по каждому ресурсу: [число, ...]
// Возвращает:
//   {
//     percent, have, need, done,
//     resources: [{ name, count, have, remain, done }]
//   }
// Крайние случаи:
//   • норма 0 или меньше — ресурс считается выполненным (не требует сбора);
//   • сдано больше нормы — срезается до нормы (percent не превышает 100);
//   • отрицательные/дробные/NaN-значения — приводятся к целому >= 0;
//   • totals короче reqs — недостающие значения считаются нулями;
//   • пустой сбор (нет ресурсов или суммарная норма 0) — percent = 0, done = false.
function computeReadiness(reqs, totals) {
    var list = (reqs && reqs.length !== undefined) ? reqs : [];
    var have = 0, need = 0;
    var resources = [];

    for (var i = 0; i < list.length; i++) {
        var r = list[i] || {};
        var norm = toInt(r.count);
        if (norm < 0) norm = 0;

        var got = toInt(totals ? totals[i] : 0);
        if (got < 0) got = 0;
        if (got > norm) got = norm;

        var remain = norm - got;
        if (remain < 0) remain = 0;

        have += got;
        need += norm;

        resources.push({
            name: safeString(r.name !== undefined ? r.name : r.item),
            count: norm,
            have: got,
            remain: remain,
            done: (norm <= 0) || (got >= norm)
        });
    }

    var percent = (need > 0) ? Math.floor((have * 100) / need) : 0;
    if (percent > 100) percent = 100;
    if (percent < 0) percent = 0;

    return {
        percent: percent,
        have: have,
        need: need,
        done: (list.length > 0 && need > 0 && have >= need),
        resources: resources
    };
}

// --- Проверка условия активации ---------------------------------------------
// Возвращает решение гейта:
//   {
//     ready, blocked, percent, thresholdPercent, reason, state
//   }
// reason ∈ { 'threshold_met', 'below_threshold', 'empty_collection', 'zero_norm' }
function evaluateActivation(reqs, totals, thresholdPercent) {
    var threshold = (thresholdPercent === undefined || thresholdPercent === null ||
                     !isFinite(Number(thresholdPercent)))
        ? DEFAULT_THRESHOLD_PERCENT
        : clampInt(thresholdPercent, 0, 100);

    var state = computeReadiness(reqs, totals);

    var ready, reason;
    if (!state.resources || state.resources.length === 0) {
        ready = false; reason = "empty_collection";
    } else if (state.need <= 0) {
        ready = false; reason = "zero_norm";
    } else if (state.percent >= threshold) {
        ready = true; reason = "threshold_met";
    } else {
        ready = false; reason = "below_threshold";
    }

    return {
        ready: ready,
        blocked: !ready,
        percent: state.percent,
        thresholdPercent: threshold,
        reason: reason,
        state: state
    };
}

// --- Форматирование строки лога о состоянии готовности ----------------------
// verdict: 'ЗАПУСК' (готово и эвент запущен), 'ГОТОВО' (готово, но запуск не
// требовался) или 'БЛОК' (активация заблокирована из-за нехватки ресурсов).
function formatLogLine(decision, verdict) {
    var d = decision || {};
    var v = verdict || (d.ready ? "ГОТОВО" : "БЛОК");
    var reasonText = {
        threshold_met: "порог достигнут",
        below_threshold: "ниже порога",
        empty_collection: "сбор пуст",
        zero_norm: "норма равна нулю"
    }[d.reason] || safeString(d.reason);

    return "[Мельник→Жатва] " + v + " | готовность " + toInt(d.percent) + "%"
        + " / порог " + toInt(d.thresholdPercent) + "%"
        + " (" + reasonText + ", сдано " + toInt(d.state ? d.state.have : 0)
        + " из " + toInt(d.state ? d.state.need : 0) + ")";
}

var HarvestGate = {
    DEFAULT_THRESHOLD_PERCENT: DEFAULT_THRESHOLD_PERCENT,
    computeReadiness: computeReadiness,
    evaluateActivation: evaluateActivation,
    formatLogLine: formatLogLine
};

// Экспорт для Node-тестов (в Nashorn/CustomNPCs объект `module` отсутствует).
if (typeof module !== "undefined" && module.exports) {
    module.exports = HarvestGate;
}
