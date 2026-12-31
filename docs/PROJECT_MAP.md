# PROJECT_MAP — карта проекта SkyBlock «Деревня»

> Режим: **только разведка, без изменений**. Дата: 2026-12-27.
> Проект состоит из **двух независимых репозиториев/каталогов**:
> - **Лаунчер (клиент):** `c:\Users\LEO\AppleLauncher` (git: `faktogenez/bodaYan`)
> - **Сервер:** `C:\Server_Skyblock` (Mohist 1.16.5)
> Датапаки, плагины и логи живут **только на сервере**. В репозитории лаунчера их нет.

---

## 1. Дерево проекта (ключевые пути, 3 уровня)

### 1.1. Лаунчер — `c:\Users\LEO\AppleLauncher` (Electron)

```
AppleLauncher/
├─ package.json                     # v1.1.9, Electron 33 + electron-builder 26, MCLC ^3.18.2
├─ main.js  index.html              # процесс Electron + UI
├─ config/config.json               # конфиг лаунчера (offline, сервер 127.0.0.1:25565, Forge 1.16.5)
├─ src/                             # логика: updater.js, selfUpdate.js, javaRuntime.js, servers.js, nickname*, netsel.js, diagnostic.js
├─ scripts/                         # gen-manifest.js, publish-modpack.js, build-jre.js, gen-trophies.js, harvest-gate.js, тесты
├─ updater/                         # manifest.json (модпак), launcher-version.json (self-update)
├─ .github/workflows/               # windows-jre-regression.yml (CI, только workflow_dispatch)
├─ client-assets/customnpcs/.../gui # спрайты GUI (panel_*, trophy_*), кладутся в модпак (customnpcs/)
├─ mods-src/apple-autojoin/         # исходник мода-авто-захода (→ mods/apple-autojoin-1.0.0.jar)
├─ plugins-src/                     # исходники самописных плагинов: bodayan-hud, island-bounds, island-guard,
│                                   #   island-quest-holograms, explosion-guard, village-gen
├─ docs/
│  ├─ server/                       # EVENTS_LOOT.md, ECONOMY_SYSTEM.md, NPC_QUESTS.md, REPUTATION_SYSTEM.md, QUEST_SYSTEM_DEPLOY.md
│  └─ bentobox-islands/             # документация по BentoBox/BSkyBlock
├─ launcher-visuals/                # фоны/логотипы (optimized) + preview-стенд
└─ SESSION_HANDOFF.md               # журнал контекста работ (SSOT истории)
```

### 1.2. Сервер — `C:\Server_Skyblock` (Mohist 1.16.5)

```
Server_Skyblock/
├─ mohist-1.16.5-754b578e-server.jar
├─ start_server.bat / restart.bat / restart_server.ps1 / .start.bat   # запуск (см. §3)
├─ mods/                            # 26 jar (Forge-моды, см. §3)
├─ plugins/                         # Bukkit-плагины + их конфиги (BentoBox, EssentialsX, BodaYanHud, ...)
├─ config/                          # конфиги ядра
├─ world/
│  ├─ datapacks/                    # ← ВСЯ игровая логика эвентов и лута (см. §4)
│  │  ├─ zzz_custom_fishing/        # эвент «Великий поклёв» (objective fb_data)
│  │  ├─ zzz_gold_rush/             # эвент «Золотая жила»  (objective gr_data)
│  │  ├─ zzz_windmill/              # эвент «Великая Жатва» (objective wm_data)
│  │  ├─ zzz_quiz/                  # «Викторина»
│  │  ├─ zzz_server_utils/          # общий RNG + расписание эвентов (objective su_data/rng_data)
│  │  ├─ zzz_hud / zzz_event_test / bodayan_quests / bukit / _backup_* 
│  └─ customnpcs/scripts/ecmascript/# JS-скрипты НПС + их TSV-таблицы лута/цен (+ trophy_goods.tsv = SSOT)
├─ logs/                            # latest.log + архив *.log.zip (см. §5)
├─ backups/                         # backups/fishing_fix_*, loot_* (снапшоты правок)
├─ fishing_dump.txt                 # СТАРЫЙ дамп лута поклёва (устарел, см. §5)
├─ event_loots_clean.txt            # СТАРЫЙ дамп лута (устарел)
└─ SKYBLOCK_MEMORY.md               # заметки проекта (частично устарели)
```

### 1.3. Где что лежит (ответ на «где лаунчер/сервер/конфиги/плагины/датапаки/ресурспаки»)

| Что | Где |
|---|---|
| Лаунчер | `c:\Users\LEO\AppleLauncher` |
| Локальный сервер | `C:\Server_Skyblock` |
| Конфиги лаунчера | `AppleLauncher\config\config.json`, `updater\manifest.json`, `updater\launcher-version.json` |
| Конфиги сервера | `Server_Skyblock\config\`, `Server_Skyblock\plugins\<плагин>\*.yml` |
| Плагины | `Server_Skyblock\plugins\` (сборки) и `AppleLauncher\plugins-src\` (исходники самописных) |
| Датапаки (ивенты/лут) | `Server_Skyblock\world\datapacks\zzz_*` |
| Ресурспак (клиентский пакет) | `AppleLauncher\client-assets\customnpcs\` (→ `customnpcs/` в модпаке) |
| Моды | `Server_Skyblock\mods\`, исходник авто-захода — `AppleLauncher\mods-src\apple-autojoin\` |
| Логи | `Server_Skyblock\logs\latest.log` (+ архив `*.log.zip`) |
| Документация по луту | `AppleLauncher\docs\server\EVENTS_LOOT.md` |

---

## 2. Лаунчер (GitHub)

- **Путь:** `c:\Users\LEO\AppleLauncher`
- **remote origin:** `https://github.com/faktogenez/bodaYan.git`
- **Текущая ветка:** `main` (синхронизирована с `origin/main`; черновик `GEMINI_EDIT_HISTORY.md` имеет незакоммиченное изменение — не трогать).
- **Другие ветки:** `backup/b1-20261129`, `feat/skyblock-grid-b1`, `fix-v1.1.1-logo`, `gemini/remove-aquaculture`.
- **Последние 5 коммитов:**
  1. `a6eaffb` — правило мобов-засад 75% + обновление `event_bonus.json`, ч.41
  2. `2a61efe` — единое правило 45%, ч.40
  3. `957275b` — ch.39 handoff
  4. `f2a28ee` — иконки трофеев, ч.39
  5. `5d8f345` — GUI «КУПЛЮ ТРОФЕИ», ч.38

### 2.1. Сборка и публикация

- **Релиз-инструмент:** electron-builder 26 (target `portable`, x64), appId `com.bodayan.launcher`, productName `bodaYan Launcher`. Скрипты в [package.json](file:///c:/Users/LEO/AppleLauncher/package.json):
  - `dist` = `build:jre` → `electron-builder --win portable`
  - `pack`, `dist:installer` (NSIS), `manifest` (`gen-manifest.js`), `publish:modpack` (`publish-modpack.js`), `gen:trophies` (`gen-trophies.js`).
- **CI:** [windows-jre-regression.yml](file:///c:/Users/LEO/AppleLauncher/.github/workflows/windows-jre-regression.yml) — только `workflow_dispatch` (ручной): checkout → Node 22 → Temurin 17 → `npm ci` → `npm run build:jre` → `electron-builder --win portable --publish never` → `npm test`.
- **Публикация модпака:** [publish-modpack.js](file:///c:/Users/LEO/AppleLauncher/scripts/publish-modpack.js) пересобирает `updater/manifest.json`, стейджит файлы под именами ассетов (path → `a__b`), пересоздаёт GitHub-релиз тега `modpack-v2` (`--prerelease`, чтобы не стать «Latest») и заливает ассеты через `gh`.
- **Self-update лаунчера:** тянет `launcher-version.json` из `releases/latest/download` (поэтому релиз модпака помечается prerelease).

### 2.2. Что синхронизируется с сервером (и откуда)

Синхронизируются **клиентские** файлы (манифест → GitHub Releases `modpack-v2`), по [gen-manifest.js](file:///c:/Users/LEO/AppleLauncher/scripts/gen-manifest.js):

| Категория | Источник | Назначение |
|---|---|---|
| `mods/**` (jar) | локальная игровая папка разработчика (`minecraft/game/mods`) | клиентские моды |
| `customnpcs/**` | `client-assets/customnpcs/` + панели/спрайты | ресурсы GUI НПС, звуки, pack.mcmeta |
| `versions/Forge 1.16.5/Forge 1.16.5.json` | локально | version-JSON Forge |
| 4 файла `libraries/...` | локально | client slim/extra/srg + forge-client jar (нет на зеркалах) |

- `OBSOLETE_FILES` в манифесте — файлы, которые лаунчер при обновлении **удаляет** у клиентов (старый WorldEdit-CUI, старый CustomNPCs-BRP, 3 «общие» иконки трофеев).
- **Датапаки/плагины в модпак НЕ входят** — они серверные. Датапаки НЕ синхронизируются с сервером через лаунчер.
- Проверка клиент-пакета и серверных модов расходится: клиентский манифест содержит, например, `Jade`, `jei`, `apple-autojoin`, которых нет в `C:\Server_Skyblock\mods`.

---

## 3. Локальный сервер

- **Папка:** `C:\Server_Skyblock`
- **Ядро:** Mohist `mohist-1.16.5-754b578e-server.jar` — гибрид Forge+Bukkit (MC **1.16.5**, Forge **36.2.42**).
- **Java:** **Java 17** (Temurin/Adoptium). Обязательны флаги `--add-opens` (иначе Forge EventBus не создаёт ASM-обёртки).
- **Файл запуска:** [start_server.bat](file:///C:/Server_Skyblock/start_server.bat) — `java -Xms1G -Xmx3G -XX:+UseG1GC [--add-opens ...] -jar mohist-...jar nogui`. Есть также `restart.bat`, `restart_server.ps1`, `.start.bat`.

### 3.1. Моды (`C:\Server_Skyblock\mods`, 27 jar)

`AnimePets-4.6.9-1.16.5`, `Bookshelf-Forge-1.16.5-10.4.33`, `Botania-1.16.5-419`, `BotanyPots-1.16.5-7.1.41`, `Cucumber-1.16.4-4.1.10`, `CustomNPCs-1.16.5.20220515`, `ExCompressum_1.16.5-4.0.5`, `Mekanism-1.16.5-10.0.21.448`, `MekanismGenerators-1.16.5-10.0.21.448`, `MekanismTools-1.16.5-10.0.21.448`, `OreExcavation-1.8.157`, `Patchouli-1.16.4-53.3`, `appliedenergistics2-8.4.2`, `create-mc1.16.5_v0.3.2g`, `curios-forge-1.16.5-4.1.0.0`, `exnihiloae-1.16-1.0.0.2`, `exnihilomekanism-1.16-1.0.0.1`, `exnihilosequentia-1.16-20220530-185402`, `ferritecore-2.1.1-forge`, `flywheel-1.16-0.2.3`, `ironchest-1.16.5-11.2.21`, `ironfurnaces-1.16.5-2.7.7`, `observerlib-1.16.5-1.5.3`, `pipez-1.16.5-1.2.17`, `supermartijn642configlib-1.1.8-forge-mc1.16`, `supermartijn642corelib-1.1.24a-forge-mc1.16`, `worldedit-mod-7.2.5-1.16.5-fabric-forge`.

> `AnimePets-4.6.9-1.16.5` (CurseForge, sha1 `4bd6c511950e5757fe0219e51df9321032fb5f3c`) — источник питомцев магазина НПС «МАГАЗИН» (`shop_npc.js`). Мод ставится и на сервер, и на клиент (сторонний `side="BOTH"`, зависимостей нет).

### 3.2. Плагины (`C:\Server_Skyblock\plugins`)

`BentoBox-1.16.2` (+ addons `BSkyBlock-1.14.4`, `Biomes-1.14.0`, `Challenges-0.8.4`, `ControlPanel-1.13.0`, `IslandFly-1.8.1`, `Level-2.6.5-SNAPSHOT`, `Limits-1.15.5`, `Warps-1.10.2`), `EssentialsX-2.22.0` + `EssentialsXSpawn-2.22.0`, `DecentHolograms-2.10.2`, `PlaceholderAPI-2.12.3`, `TAB v5.1.0`, `Vault`, `WorldBorderPlugin-1.165.0`, `WorldEdit`, а также самописные: `BodaYanHud-1.0.0`, `IslandBounds-1.0.0`, `IslandQuestHolograms-1.0.0`, `VillageGen-1.0.0`, `IslandExplosionGuard-1.0.0` (и отключённый `IslandGuard-1.0.0.jar.disabled`).

### 3.3. Что реально загружает сервер для эвентов/лута

- **Датапаки в мире** `Server_Skyblock\world\datapacks\zzz_custom_fishing` (Поклёв), `zzz_gold_rush` (Жила), `zzz_windmill` (Жатва), `zzz_quiz` (Викторина), `zzz_server_utils` (RNG/расписание). Регистрируются через `data/minecraft/tags/functions/{load,tick}.json`.
- **Лут-таблицы эвентов** — `data/<namespace>/loot_tables/*.json` внутри этих датапаков.
- **Переопределение ванильной рыбалки** — `zzz_custom_fishing/data/minecraft/loot_tables/gameplay/fishing.json`.
- **Лут/цены НПС** — `world/customnpcs/scripts/ecmascript/*.tsv` (в т.ч. `trophy_goods.tsv` — SSOT трофеев).
- **Конфиги плагинов** — `plugins/BodaYanHud/{economy,quests,reputation,notify}.yml`, `plugins/Essentials/*`, `plugins/DecentHolograms/*` и т.д.

---

## 4. Файлы ивентов и лута (путь, формат, назначение)

Общий каркас у трёх ресурсных эвентов одинаков: `settings` / `load` / `begin_event` / `start_event` / `tick` / `update_bar` / `claim_win` / `end_event` / `ambush` / `on_<action>` + 2 лут-таблицы (бонус-пул и моб-пул).

### 4.1. «Великий поклёв» — namespace `fishing_bonus`, objective `fb_data`
Каталог: `world/datapacks/zzz_custom_fishing/data/fishing_bonus/`

| Файл | Формат | Назначение |
|---|---|---|
| `functions/settings.mcfunction` | mcfunction | все `#cfg_*`: duration=6000, warmup 2400+span 1201, `#cfg_trophy_max=10` (1%), `#cfg_ws_max=60`, `#cfg_mob_chance=750`, `#cfg_mob_cd=0`, `#cfg_mob_types=6`, `#cfg_win_coins=150` |
| `functions/load.mcfunction` | mcfunction | регистрация objectives `fb_caught/fb_data/fb_wins/coins` |
| `functions/start_event.mcfunction` | mcfunction | анти-конфликт (`server_utils:event_busy`) → `begin_event` или отложить |
| `functions/begin_event.mcfunction` | mcfunction | фактический старт, расчёт `#warmup`, баннер, bossbar |
| `functions/tick.mcfunction` | mcfunction | таймер, `#elapsed`, detect `fb_caught` → `on_catch`, `fb_win` → `claim_win`, конец |
| `functions/update_bar.mcfunction` | mcfunction | MM:SS в bossbar через `server_utils:calc_mmss` |
| `functions/on_catch.mcfunction` | mcfunction | **логика поклёва**: ролл трофея/Осколка/опыт + ролл засады |
| `functions/ambush.mcfunction` | mcfunction | спавн моба-засады (6 типов), `DeathLootTable: fishing_bonus:catch_mob` |
| `functions/claim_win.mcfunction` | mcfunction | победа: монеты + памятный трофей `[n/5]` |
| `functions/end_event.mcfunction` | mcfunction | завершение без победителя |
| `loot_tables/event_bonus.json` | JSON | **основной пул лута Поклёва** (Botania/слитки/алмазы) |
| `loot_tables/event_flowers.json` | JSON | 16 цветов Botania (вложена в `event_bonus`) |
| `loot_tables/normal.json` | JSON | обычная рыбалка (рыба, удочки, квест-предметы) |
| `data/minecraft/loot_tables/gameplay/fishing.json` | JSON | развилка: `event_bonus` если `fb_data=1`, иначе `normal` |
| `loot_tables/catch_mob.json` | JSON | лут мобов-засад: 1 пул `random_chance 0.3` → только «Жетон» |

Смежные (артефакты/легаси, в загрузке участвуют не все): `event.json` (легаси-таблица, НЕ используется), `probe1.json` (тест-проба, НЕ используется), `event.json.bak`, `catch_mob.json.orig`, `fishing_loot_table.tsv` (не .json → игрой игнорируются).

### 4.2. «Золотая жила» — namespace `gold_rush`, objective `gr_data`
`world/datapacks/zzz_gold_rush/data/gold_rush/`: `functions/{settings,load,begin_event,start_event,tick,update_bar,claim_win,end_event,ambush,on_mine,give_manual,test_bonus}`, `loot_tables/{mining_bonus.json, mining_mob.json}`.
- `on_mine.mcfunction` — ролл трофея по `time gametime` (1..10000, `#cfg_win_max=100` = 1%), бонус-лут каждый раз, ролл засады.
- `mining_bonus.json` — основной пул (Create+Mekanism+обсидиан/андезит) + 2-й пул (95% empty / 5% «Осколок Ветрокамня»).
- `mining_mob.json` — лут мобов: 1 пул `random_chance 0.3` → только «Жетон».

### 4.3. «Великая Жатва» — namespace `windmill`, objective `wm_data`
`world/datapacks/zzz_windmill/data/windmill/`: `functions/{settings,load,begin_event,claim_win,end_event,ambush,on_harvest,queue_or_start,trigger,tick,update_bar}`, `loot_tables/{harvest_bonus.json, harvest_mob.json}`.
- `on_harvest.mcfunction` — ролл `server_utils:roll_1000`: `<=10` → трофей (1%), `10<roll<=351` → бонус-лут, + ролл засады.
- `harvest_bonus.json` — основной пул (AE2+Botania+Create+Mekanism), без пустых слотов.
- `harvest_mob.json` — лут мобов: 1 пул `random_chance 0.3` → только «Жетон».
- Запуск: Мельник (`queue_or_start`/`trigger`), встаёт в очередь если эвент занят.

### 4.4. Общая инфраструктура
`world/datapacks/zzz_server_utils/data/server_utils/`: `functions/{load,tick,start_event,event_busy,roll_1000,calc_mmss,announce_event,broadcast_tip,clear_lag}`, `loot_tables/rng_1000.json`.
- `roll_1000.mcfunction` — LCG, кладёт 1..1000 в `#out rng_data` (константы в `load`: `#a=1103515245`, `#1000`, `#65536`, `#seed=424242`).
- `#sched`/`#sched_evt` — централизованное расписание (первый эвент +45 мин, период 90 мин).

---

## 5. Диагностика «Великий поклёв»

> ВАЖНО: файлы `C:\Server_Skyblock\fishing_dump.txt` и `event_loots_clean.txt` — **устаревшие снапшоты** (в них другой состав моб-лута и старые веса). Диагностика ниже построена на **текущем содержимом файлов** (прочитаны напрямую).

### 5.1. Что реально «не так» (по текущим файлам)

1. **Оставлен отладочный `tellraw` в продакшене.** [on_catch.mcfunction](file:///C:/Server_Skyblock/world/datapacks/zzz_custom_fishing/data/fishing_bonus/functions/on_catch.mcfunction#L13-L16) — строки 13–16: на **каждый** поклёв игроку выводится `[Поклёв] Ролл засады: <n> / порог: 750`. В аналогах (`gold_rush:on_mine`, `windmill:on_harvest`) этого нет. Это лишний чат-спам; вероятно, остаток отладки.

2. **Моб-таблица Поклёва приведена к правилу — но проверить две другие ветки.** Сейчас `catch_mob.json`, `mining_mob.json`, `harvest_mob.json` — все три содержат **один** пул `random_chance 0.3` и **только** «Жетон» (`sunflower{EventTrophyCommon:1b}`). Совпадает с ТЗ «редкие трофеи с мобов не падают». (В старом дампе `catch_mob.json` дополнительно содержал `nautilus_shell{FbTrophyRare}` — уже исправлено.)

3. **Тестовая/легаси-таблица, загружаемая игрой.** `probe1.json` (проба `gold_block`) и `event.json` (легаси-таблица поклёва, никем не вызывается) лежат в `loot_tables/` и являются валидными `.json` → Minecraft их загружает как лут-таблицы (бесполезно, но безвредно). Плюс игнорируемые `event.json.bak`, `catch_mob.json.orig`, `fishing_loot_table.tsv`. Это «мусор»/путаница, а не поломка.

4. **Риск неверного ID предмета.** `event_bonus.json` содержит `create:copper_ingot` (вес 6). В `fishing_loot_table.tsv`, откуда генерировался пул, прямо стоит пометка: «Уточнить ID меди для 1.16.5 перед генерацией JSON». Если ID не существует в Create 1.16.5 — этот исход ролла не выдаст предмет (или даст `missing`-предмет). Нужно подтвердить по установленной версии Create.

5. **Расхождение «опорной суммы» весов с документацией.** `EVENTS_LOOT.md` описывает основной пул как «опорное число (обычно 1000)». Фактически в [event_bonus.json](file:///C:/Server_Skyblock/world/datapacks/zzz_custom_fishing/data/fishing_bonus/loot_tables/event_bonus.json) веса: flowers 20, livingrock 10, livingwood 10, iron 8, gold 6, copper 6, diamond 3, emerald 3, ender_pearl 4, mana_diamond 2, mana_pearl 2 → **сумма 74**. Для игры это валидно (веса относительные), но документ/комментарии вводят в заблуждение. Также нет отдельного «2-го пула» (Осколок Ветрокамня в Поклёве выдаётся через `on_catch`, а не через JSON).

6. **Дрейф комментариев.** [settings.mcfunction](file:///C:/Server_Skyblock/world/datapacks/zzz_custom_fishing/data/fishing_bonus/functions/settings.mcfunction#L16) называет редкий трофей «Крюк Глубин», хотя фактический трофей — «Океан» (`trophy_goods.tsv`). Комментарий к `#cfg_ws_max=60` говорит «5%», фактически 60/1000 = 6%.

7. **Устаревшие внешние заметки.** `C:\Server_Skyblock\SKYBLOCK_MEMORY.md` и старые дампы (`fishing_dump.txt`, `event_loots_clean.txt`) описывают прежнюю механику (лут `fishing_bonus:event`, «Осколок Бездны» 0.2%, warmup и т.п.) и не соответствуют текущему коду.

### 5.2. Логи

- `C:\Server_Skyblock\logs\latest.log` — единственная ошибка, не связанная с лутом: `[Essentials] You are running a server that does not properly support Bukkit plugins...` (строка ~292). Ошибок загрузки датапаков/лут-таблиц нет.
- В логе виден ручной запуск эвента: `bodayan issued server command: /function fishing_bonus:start_event` → `Executed 49 commands from function 'fishing_bonus:start_event'` (строки ~632–633). Т.е. эвент стартует.
- Ошибок по `fishing_bonus`/`windmill`/`gold_rush`/`loot_table` в `latest.log` **не найдено**.

### 5.3. Что нужно для исправления (по кандидатам выше)

- Убрать/выключить `tellraw` в `on_catch.mcfunction` (стр. 13–16).
- Подтвердить корректность `create:copper_ingot` для Create 1.16.5; при необходимости заменить/удалить.
- (Опционально, по решению) перенести артефактные файлы `probe1.json`, `event.json`, `*.bak`, `*.orig`, `*.tsv` из `loot_tables/`.
- Синхронизировать комментарии/доки (`settings.mcfunction`, `EVENTS_LOOT.md`, `SKYBLOCK_MEMORY.md`) с фактическими весами и именами трофеев.
- **Причина «поломки» из ТЗ пока НЕ подтверждена** — правки, найденные в файлах, выглядят как рабочее состояние. Требуется симптом от пользователя (что именно «не работает»: не выдаётся лут / не падает трофей / не стартует эвент / чат-спам).

### 5.4. «Золотая Жила» и «Жатва» — одинаково или нет?

**Одинаково (можно переиспользовать):**
- Шаблон `ambush.mcfunction`: `#mtype = #mroll % #cfg_mob_types`, `#mroll <= #cfg_mob_chance(=750)`, `PersistenceRequired:1b`, `DeathLootTable:<ns>:<mob_table>`, JSON-`CustomName`, `playsound`.
- Шаблон моб-таблицы: 1 пул, `random_chance 0.3`, только «Жетон».
- Блок `settings.mcfunction` (duration 6000, warmup 2400+1201, mob_chance 750, mob_cd 0, mob_types 6, win_coins 150).
- `claim_win` (монеты + `[n/5]` памятные трофеи), `update_bar` (MM:SS), `start_event` (анти-конфликт), `tick`.

**Различия:**
- **Источник триггера:** Поклёв — переопределение `gameplay/fishing.json` (по флагу `fb_data=1`); Жила — `gold_rush:on_mine`; Жатва — `windmill:on_harvest` (+ `queue_or_start`/`trigger` от Мельника).
- **RNG трофея:** Жила использует `time query gametime % 10000` (1..10000), Поклёв и Жатва — общий `server_utils:roll_1000` (1..1000).
- **Выдача основного пула:** Поклёв — гарантированно через `fishing.json`; Жила — гарантированно каждый раз из `mining_bonus`; Жатва — по окну `10 < roll <= 351`.
- **«Осколок Ветрокамня»:** в Поклёве — окно в `on_catch` (`10<roll<=60`); в Жиле — 2-й пул `mining_bonus` (5%); в Жатве — **нет**.

---

## 6. Открытые вопросы (что не удалось найти/проверить)

1. **Какой именно симптом «сломан» в «Великом поклёве»?** В текущих файлах логика выглядит рабочей; конкретной поломки в логах нет. Нужен симптом (лут не выдаётся? трофей не падает? эвент не стартует? спамит чат?).
2. **`create:copper_ingot`** — существует ли этот ID в установленном Create `create-mc1.16.5_v0.3.2g`? (в TSV есть пометка «уточнить»).
3. **Комментарий про 75%:** в `EVENTS_LOOT.md` и в заголовке ТЗ фигурируют и 45%, и 75%. По коду сейчас — **75%** (`#cfg_mob_chance=750`). Какое значение — эталонное?
4. **Вес основного пула:** документация оперирует «суммой 1000», фактическая сумма в `event_bonus.json` = 74. Какой набор весов — целевой?
5. **Ссылки на легаси-таблицы:** используются ли где-то `fishing_bonus:event` и `probe1` (напр., в других датапаках/командах)? По прочитанным файлам — нет.
6. **Переименование трофея:** в коде/лore встречаются «Крюк Глубин»/«Крюк Первого Улова»/«Океан». Какая формулировка каноническая?
7. **Незакоммиченное изменение** `GEMINI_EDIT_HISTORY.md` в репозитории лаунчера — чей это черновик и нужно ли его трогать (сейчас не трогал).
8. **Расхождение клиент/сервер модов** (в манифесте лаунчера есть `Jade`, `jei`, `apple-autojoin`, которых нет в `mods/` сервера) — это задумано?
