const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const { assetName } = require("./assetName");

// Генерация updater/manifest.json из локальной игровой папки.
// Считает sha1 + размер каждого файла и формирует прямые ссылки на GitHub Releases.
//
// Соглашение об именах ассетов: GitHub Releases не поддерживает "/" в именах,
// поэтому имя ассета = путь с заменой "/" на "__" (например mods/foo.jar → mods__foo.jar).
// Лаунчер раскладывает файлы по полю "path", поэтому имя ассета не влияет на размещение.
//
// Использование:
//   node scripts/gen-manifest.js [--game-dir <путь>] [--base-url <url>] [--out <файл>]

const ROOT = path.resolve(__dirname, "..");

// Что включаем в модпак (клиентский контент).
// Каталоги обходим рекурсивно; отдельные файлы добавляем точечно.
// libraries/assets/base-версию клиента MCLC качает сам, поэтому их не публикуем.
const INCLUDE_DIRS = ["mods", "customnpcs"];
// Точечно включаем version JSON Forge и 4 локально-генерируемые библиотеки Forge.
// У них в version JSON относительные artifact.url (напр. "/libraries/net/minecraft/..."),
// которых нет на публичных зеркалах — MCLC не может их скачать (см. отчёт об ошибке
// 2026-11-20). Поэтому раскладываем их сами через манифест.
const INCLUDE_FILES = [
  "versions/Forge 1.16.5/Forge 1.16.5.json",
  "libraries/net/minecraft/client/1.16.5-20210115.111550/client-1.16.5-20210115.111550-slim.jar",
  "libraries/net/minecraft/client/1.16.5-20210115.111550/client-1.16.5-20210115.111550-extra.jar",
  "libraries/net/minecraft/client/1.16.5-20210115.111550/client-1.16.5-20210115.111550-srg.jar",
  "libraries/net/minecraftforge/forge/1.16.5-36.2.42/forge-1.16.5-36.2.42-client.jar"
];

// «Устаревшие» файлы: удалены из модпака, но могли остаться у клиентов, обновлявшихся ранее.
// Лаунчер при обновлении удаляет их из игровой папки (см. src/updater.js → runUpdate).
// Пути — относительно игровой папки, как в поле "path" файлов.
const OBSOLETE_FILES = [
  "mods/WorldEdit-CUI-FE3-1.16.5-3.0.9.jar",
  "mods/CustomNPCs-1.16.5-BRP-0.0.27.jar",
  // Спрайты старого набора из 6 трофеев (по 2 на эвент). В финальном наборе 2x2
  // используются только trophy_<id>_rare.png + trophy_event_common.png, поэтому
  // «общие» спрайты удалены из модпака, а у клиентов — вычищаются при обновлении.
  "customnpcs/assets/customnpcs/textures/gui/trophy_fb_common.png",
  "customnpcs/assets/customnpcs/textures/gui/trophy_gr_common.png",
  "customnpcs/assets/customnpcs/textures/gui/trophy_wm_common.png"
];

const DEFAULT_BASE_URL = "https://github.com/faktogenez/bodaYan/releases/download/modpack-v2";

function parseArgs(argv) {
  const args = { gameDir: path.join(ROOT, "minecraft", "game"), baseUrl: DEFAULT_BASE_URL, out: path.join(ROOT, "updater", "manifest.json") };
  for (let i = 0; i < argv.length; i++) {
    const key = argv[i];
    const val = argv[i + 1];
    if (key === "--game-dir" && val) { args.gameDir = path.resolve(val); i++; }
    else if (key === "--base-url" && val) { args.baseUrl = val.replace(/\/+$/, ""); i++; }
    else if (key === "--out" && val) { args.out = path.resolve(val); i++; }
  }
  return args;
}

function sha1File(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash("sha1");
    const stream = fs.createReadStream(filePath);
    stream.on("data", (d) => hash.update(d));
    stream.on("end", () => resolve(hash.digest("hex")));
    stream.on("error", reject);
  });
}

function walk(dir) {
  const out = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, entry.name);
    if (entry.isDirectory()) out.push(...walk(p));
    else out.push(p);
  }
  return out;
}

(async () => {
  const { gameDir: GAME_DIR, baseUrl: BASE_URL, out: OUT } = parseArgs(process.argv.slice(2));

  if (!fs.existsSync(GAME_DIR)) {
    console.error("[manifest] игровая директория не найдена:", GAME_DIR);
    process.exit(1);
  }

  const queue = [];

  for (const inc of INCLUDE_DIRS) {
    const dir = path.join(GAME_DIR, inc);
    if (!fs.existsSync(dir)) {
      console.warn("[manifest] нет каталога, пропуск:", dir);
      continue;
    }
    queue.push(...walk(dir));
  }

  for (const rel of INCLUDE_FILES) {
    const full = path.join(GAME_DIR, rel.split("/").join(path.sep));
    if (!fs.existsSync(full)) {
      console.warn("[manifest] нет файла, пропуск:", full);
      continue;
    }
    queue.push(full);
  }

  const files = [];
  for (const full of queue) {
    const rel = path.relative(GAME_DIR, full).split(path.sep).join("/");
    files.push({
      path: rel,
      url: `${BASE_URL}/${assetName(rel)}`,
      sha1: await sha1File(full),
      size: fs.statSync(full).size
    });
  }

  fs.mkdirSync(path.dirname(OUT), { recursive: true });
  fs.writeFileSync(OUT, JSON.stringify({ version: 1, obsolete: OBSOLETE_FILES, files }, null, 2) + "\n");
  console.log("[manifest] игровая директория:", GAME_DIR);
  console.log("[manifest] base-url:", BASE_URL);
  console.log("[manifest] записано:", OUT);
  console.log("[manifest] файлов:", files.length);
  console.log("[manifest] устаревших (к удалению у клиентов):", OBSOLETE_FILES.length);
  for (const rel of OBSOLETE_FILES) {
    console.log(`  obsolete: ${rel}`);
  }
  for (const f of files) {
    console.log(`  ${f.path}  ${f.size} Б  ${f.sha1.slice(0, 12)}…  → ${f.url.split("/").pop()}`);
  }
})().catch((err) => {
  console.error("[manifest] ошибка:", err.message);
  process.exit(1);
});
