"use strict";

// ============================================================================
//  gen-trophies.js — генератор ТАБЛИЦ ЛУТА трофеев из ЕДИНОГО ИСТОЧНИКА (SSOT).
//
//  Источник: world/customnpcs/scripts/ecmascript/trophy_goods.tsv
//            (колонки: id | item | name | fullname | event | coins | image | slot)
//  Цены в GUI «КУПЛЮ ТРОФЕИ» скрипт НПС (buyer_npc.js) читает из того же файла
//  в рантайме — так цена и награда берутся из одного источника.
//
//  Что генерирует: в каждом датапаке ивента — death-loot-таблицу мобов-засад
//  с ДВУМЯ трофейными позициями (редкий трофей ивента + общий «Жетон»),
//  шанс срабатывания пула = @mob_trophy_drop_chance (0.30 = 30%, редкий дроп).
//
//  Запуск:  node scripts/gen-trophies.js        (или: npm run gen:trophies)
//  Корень сервера переопределяется переменной окружения SERVER_ROOT.
//  После генерации: перезапустить сервер (Mohist не подхватывает /reload датапаки).
//
//  ВАЖНО: mcfunction НЕ умеет читать внешние конфиги в рантайме, поэтому связь
//  «SSOT → ивент» делается СБОРКОЙ (этим генератором), а не чтением на сервере.
// ============================================================================

const fs = require("fs");
const path = require("path");

// Корень сервера и путь к SSOT-таблице (относительно корня).
const SERVER_ROOT = (process.env.SERVER_ROOT || "C:/Server_Skyblock").replace(/[\\/]+$/, "");
const TSV_REL = "world/customnpcs/scripts/ecmascript/trophy_goods.tsv";

// Карта ивентов: префикс id трофея -> датапак / namespace / имя лут-таблицы мобов.
const EVENTS = [
    { key: "fb", pack: "zzz_custom_fishing", ns: "fishing_bonus", mobTable: "catch_mob" },
    { key: "gr", pack: "zzz_gold_rush",     ns: "gold_rush",     mobTable: "mining_mob" },
    { key: "wm", pack: "zzz_windmill",      ns: "windmill",      mobTable: "harvest_mob" }
];

// Идентификатор общего трофея (id в TSV), присутствующего во ВСЕХ ивентах.
const COMMON_ID = "event_common";

// Веса ролла внутри пула: Жетон доминирует, редкий трофей — редкая позиция.
// (Жетон «гарантированно присутствует в пуле» — как позиция таблицы.)
const WEIGHT_RARE = 1;
const WEIGHT_COMMON = 5;

const DEFAULT_DROP_CHANCE = 0.30;

// --- Парсинг SSOT ------------------------------------------------------------
function parseTsv(text) {
    const directives = {};
    const rows = [];
    const lines = text.split(/\r?\n/);
    for (const raw of lines) {
        const line = raw.replace(/\s+$/, "");
        if (line === "") continue;
        // Директива-параметр в комментарии: # @key value
        const dir = line.match(/^\s*#\s*@([A-Za-z0-9_]+)\s+(\S+)/);
        if (dir) { directives[dir[1]] = dir[2]; continue; }
        if (line.trim().startsWith("#")) continue;
        const cols = line.indexOf("\t") >= 0 ? line.split("\t") : line.split(",");
        const item = (cols[1] || "").trim();
        if (item === "") continue;
        rows.push({
            id: (cols[0] || "").trim(),
            item,
            name: (cols[2] || "").trim() || item,
            fullname: (cols[3] || "").trim() || (cols[2] || "").trim() || item,
            event: (cols[4] || "").trim(),
            coins: Number((cols[5] || "").trim()) || 0,
            image: (cols[6] || "").trim(),
            slot: Number((cols[7] || "").trim()) || rows.length + 1
        });
    }
    return { directives, rows };
}

// Разбор спецификации предмета: "minecraft:gold_nugget{EventTrophyCommon:1b}"
// -> { name: "minecraft:gold_nugget", tagKey: "EventTrophyCommon" }.
function parseItemSpec(spec) {
    const s = String(spec).trim();
    const br = s.indexOf("{");
    if (br < 0) return { name: s, tagKey: "" };
    const close = s.indexOf("}", br);
    const body = close > br ? s.substring(br + 1, close) : s.substring(br + 1);
    return { name: s.substring(0, br).trim(), tagKey: body.split(":")[0].trim() };
}

// NBT-тег трофея (метка + unbreakable-маскировка, как у остальных трофеев сервера).
function trophyNbt(tagKey) {
    return "{" + tagKey + ":1b,Enchantments:[{id:\"minecraft:unbreaking\",lvl:1}],HideFlags:1}";
}

function entryFor(g, rare, weight) {
    const spec = parseItemSpec(g.item);
    const color = rare ? "gold" : "yellow";
    const lore = rare
        ? [
            { text: "Редкий трофей ивента «" + g.event + "»", color: "yellow", italic: false },
            { text: "Редкий дроп с мобов-засад", color: "gray", italic: false },
            { text: "Продай НПС «КУПЛЮ ТРОФЕИ» на спавне", color: "gray", italic: false }
        ]
        : [
            { text: "Общий трофей всех ивентов", color: "yellow", italic: false },
            { text: "Падает с мобов-засад", color: "gray", italic: false },
            { text: "Продай НПС «КУПЛЮ ТРОФЕИ» на спавне", color: "gray", italic: false }
        ];
    return {
        type: "minecraft:item",
        name: spec.name,
        weight,
        functions: [
            { function: "minecraft:set_count", count: { min: 1, max: 1 } },
            { function: "minecraft:set_nbt", tag: trophyNbt(spec.tagKey) },
            { function: "minecraft:set_name", name: { text: g.fullname, color, bold: true, italic: false } },
            { function: "minecraft:set_lore", lore }
        ]
    };
}

function buildLootTable(rare, common, chance) {
    return {
        pools: [
            {
                rolls: 1,
                conditions: [
                    { condition: "minecraft:random_chance", chance }
                ],
                entries: [
                    entryFor(common, false, WEIGHT_COMMON),
                    entryFor(rare, true, WEIGHT_RARE)
                ]
            }
        ]
    };
}

// --- Основной прогон ---------------------------------------------------------
function main() {
    const tsvPath = path.join(SERVER_ROOT, TSV_REL);
    if (!fs.existsSync(tsvPath)) {
        console.error("[gen-trophies] НЕ найден SSOT: " + tsvPath);
        process.exit(1);
    }
    const { directives, rows } = parseTsv(fs.readFileSync(tsvPath, "utf8"));

    const chance = Number(directives.mob_trophy_drop_chance || DEFAULT_DROP_CHANCE);
    if (!isFinite(chance) || chance <= 0 || chance > 1) {
        console.error("[gen-trophies] Некорректный @mob_trophy_drop_chance: " + directives.mob_trophy_drop_chance);
        process.exit(1);
    }

    const common = rows.find(r => r.id === COMMON_ID);
    if (!common) {
        console.error("[gen-trophies] В TSV нет общего трофея id=" + COMMON_ID);
        process.exit(1);
    }

    console.log("[gen-trophies] SSOT: " + tsvPath);
    console.log("[gen-trophies] Шанс дропа трофея с мобов: " + chance + " (" + Math.round(chance * 100) + "%)");
    console.log("[gen-trophies] Ролл пула: Жетон вес " + WEIGHT_COMMON + " / редкий вес " + WEIGHT_RARE);

    let written = 0;
    for (const ev of EVENTS) {
        const rare = rows.find(r => r.id.indexOf(ev.key + "_") === 0 && r.id.indexOf("rare") >= 0);
        if (!rare) {
            console.error("  ! [" + ev.ns + "] не найден редкий трофей (id " + ev.key + "_rare) — пропуск");
            continue;
        }
        const table = buildLootTable(rare, common, chance);
        const outPath = path.join(
            SERVER_ROOT, "world", "datapacks", ev.pack,
            "data", ev.ns, "loot_tables", ev.mobTable + ".json"
        );
        fs.mkdirSync(path.dirname(outPath), { recursive: true });
        fs.writeFileSync(outPath, JSON.stringify(table, null, 2) + "\n", "utf8");
        written++;
        console.log("  \u2713 [" + ev.ns + "] " + rare.fullname + " + " + common.fullname +
            " -> " + path.relative(SERVER_ROOT, outPath).replace(/\\/g, "/"));
    }

    console.log("[gen-trophies] Готово. Обновлено таблиц: " + written + ". Перезапусти сервер.");
}

main();
