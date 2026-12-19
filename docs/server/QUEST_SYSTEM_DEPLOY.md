# Перенос системы квестов и уведомлений на новые серверы (Анархия, Магия)

> **Назначение:** инструкция «что и куда скопировать», чтобы развернуть отработанную
> систему квестов (`BodaYanHud` + `notify.yml` + НПС-скрипты) на новом сервере **без
> правок кода плагина**. Система построена по принципу «правило — в конфиге, код —
> универсальный», поэтому добавление любого нового НПС/квеста = новая секция конфига.
>
> **Эталон (откуда копируем):** сервер `C:\Server_Skyblock` (Mohist 1.16.5).
> **Скрипты-источник (git-репо лаунчера):** `c:\Users\LEO\AppleLauncher\plugins-src\bodayan-hud\`.

---

## 1. Из чего состоит система

| Компонент | Роль | Где «истина» (правим) | Где работает (деплой) |
|-----------|------|-----------------------|-----------------------|
| Плагин `BodaYanHud` | Движок квестов, уведомлений, рейтинга, спавна | `plugins-src/bodayan-hud/src/…/BodaYanHud.java` + `res/` | `<сервер>/plugins/BodaYanHud-1.0.0.jar` |
| `notify.yml` | **Правила уведомлений** о завершении квестов (по одному на `source`) | `plugins-src/bodayan-hud/res/notify.yml` | `<сервер>/plugins/BodaYanHud/notify.yml` |
| `quests.yml` | **Островные квесты** (список, блоки, награды). Эталон: **123 квеста в 41 блоке** (`block-size: 3`), порядок ваниль→Ex Nihilo→Create→Mekanism→AE2→Botania→jetpack. Требования можно задавать **модовыми** namespaced-id (`create:…`, `mekanism:…`, `appliedenergistics2:…`, `botania:…`) | `plugins-src/bodayan-hud/res/quests.yml` | `<сервер>/plugins/BodaYanHud/quests.yml` |
| Датапак `bodayan_quests` | Достижения-«тосты» (плашка справа сверху) | **генерируется плагином автоматически** | `<папка мира>/datapacks/bodayan_quests/` |
| НПС-скрипты `*_npc.js` | Логика НПС CustomNPCs (квест, награда, вызов движка) | `C:\Server_Skyblock\world\customnpcs\scripts\ecmascript\` | та же папка `<мир>/customnpcs/scripts/ecmascript/` |
| Таблицы `*_loot.tsv`, `*_quests.tsv` | Редактируемые таблицы награды/сбора для НПС | там же, рядом со скриптами | там же |

**Ключевая идея:** НПС-скрипт **не знает**, какую плашку показать. Он лишь вызывает
единый ключ:

```
/bhud notify <source> <player> [detail]
```

Тип уведомления (`toast`/`subtitle`/`title`/`chat`/`broadcast`/`none`), тексты, иконка,
«глобально ли» и метка чата берутся из `notify.yml` по ключу `source`. Поэтому новый
сервер/НПС настраивается **только конфигом**.

---

## 2. Перенос на новый сервер — пошагово

### Шаг 1. Собрать плагин под новый сервер
1. Откройте `plugins-src/bodayan-hud/build.ps1`.
2. В строке `$Server = "C:\Server_Skyblock"` укажите путь к **новому** серверу
   (оттуда берутся `libraries\…\<mohist>.jar` и `plugins\PlaceholderAPI-*.jar` для компиляции).
3. Соберите и разложите:
   ```powershell
   powershell -ExecutionPolicy Bypass -File plugins-src\bodayan-hud\build.ps1 -Deploy
   ```
   Результат: `<новый сервер>\plugins\BodaYanHud-1.0.0.jar`.

### Шаг 2. Разложить конфиги
- При первом старте плагин **сам** создаст `<сервер>\plugins\BodaYanHud\notify.yml` и
  `quests.yml` из ресурсов внутри jar (`saveResource(..., false)` не перезаписывает уже
  существующие файлы — ваши правки сохраняются при обновлении jar).
- Либо заранее скопируйте готовые `notify.yml` / `quests.yml` из
  `<сервер>\plugins\BodaYanHud\` на новое место.

### Шаг 3. Разложить НПС-скрипты и таблицы
Скопируйте из `…\world\customnpcs\scripts\ecmascript\` в такую же папку нового мира:
- скрипты: `fisher_npc.js`, `engineer_npc.js`, `miller_npc.js`, `seller_npc.js`;
- таблицы: `fisher_loot.tsv`, `engineer_loot.tsv`, `miller_loot.tsv`, `miller_quests.tsv`,
  `seller_goods.tsv`.
> Скрипты привязаны к конкретной НПС-сущности в игре (CustomNPCs). На новом сервере
> назначьте скрипт нужной НПС через интерфейс CustomNPCs (как на эталонном сервере).

### Шаг 4. Датапак тостов — автоматически
Плагин при старте/`/bhud reload` сам создаёт `<папка мира>\datapacks\bodayan_quests\`
и наполняет его достижениями из `quests.yml` + `notify.yml` (для источников `type: toast`),
затем применяет через `Bukkit.reloadData()`. **Ручных действий не требуется.**
Правильный путь вычисляется переносимо (через фактическую папку мира) — см. раздел 6.

### Шаг 5. Зависимости
- **PlaceholderAPI** (softdepend) — для `%bodayanhud_*%` и сайдбара TAB.
- **CustomNPCs** — для НПС-скриптов.
- **TAB** / **DecentHolograms** — опционально (сайдбар/голограмма).

### Шаг 6. Применить и проверить
- Перезапустите сервер (jar + ECMAScript-скрипты грузятся при старте).
- Проверьте: `/bhud status` → список квестов и **все правила уведомлений с типами**
  (напр. `island→toast, fisher→toast, engineer→toast, miller→subtitle`).
- Проверьте модовые id требований: `/bhud mat <id>` → `RESOLVED = <MATERIAL>` (см. 6.1).

---

## 3. Добавить НОВОГО НПС (новый сервер / новый квест) — без правок кода

### 3.1. Добавить правило уведомления (1 секция в `notify.yml`)
```yaml
notifications:
  # ... существующие ...

  # Новый НПС «Кузнец»: индивидуальная плашка-тост
  blacksmith:
    type: toast
    tag: "Кузнец"
    label: "Заказ Кузнеца"
    icon: "minecraft:anvil"
    toast:
      description: "§eКузнец §8• §7Заказ выполнен"
    chat:
      enabled: false
      format: "§8[§6Кузнец§8] §a✔ §fЗаказ выполнен §7— награда: §f{detail}"
```
Применить без рестарта: `/bhud reload`.

### 3.2. Вызвать движок из скрипта НПС (1 строка)
Скопируйте в новый `*_npc.js` функцию-обёртку (идентична во всех скриптах) и вызовите её
в момент завершения квеста:
```js
function notifyQuestComplete(p, source, detail) {
    var ok = false;
    try {
        var cmd = "bhud notify " + source + " " + p.getName() + (detail ? " " + detail : "");
        ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
    } catch (e) { ok = false; }
    if (!ok) { p.message("§a✔ §fКвест выполнен! §7" + (detail ? detail : "")); } // резерв
    return ok;
}

// в момент сдачи квеста:
notifyQuestComplete(p, "blacksmith", "+120 монет");
```
> `source` в вызове **обязан совпадать** с именем секции в `notify.yml`. Больше ничего
> менять не нужно.

---

## 4. Изменить тип уведомления у любого НПС — только конфиг

| Что нужно | Как (правка `notify.yml`) |
|-----------|---------------------------|
| Плашка справа сверху (индивидуально) | `type: toast` + блок `toast.description` |
| Глобальный subtitle (всем) | `type: subtitle` + `global: true` + `title`/`subtitle` |
| Крупный заголовок (всем) | `type: title` + `global: true` |
| Только чат | `type: chat` (или `broadcast` — всем) |
| Не показывать | `type: none` |
| **Добавить** чатовую строку к плашке | `chat.enabled: true` (по умолчанию **false** — чтобы не дублировать) |
| Изменить метку чата | `chat.format` (метка `[{tag}]` задаётся здесь) |

После правки — `/bhud reload` (или рестарт). **Код не трогается.**

---

## 5. Маркировка чатовых сообщений по типу квеста

В `notify.yml` у каждого правила есть `chat.format` с готовой меткой источника:
`[Острова]`, `[Рыбак]`, `[Инженер]`, `[Мельница]`. Это и даёт «явную маркировку»:
игрок по префиксу видит, к какому НПС/типу относится завершённый квест. Для нового НПС
метка добавляется в его `chat.format` (см. 3.1) — **унифицированно**, без правок логики.
По умолчанию `chat.enabled: false` (индивидуальная плашка, без спама в общий чат).

---

## 6. Урок: путь датапака (учтено в коде, важно знать)

Датапак достижений **обязан** лежать в `<папка основного мира>\datapacks\bodayan_quests`.
Ранее плагин строил путь как `Bukkit.getWorldContainer()` + имя мира, но на **Mohist**
`getWorldContainer()` уже возвращает папку мира → датапак уходил в ошибочную
`world\world\datapacks\…` и **сервер его не грузил** (тост-плашки не появлялись).
Исправлено: путь строится от `Bukkit.getWorlds().get(0).getWorldFolder()` (переносимо на
Mohist/Paper/Spigot). **Диагностика:** в `latest.log` при старте/`/bhud reload` пишется
`Датапак достижений обновлён: <путь> (достижений: N).` — сверяйте путь с реальной папкой мира.

---

## 6.1. Модовые предметы в требованиях квестов (namespaced-id)

На **Mohist/Forge** модовые предметы доступны как обычные `Bukkit.Material` (реестр
расширен модами; на эталонном сервере `Material.values().length = 3576`). Поэтому в
`quests.yml` поле `material` принимает **либо** ванильный материал (`STONE`, `OAK_LOG`,
`IRON_INGOT`), **либо** модовый **namespaced-id** в кавычках:

```yaml
  - id: andesite_alloy
    label: Андезитовый сплав
    material: "create:andesite_alloy"
    amount: 2
    reward-reputation: 120
    reward-xp: 20

  - id: jetpack
    label: "&6★ РЕАКТИВНЫЙ РАНЕЦ"
    material: "mekanism:jetpack"
    amount: 1
    reward-commands: [ "give %player% minecraft:nether_star 1" ]
    reward-label: "&6★ Полёт между островами!"
```

**Как движок резолвит id** (`resolveMaterial()`): 1) `Material.matchMaterial(s)`;
2) `Material.valueOf(s.toUpperCase().replace(':', '_'))`; 3) скан `Material.values()` по
`getKey().toString()`. Модовые предметы на практике находятся **только стратегией 3**
(1–2 отдают `null`). Неизвестный id → при загрузке `quests.yml` в `latest.log` пишется
`Неизвестный предмет квеста '<id>': …`, а квест **пропускается**.

**Валидация перед/после деплоя — встроенная команда** (не требует правки кода):

```
/bhud mat <itemId>          # напр. /bhud mat mekanism:jetpack
```

Вывод показывает результат каждой из 3 стратегий и итог `RESOLVED = <MATERIAL>`
(или `RESOLVED = null`, если id неверный). **Рекомендация:** после правки `quests.yml`
прогнать все модовые id через `/bhud mat` (эталон: 101 id из цепочки — все RESOLVED, 0 ошибок).
Быстрый пакетный способ (PowerShell + mcrcon):

```powershell
$q = 'plugins-src\bodayan-hud\res\quests.yml'
$ids = Select-String -Path $q -Pattern 'material:\s*"([a-z0-9_]+:[a-z0-9_]+)"' -AllMatches |
       ForEach-Object { $_.Matches } | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
foreach ($id in $ids) {
  $out = & .\mcrcon.exe -H 127.0.0.1 -P 25575 -p <пароль> "bhud mat $id"
  $res = ($out | Select-String 'RESOLVED = (\S+)').Matches.Groups[1].Value
  if (-not $res -or $res -eq 'null') { "BAD $id" }
}
```

**Важно про награды модовыми предметами:** на пустом острове недоступные стартеры
(прессы AE2, мистические цветки Botania и т.п.) выдаются через `reward-commands`
(`give %player% <namespaced-id> <n>`) — этот синтаксис `give` тоже требует корректного
namespaced-id (проверяйте `/bhud mat`-ом).

---

## 7. Чек-лист развёртывания на новом сервере (Анархия / Магия)

- [ ] В `build.ps1` указан путь нового сервера; `build.ps1 -Deploy` прошёл без ошибок.
- [ ] `<сервер>\plugins\BodaYanHud-1.0.0.jar` на месте; установлены зависимые плагины (PAPI, CustomNPCs).
- [ ] НПС-скрипты и TSV-таблицы скопированы в `<мир>\customnpcs\scripts\ecmascript\`.
- [ ] НПС-сущности в игре привязаны к соответствующим скриптам.
- [ ] Сервер перезапущен; в логе есть строка `Датапак достижений обновлён: <папка мира>\datapacks\bodayan_quests (достижений: N)`.
- [ ] `/bhud status` показывает квесты и все правила с корректными типами.
- [ ] **Модовые id требований** проверены `/bhud mat <id>` (все `RESOLVED`, 0 `null`); в `latest.log` нет строк `Неизвестный предмет квеста`.
- [ ] Серверная копия `<сервер>/plugins/BodaYanHud/quests.yml` синхронизирована с `res/quests.yml` (иначе правки не применяются — `saveResource(..., false)` файл не перезаписывает).
- [ ] Каждому НПС настроена секция `notifications.<source>` (совпадает с `source` в скрипте).
- [ ] Плашки/сабтитлы/чат ведут себя как задумано (без дублей).

---

## 8. Проверка расширяемости (регресс-тест)

1. Добавьте в `notify.yml` тестовую секцию `notifications.<новый_ключ>` (любой тип).
2. `/bhud reload`.
3. `bhud notify <новый_ключ> <ник> тест` → появляется уведомление заданного типа.
4. Убедитесь, что **код плагина не менялся** — новое правило работает из конфига.

> Так же переносится на любой будущий сервер: скопировать jar + конфиги + НПС-скрипты,
> отредактировать `notify.yml`/`quests.yml` под контент сервера — и система готова.
