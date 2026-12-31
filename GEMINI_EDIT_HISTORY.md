# GEMINI EDIT HISTORY — Журнал действий ассистента (ветка gemini/remove-aquaculture)

## Запись 2026-12-04 — Удаление мода Aquaculture (1.16.5) из клиента и сервера

### 1. Контекст и ветвление
- Исходная ветка: `feat/skyblock-grid-b1` (коммит `bb82ea8`).
- Создана точка отката: тег `backup-before-aquaculture`.
- Создана и активирована ветка: `gemini/remove-aquaculture`.

### 2. Выполненные действия
1. Проверен репозиторий `C:\Users\LEO\AppleLauncher` и найдены упоминания `aquaculture` (сам JAR в `minecraft\game\mods\Aquaculture-1.16.5-2.1.23.jar` и записи в `SESSION_HANDOFF.md`).
2. Удалён клиентский файл `C:\Users\LEO\AppleLauncher\minecraft\game\mods\Aquaculture-1.16.5-2.1.23.jar`.
3. Проверен `C:\Users\LEO\AppleLauncher\updater\manifest.json` и серверная папка `C:\Server_Skyblock\mods` — обнаружены JAR на сервере и запись в манифесте.
4. Удалён серверный файл `C:\Server_Skyblock\mods\Aquaculture-1.16.5-2.1.23.jar`.
5. Перегенерирован `C:\Users\LEO\AppleLauncher\updater\manifest.json` через `node C:\Users\LEO\AppleLauncher\scripts\gen-manifest.js` (49 -> 48 файлов).

### 3. Результаты и проверка
- `Test-Path "C:\Users\LEO\AppleLauncher\minecraft\game\mods\Aquaculture-1.16.5-2.1.23.jar"` -> `False`.
- Серверный `Aquaculture-1.16.5-2.1.23.jar` удалён из `C:\Server_Skyblock\mods`.
- Поиск `aquaculture` в `C:\Users\LEO\AppleLauncher\updater\manifest.json` -> пусто (0 совпадений).

### 4. Текущий статус
- Локально мод удалён на клиенте и сервере, манифест актуализирован.
- Далее по плану: публикация/обновление релиза `modpack-v2` (при необходимости) и проверка запуска сервера и клиента без ошибок.

### 5. Проблемы и открытые вопросы
- Прямая запись файлов агентом в этом диалоге недоступна, поэтому файл истории создаётся этой командой в PowerShell.
- Напоминание: старый JAR у уже установленных копий лаунчера может остаться в `%APPDATA%\bodaYan\minecraft\game\mods`, пока не очищен вручную или через логику апдейтера.

## Запись 2026-12-04 (продолжение) — Обновление релиза modpack-v2 и проверка лаунчера

- Удалён старый ассет `mods__Aquaculture-1.16.5-2.1.23.jar` из релиза `modpack-v2` (`faktogenez/bodaYan`) и перезалит обновлённый `updater/manifest.json`.
- Проверена очистка `%APPDATA%\bodaYan\minecraft\game\mods` от старого JAR и повторный запуск лаунчера.

## Запись 2026-12-27 — Баланс лут-таблицы fishing_bonus (event_bonus.json)

### 1. Контекст и резервная копия
- Исходный файл: `C:\Server_Skyblock\world\datapacks\zzz_custom_fishing\data\fishing_bonus\loot_tables\event_bonus.json`
- Бэкап: `C:\Server_Skyblock\backups\loot_20261227_011846\event_bonus.json.bak`

### 2. Выполненные действия
1. Снижен вес `minecraft:iron_ingot` в `event_bonus.json` (280 -> 90).
2. Количество за один прок `minecraft:iron_ingot` уменьшено до `1`.
3. Остальные записи (включая `minecraft:nautilus_shell`, `minecraft:prismarine_shard` и пул Botania) сохранены без изменений.

### 3. Проверка после применения
- Выполнить в игре/консоли `/reload`.
- Проверить отсутствие ошибок в `logs\latest.log` и протестировать улов во время `fishing_bonus`.

## Запись 2026-12-27 — Запись таблицы лутов с % и правилом Жетона

### 1. Контекст и резервная копия
- Файл таблицы: `C:\Server_Skyblock\world\datapacks\zzz_custom_fishing\data\fishing_bonus\loot_tables\fishing_loot_table.tsv`
- Бэкап (если файл уже существовал): `C:\Server_Skyblock\backups\loot_table_20261227_180904\fishing_loot_table.tsv.bak`

### 2. Выполненные действия
1. Записана редактируемая TSV-таблица лутов с колонкой `chance_pct` (включая Botania, цветы, камни жизни, жизнедерево, железо/золото/медь, алмаз, изумруд, жемчуг эндера, манаалмаз, жемчуг маны, Трофей, Жетон Эвента, Мобы).
2. Зафиксировано правило: **Жетон Эвента (30%)** выдаётся только с мобов (`mob_only`), просто так с рыбалки не даётся.

### 3. Проверка после применения
- Проверить содержимое `fishing_loot_table.tsv` и выполнить `/reload`.

## Запись 2026-12-27 — Фикс event_bonus.json (без призмарина) и диагностика ambush

### 1. Контекст и резервная копия
- Бэкап: `C:\Server_Skyblock\backups\fishing_fix_20261227_182202`
- Изменены: `event_bonus.json`, `on_catch.mcfunction`

### 2. Выполненные действия
1. Из `event_bonus.json` полностью удалены `minecraft:prismarine_shard` и `minecraft:nautilus_shell` (без NBT); добавлены ровно согласованные позиции (цветы Botania, livingrock, livingwood, железо, золото, медь, алмаз, изумруд, жемчуг эндера, манаалмаз, жемчуг маны). Жетон Эвента остаётся только в `catch_mob.json` (30%).
2. В `on_catch.mcfunction` убрана выдача `prismarine_shard` (Осколок Ветрокамня) и добавлен вывод `#mroll / #cfg_mob_chance` в чат при каждом улове для проверки спавна мобов без прогрева и кулдауна.

### 3. Проверка
- Выполнить `/reload`, затем `/function event_test:start_fishing` и сделать 3–5 уловов.

## Запись 2026-12-27 — Замена ID меди и проверка ambush

### 1. Контекст и резервная копия
- Бэкап: `C:\Server_Skyblock\backups\fishing_fix2_20261227_183246`
- Изменён: `event_bonus.json`

### 2. Выполненные действия
1. Заменён отсутствующий ID `mekanism:ingot_copper` на `create:copper_ingot` в `event_bonus.json`.
2. Запрошена проверка `logs\latest.log` на ошибки лут-таблиц и вызовов `ambush`.
