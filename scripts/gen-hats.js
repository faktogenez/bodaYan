"use strict";

// ============================================================================
//  gen-hats.js — генератор клиентских моделей 4 косметических 3D-шляп.
//
//  Шляпы рендерятся на голове игрока БЕЗ клиентских модов — только ресурспак.
//
//  ВАЖНО о каналах доставки (проверено байткодом 1.16.5):
//   * Папка customnpcs монтируется модом CustomNPCs как ресурспак, но миксин
//     SimpleReloadableResourceManagerMixin2 добавляет её в TAIL метода clear(),
//     то есть ПЕРВОЙ в список. FallbackResourceManager выбирает ресурс перебором
//     С КОНЦА списка (последний добавленный = высший приоритет), поэтому у папки
//     customnpcs САМЫЙ НИЗКИЙ приоритет: новые namespace'ы она раздаёт (GUI-панели,
//     трофеи), а переопределить minecraft:item/paper НЕ может — на голове
//     остаётся ванильный «лист бумаги» (белый прямоугольник).
//   * Для override ванильного paper нужен канал с высоким приоритетом — серверный
//     ресурспак (server.properties resource-pack=). Клиент добавляет его с
//     ResourcePackInfo.Priority.TOP, что даёт высший приоритет. Этот скрипт
//     собирает такой пак в client-assets/hats-resourcepack.zip.
//
//  Как это работает на клиенте:
//   * Базовый предмет — minecraft:paper. Плагин Hats выдаёт игроку paper с
//     CustomModelData (7101..7104) и кладёт его в слот шлема.
//   * Ресурспак переопределяет assets/minecraft/models/item/paper.json и для
//     каждого значения CustomModelData подставляет модель hats:hat/<id>.
//   * Ванильный рендер HeadLayer: предмет в слоте HEAD рисуется как scale(0.625,
//     -0.625, -0.625), rotate Y 180, translate(0,-0.25,0), затем display-трансформ
//     HEAD и центрирование (-0.5,-0.5,-0.5). Отсюда: голова = куб ±6.4px в
//     пространстве модели (16px = 1 блок), верх головы на y=+6.4px, лицо — в -z.
//   * Текстуры — ванильные блоки (gold_block/black_concrete/...), поэтому
//     PNG-ассеты не нужны: пакет весит считанные килобайты.
//
//  Запуск: node scripts/gen-hats.js   (или: npm run gen:hats)
//  Пишет в 3 клиентские корзины (репо-зеркало, сборочная игровая папка, живой
//  клиент). После записи в сборочную папку нужно пересобрать манифест
//  (node scripts/publish-modpack.js) и перезапустить клиент.
// ============================================================================

const fs = require("fs");
const path = require("path");
const crypto = require("crypto");

const ROOT = path.resolve(__dirname, "..");
const CMD_BASE = 7100; // crown=7101, top_hat=7102, pirate_hat=7103, halo=7104

// Итоговый серверный ресурспак (канал с высоким приоритетом, раздаётся всем).
const ZIP_OUT = path.join(ROOT, "client-assets", "hats-resourcepack.zip");
// Стабильный URL ассета в GitHub Releases (кормится scripts/publish-modpack.js).
const ZIP_URL = "https://github.com/faktogenez/bodaYan/releases/download/hats-pack-v1/hats-resourcepack.zip";
const PACK_MCMETA = { pack: { description: "bodaYan hats", pack_format: 6 } };

// Клиентские корзины, куда раскладываем ресурспак-ассеты (как в gen-trophies).
const ROOTS = [
    path.join(ROOT, "client-assets", "customnpcs"),
    path.join(ROOT, "minecraft", "game", "customnpcs"),
    path.join(process.env.APPDATA || "", "bodaYan", "minecraft", "game", "customnpcs")
].filter(Boolean);

// --- помощники построения моделей -------------------------------------------
// Все шесть граней одного цвета (простые кубы шляп).
function allFaces(tex) {
    return {
        down: { texture: tex }, up: { texture: tex },
        north: { texture: tex }, south: { texture: tex },
        east: { texture: tex }, west: { texture: tex }
    };
}
// Кубоид: from/to задаются в «центрированной» системе автора
// (0 = центр головы, +y вверх, 16px = 1 блок), текстура — ссылка "#name".
//
// ВАЖНО: ванильный ItemRenderer.func_229111_a_ ПОСЛЕ display-трансформа модели
// делает translate(-0.5,-0.5,-0.5) — это центрирование блочных моделей,
// авторённых в пространстве 0..16 (как ванильные блоки). Поэтому переводим
// центрированные координаты в блочное пространство 0..16 (сдвиг +8 по всем
// осям): тогда translate(-0.5) компенсируется и шляпа встаёт ровно по центру
// головы. Без этого сдвига модель уносит вправо/вверх (баг «шляпа криво/влево»).
const MODEL_OFFSET = 8;
function box(from, to, tex) {
    return {
        from: [from[0] + MODEL_OFFSET, from[1] + MODEL_OFFSET, from[2] + MODEL_OFFSET],
        to: [to[0] + MODEL_OFFSET, to[1] + MODEL_OFFSET, to[2] + MODEL_OFFSET],
        faces: allFaces(tex)
    };
}

// --- 4 шляпы ----------------------------------------------------------------
const HATS = [
    {
        id: "crown", cmd: CMD_BASE + 1,
        name: "\u00A7e\u00A7lЗолотая корона",
        lore: ["\u00A77Символ власти и достатка.", "\u00A78Косметика — только визуал."],
        model: {
            parent: "minecraft:block/block",
            gui_light: "front",
            textures: {
                gold: "minecraft:block/gold_block",
                ruby: "minecraft:block/redstone_block",
                gem: "minecraft:block/diamond_block"
            },
            elements: [
                // обод
                box([-7, 4, -7], [7, 9, -6], "#gold"),
                box([-7, 4, 6], [7, 9, 7], "#gold"),
                box([-7, 4, -6], [-6, 9, 6], "#gold"),
                box([6, 4, -6], [7, 9, 6], "#gold"),
                // зубцы по углам (высокие)
                box([5.5, 9, -8.5], [8.5, 13, -5.5], "#gold"),
                box([-8.5, 9, -8.5], [-5.5, 13, -5.5], "#gold"),
                box([5.5, 9, 5.5], [8.5, 13, 8.5], "#gold"),
                box([-8.5, 9, 5.5], [-5.5, 13, 8.5], "#gold"),
                // зубцы по серединам (низкие)
                box([-1.5, 9, -8.5], [1.5, 11.5, -5.5], "#gold"),
                box([-1.5, 9, 5.5], [1.5, 11.5, 8.5], "#gold"),
                box([-8.5, 9, -1.5], [-5.5, 11.5, 1.5], "#gold"),
                box([5.5, 9, -1.5], [8.5, 11.5, 1.5], "#gold"),
                // камни
                box([-1.5, 5.5, -8], [1.5, 8, -7], "#ruby"),
                box([-1.5, 5.5, 7], [1.5, 8, 8], "#ruby"),
                box([-8, 5.5, -1.5], [-7, 8, 1.5], "#gem"),
                box([7, 5.5, -1.5], [8, 8, 1.5], "#gem")
            ]
        }
    },
    {
        id: "top_hat", cmd: CMD_BASE + 2,
        name: "\u00A78\u00A7lЦилиндр",
        lore: ["\u00A77Классика джентльмена.", "\u00A78Косметика — только визуал."],
        model: {
            parent: "minecraft:block/block",
            gui_light: "front",
            textures: {
                hat: "minecraft:block/black_concrete",
                brim: "minecraft:block/gray_concrete",
                band: "minecraft:block/red_concrete"
            },
            elements: [
                box([-9.5, 4, -9.5], [9.5, 6, 9.5], "#brim"),   // поля
                box([-6, 6, -6], [6, 17, 6], "#hat"),           // тулья
                box([-6.5, 6, -6.5], [6.5, 9.5, 6.5], "#band")  // лента
            ]
        }
    },
    {
        id: "pirate_hat", cmd: CMD_BASE + 3,
        name: "\u00A74\u00A7lПиратская шляпа",
        lore: ["\u00A77Йо-хо-хо и бутылка рома!", "\u00A78Косметика — только визуал."],
        model: {
            parent: "minecraft:block/block",
            gui_light: "front",
            textures: {
                hat: "minecraft:block/black_concrete",
                gold: "minecraft:block/gold_block",
                bone: "minecraft:block/bone_block",
                eye: "minecraft:block/coal_block"
            },
            elements: [
                box([-10, 4, -10], [10, 6, 10], "#hat"),        // поля
                box([-6, 6, -6], [6, 12, 6], "#hat"),           // тулья
                box([-10, 6, -10], [-7.5, 15, 10], "#hat"),     // левый борт
                box([7.5, 6, -10], [10, 15, 10], "#hat"),       // правый борт
                // золотая окантовка полей
                box([-10, 6, -10], [10, 6.6, -9.4], "#gold"),
                box([-10, 6, 9.4], [10, 6.6, 10], "#gold"),
                box([-10, 6, -9.4], [-9.4, 6.6, 9.4], "#gold"),
                box([9.4, 6, -9.4], [10, 6.6, 9.4], "#gold"),
                // череп спереди
                box([-2.5, 7, -7.4], [2.5, 11, -6], "#bone"),
                box([-1.9, 8.4, -7.7], [-0.6, 9.7, -7.4], "#eye"),
                box([0.6, 8.4, -7.7], [1.9, 9.7, -7.4], "#eye")
            ]
        }
    },
    {
        id: "halo", cmd: CMD_BASE + 4,
        name: "\u00A7e\u00A7lНимб",
        lore: ["\u00A77Святость и сияние.", "\u00A78Косметика — только визуал."],
        model: {
            parent: "minecraft:block/block",
            gui_light: "front",
            textures: { halo: "minecraft:block/gold_block" },
            elements: [
                box([-7, 11, -7], [7, 12.5, -6.4], "#halo"),
                box([-7, 11, 6.4], [7, 12.5, 7], "#halo"),
                box([-7, 11, -6.4], [-6.4, 12.5, 6.4], "#halo"),
                box([6.4, 11, -6.4], [7, 12.5, 6.4], "#halo")
            ]
        }
    }
];

// item/paper.json: ванильная модель + overrides по CustomModelData.
function paperModel() {
    return {
        parent: "minecraft:item/generated",
        textures: { layer0: "minecraft:item/paper" },
        overrides: HATS.map(function (h) {
            return { predicate: { custom_model_data: h.cmd }, model: "hats:hat/" + h.id };
        })
    };
}

function writeJson(file, obj) {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(obj, null, 2) + "\n", "utf8");
}

// --- сборка zip без внешних зависимостей (метод STORE) ----------------------
const CRC_TABLE = (function () {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
        let c = n;
        for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
        t[n] = c >>> 0;
    }
    return t;
})();
function crc32(buf) {
    let c = 0xffffffff;
    for (let i = 0; i < buf.length; i++) c = CRC_TABLE[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
    return (c ^ 0xffffffff) >>> 0;
}
// entries: [{ name, data }] — возвращает Buffer валидного zip-архива.
function buildZip(entries) {
    const locals = [];
    const central = [];
    let offset = 0;
    for (const e of entries) {
        const nameBuf = Buffer.from(e.name, "utf8");
        const data = Buffer.isBuffer(e.data) ? e.data : Buffer.from(e.data, "utf8");
        const crc = crc32(data);

        const lh = Buffer.alloc(30);
        lh.writeUInt32LE(0x04034b50, 0);
        lh.writeUInt16LE(20, 4);
        lh.writeUInt16LE(0x0800, 6);        // имена в UTF-8
        lh.writeUInt16LE(0, 8);             // метод 0 = STORE
        lh.writeUInt16LE(0, 10);
        lh.writeUInt16LE(0, 12);
        lh.writeUInt32LE(crc, 14);
        lh.writeUInt32LE(data.length, 18);  // сжатый размер
        lh.writeUInt32LE(data.length, 22);  // исходный размер
        lh.writeUInt16LE(nameBuf.length, 26);
        lh.writeUInt16LE(0, 28);
        locals.push(lh, nameBuf, data);

        const cd = Buffer.alloc(46);
        cd.writeUInt32LE(0x02014b50, 0);
        cd.writeUInt16LE(20, 4);
        cd.writeUInt16LE(20, 6);
        cd.writeUInt16LE(0x0800, 8);
        cd.writeUInt16LE(0, 10);
        cd.writeUInt16LE(0, 12);
        cd.writeUInt16LE(0, 14);
        cd.writeUInt32LE(crc, 16);
        cd.writeUInt32LE(data.length, 20);
        cd.writeUInt32LE(data.length, 24);
        cd.writeUInt16LE(nameBuf.length, 28);
        cd.writeUInt16LE(0, 30);
        cd.writeUInt16LE(0, 32);
        cd.writeUInt16LE(0, 34);
        cd.writeUInt16LE(0, 36);
        cd.writeUInt32LE(0, 38);
        cd.writeUInt32LE(offset, 42);
        central.push(cd, nameBuf);
        offset += lh.length + nameBuf.length + data.length;
    }
    const centralBuf = Buffer.concat(central);
    const end = Buffer.alloc(22);
    end.writeUInt32LE(0x06054b50, 0);
    end.writeUInt16LE(0, 4);
    end.writeUInt16LE(0, 6);
    end.writeUInt16LE(entries.length, 8);
    end.writeUInt16LE(entries.length, 10);
    end.writeUInt32LE(centralBuf.length, 12);
    end.writeUInt32LE(offset, 16);
    end.writeUInt16LE(0, 20);
    return Buffer.concat(locals.concat([centralBuf, end]));
}

// Содержимое серверного ресурспака: 4 модели + override paper + pack.mcmeta.
function packEntries() {
    const entries = [];
    for (const h of HATS) {
        entries.push({ name: "assets/hats/models/hat/" + h.id + ".json", data: JSON.stringify(h.model, null, 2) + "\n" });
    }
    entries.push({ name: "assets/minecraft/models/item/paper.json", data: JSON.stringify(paperModel(), null, 2) + "\n" });
    entries.push({ name: "pack.mcmeta", data: JSON.stringify(PACK_MCMETA, null, 2) + "\n" });
    return entries;
}

function main() {
    let written = 0;
    for (const root of ROOTS) {
        const assets = path.join(root, "assets");
        // 4 модели шляп
        for (const h of HATS) {
            writeJson(path.join(assets, "hats", "models", "hat", h.id + ".json"), h.model);
            written++;
        }
        // переопределение ванильного paper
        writeJson(path.join(assets, "minecraft", "models", "item", "paper.json"), paperModel());
        written++;
        // pack.mcmeta (идемпотентно)
        writeJson(path.join(root, "pack.mcmeta"), {
            pack: { description: "customnpcs map resource pack", pack_format: 6 }
        });
        written++;
        console.log("[gen-hats] " + root);
    }

    // Серверный ресурспак (высокий приоритет — реально override'ит paper).
    const zip = buildZip(packEntries());
    fs.mkdirSync(path.dirname(ZIP_OUT), { recursive: true });
    fs.writeFileSync(ZIP_OUT, zip);
    const sha1 = crypto.createHash("sha1").update(zip).digest("hex");

    console.log("[gen-hats] готово: " + written + " файлов (" + HATS.length + " модели x " + ROOTS.length + " корзины)");
    console.log("[gen-hats] шляпы: " + HATS.map(function (h) { return h.id + "=" + h.cmd; }).join(", "));
    console.log("[gen-hats] серверный ресурспак: " + ZIP_OUT + " (" + zip.length + " байт)");
    console.log("[gen-hats] URL:  " + ZIP_URL);
    console.log("[gen-hats] sha1: " + sha1);
}

main();
