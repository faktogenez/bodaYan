# Система репутации (экономика квестов Острова и НПС)

> **Назначение:** справочник для команды разработчиков по игровой экономике сервера.
> Валюта «Рубины» полностью переименована в **очки Репутации**. Документ описывает
> хранилище данных, настройку названия валюты, расширяемую систему источников
> заработка и интеграцию с таблицей лидеров.
>
> **Главный принцип:** всё, что связано с валютой (название, источники, значения),
> настраивается в **одном файле** `plugins/BodaYanHud/reputation.yml` — без правки кода
> плагина и скриптов.

---

## 1. Хранилище данных (scoreboard objectives)

Вся экономика хранится в **объективах главного scoreboard** (не в отдельных БД).
**Имена объективов — БЕЗ символа `_`** (требование PlaceholderAPI вида
`%objective_scorep_<obj>%`, иначе плейсхолдер не резолвится).

| Objective | Тип | Назначение |
|-----------|-----|-----------|
| `reputation` | dummy | **Текущий баланс** репутации. Убывает при тратах. |
| `reptotal` | dummy | **Всего заработано** репутации. Никогда не убывает. **Основа таблицы лидеров.** |
| `rankplace` | dummy | Место игрока в рейтинге, пересчитывается плагином по `reptotal`. |
| `coins` | dummy | Монеты (отдельная валюта, не изменилась). |
| `mill_level` | dummy | Уровень Мельника (фейковый игрок `#lvl`), растёт за каждый завершённый сбор. |

**Почему два счётчика (`reputation` + `reptotal`):** траты уменьшают баланс
(`reputation`), но не должны понижать место в таблице лидеров — поэтому рейтинг
строится по накопленному итогу (`reptotal`).

---

## 2. Настройка валюты — `reputation.yml`

Файл лежит в `plugins/BodaYanHud/reputation.yml`. Секция `currency`:

| Ключ | По умолчанию | Назначение |
|------|--------------|-----------|
| `name` | `Репутация` | Отображаемое название валюты (сайдбар, голограммы, чат, `/bhud status`). |
| `genitive` | `репутации` | Родительный падеж для фраз «Начислено N репутации». |
| `color` | `§6` | Цвет значения валюты в сообщениях. |
| `reward-text` | `§6+{amount} очков репутации` | Шаблон строки награды. Токены: `{amount}`, `{currency}`, `{genitive}`. |

### Быстрое переименование валюты (без правки кода)

Чтобы переименовать валюту (например «Репутация» → «Влияние»):

1. Измените `currency.name` (и, при желании, `currency.genitive` / `currency.reward-text`).
2. Выполните `/bhud reload` (или перезапуск сервера).

Название подтянется **автоматически** во всех интерфейсах: сайдбар TAB, голограммы,
тосты-достижения, чат и `/bhud status`. Код плагина и скрипты НПС **не трогаются** —
они берут название через конфиг и плейсхолдер `%bodayanhud_currency%`.

> Объективы `reputation` / `reptotal` — это внутренние ключи хранения. Их менять
> **не нужно** (переименование затрагивает только отображаемый текст).

---

## 3. Источники начисления (расширяемая архитектура)

### 3.1 Основной источник — квесты Острова

Квесты Острова — **главный** источник репутации. Награда задаётся в
`plugins/BodaYanHud/quests.yml` полем **`reward-reputation`** у каждого квеста:

```yaml
quests:
  - id: workbench
    label: "Верстак"
    reward-reputation: 10   # очки репутации за выполнение
```

Плагин при завершении квеста (`completeQuest`) начисляет очки **и** в `reputation`,
**и** в `reptotal`, затем обновляет рейтинг.

### 3.2 Дополнительные источники — `reputation.yml → sources`

Чтобы игрок мог расти в таблице лидеров постоянно, поддерживаются дополнительные
источники (квесты НПС, ежедневные действия и т.п.). Каждый источник — секция в
`reputation.yml`:

```yaml
sources:
  npc_loot:             { enabled: true,  points: 1  }   # квесты Рыбака/Инженера: очки = множитель = значение из колонки reputation TSV
  miller_quest:         { enabled: true,  points: 12 }
  miller_contribution:  { enabled: true,  points: 2  }   # ×число порций вклада
  daily_quest:          { enabled: true,  points: 1  }   # ежедневки: очки = множитель = колонка rep из daily_quests.tsv
  event_trophy_sale:    { enabled: true,  points: 1  }   # редкая репутация за трофеи (по умолчанию не начисляется: rep=0 в buyer_goods.tsv)
  daily_login:          { enabled: false, points: 5 }   # пример выключенного источника
```

| Поле | Назначение |
|------|-----------|
| `enabled` | Вкл/выкл источник (по умолчанию `true`). |
| `points` | Сколько очков начислять за одно срабатывание. |

> **Квесты Рыбака и Инженера** начисляют репутацию через **единый источник `npc_loot`**
> (`points: 1`), а точное число очков берётся из **колонки `reputation`** таблицы лута
> (`fisher_loot.tsv` → +10, `engineer_loot.tsv` → +15) и передаётся **множителем** команды
> `/bhud rep source <player> npc_loot <amount>`. Так значение задаётся в одном месте (TSV),
> и его не нужно дублировать в `reputation.yml`.
>
> Источник можно начислять **кратно** (пропорционально вкладу) через необязательный
> множитель: `/bhud rep source <player> <id> <множитель>` (множитель ≥ 1). Так Мельник
> платит `miller_contribution.points × (вклад / #rep-portion)` — это ядро борьбы за
> таблицу лидеров. Подробности — в [`NPC_QUESTS.md`](NPC_QUESTS.md), раздел «Мельник».

### 3.3 Как добавить новый источник (без правки кода)

1. Добавьте секцию `sources.<id>` с полями `points` и `enabled: true`.
2. Начисляйте его командой из скрипта НПС (или другого места):

```
/bhud rep source <player> <id> [множитель]
```

Плагин сам увеличит `reputation` + `reptotal` и обновит рейтинг. Необязательный
`множитель` (≥ 1) умножает награду — для пропорциональных источников (вклад игрока).
Список источников и их значения — `/bhud rep list`.

Пример из CustomNPCs-скрипта (ECMAScript/Nashorn):

```js
function grantReputation(p, source, times) {
    try {
        var cmd = "bhud rep source " + p.getName() + " " + source
                + (times && times > 1 ? " " + times : "");
        return Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
    } catch (e) { return false; }
}
// вызов при завершении квеста НПС (значение очков = колонка reputation в TSV):
addReputation(p, sumLootReputation(LOOT_FILE));  // → /bhud rep source <player> npc_loot <amount>
addReputation(p, 3);                             // ×3 порции (за вклад, напр. Мельник → miller_contribution)
```

---

## 4. Команды и плейсхолдеры

### Команды `/bhud`

| Команда | Действие |
|---------|----------|
| `/bhud rep source <player> <id> [множитель]` | Начислить репутацию из источника `id` (из `reputation.yml`). Множитель (≥ 1) — для пропорциональных источников. |
| `/bhud rep list` | Показать все источники и их значения. |
| `/bhud status` | Показать баланс, всего заработано, место и число источников. |
| `/bhud reload` | Перечитать конфиги (`reputation.yml`, `quests.yml`, `notify.yml`). |

### PlaceholderAPI (`%bodayanhud_...%`)

| Плейсхолдер | Значение |
|-------------|----------|
| `%bodayanhud_reputation%` | Текущий баланс репутации (форматированный). |
| `%bodayanhud_reptotal%` | Всего заработано репутации (основа рейтинга). |
| `%bodayanhud_rankplace%` | Место игрока в рейтинге (objective `rankplace`). |
| `%bodayanhud_topname<N>%` | Имя игрока на месте N таблицы лидеров (N = 1..`rank.top-size`). |
| `%bodayanhud_topvalue<N>%` | Заработанная репутация игрока на месте N (форматированная). |
| `%bodayanhud_currency%` | Отображаемое название валюты из `currency.name`. |

Используются в сайдбаре TAB: `&c◆ &fРепутация: &c%bodayanhud_reputation%`,
место — `%objective_scorep_rankplace%`; в голограмме-таблице лидеров — `topname<N>`/
`topvalue<N>` (+ своё место: `rankplace`/`reptotal`).

---

## 5. Интеграция с таблицей лидеров

- Ранжирование — по **`reptotal`** (общий заработок, не убывает при тратах).
- Плагин пересчитывает `rankplace` методом `updateAllRanks()` при каждом начислении
  и по расписанию (период в `config.yml`).
- Учитываются как онлайн-, так и офлайн-игроки (берутся все записи объектива).
- Готовые плейсхолдеры для сайдбара/голограмм: `%bodayanhud_reptotal%`,
  `%objective_scorep_rankplace%`.

### 5.1 Голограмма-таблица лидеров (ТОП-N)

Реализована **голограмма DecentHolograms** со снимком ТОП-N по `reptotal`.

- Файл: `plugins/DecentHolograms/holograms/leaderboard.yml` (мир `bskyblock_world`,
  точка `5, 91, 0.5`).
- Снимок ТОП-N строится в `updateAllRanks()` на главном потоке (список неизменяемый,
  усекается на первом игроке с итогом ≤ 0) и отдаётся через плейсхолдеры
  `%bodayanhud_topname<N>%` / `%bodayanhud_topvalue<N>%`.
- Размер списка — `config.yml → rank.top-size` (по умолчанию **5**).
- Нижняя строка голограммы показывает **своё место и итог** игрока
  (`%bodayanhud_rankplace%` / `%bodayanhud_reptotal%`); как и голограмма квестов
  Острова, DH разбирает плейсхолдеры отдельно для каждого зрителя.

---

## 6. Таблицы лута НПС (колонка `reputation`)

Таблицы лута (`fisher_loot.tsv`, `engineer_loot.tsv`, `miller_loot.tsv`) содержат
7 колонок (разделитель TAB, также распознаётся запятая):

```
item | count | chance | command | coins | reputation | xp
```

Колонка `reputation` (бывшая `rubies`) задаёт **точное число очков репутации** за сдачу.
У Рыбака и Инженера оно начисляется через **единый источник `npc_loot`** (это значение
передаётся множителем в `/bhud rep source <player> npc_loot <amount>`), поэтому
`reputation.yml` хранит только сам источник (`points: 1`), а числа живут в TSV.
Начисление растёт и `reputation`, и `reptotal`. Неиспользуемые поля — `-` или `0`.

---

## 7. Карта изменений (миграция «Рубины» → «Репутация»)

| Что было | Что стало |
|----------|-----------|
| objective `rubies` | objective `reputation` + `reptotal` |
| `quests.yml`: `reward-rubies` | `reward-reputation` |
| TSV колонка `rubies` | `reputation` |
| PAPI `%bodayanhud_rubies%` | `%bodayanhud_reputation%` (+ `reptotal`, `currency`) |
| JS: `addRubies()` | `addReputation()` (пишет в `reputation` + `reptotal`) |
| JS: источник репутации | `grantReputation(p, "<id>")` → `/bhud rep source <player> npc_loot <amount из TSV>` |
| Датапак `zzz_hud`: `@s rubies N` | `@s reputation N` + `@s reptotal N` |

**Файлы в игре:**

- Плагин: `plugins-src/bodayan-hud/src/ru/bodayan/hud/BodaYanHud.java`,
  ресурсы `res/reputation.yml`, `res/quests.yml`, `res/config.yml`, `res/plugin.yml`.
- Сервер: `plugins/BodaYanHud/{reputation.yml,quests.yml,config.yml}`,
  `plugins/TAB/config.yml`.
- Скрипты НПС: `world/customnpcs/scripts/ecmascript/{fisher,engineer,miller,seller}_npc.js`,
  `{daily,buyer,cosmetics}_npc.js` и таблицы `*_loot.tsv` / `daily_quests.tsv` /
  `buyer_goods.tsv` / `cosmetics_goods.tsv`.
- Датапак: `world/datapacks/zzz_hud/data/hud/functions/{load,done_island_quest,mill_donate}.mcfunction`.
- Датапак `bodayan_quests` (advancement-тосты) генерируется плагином при старте и
  автоматически содержит новую терминологию.

> Исторические бэкапы в `backups/` и файлы `*.backup_*` **не** обновляются — это снимки
> прошлых версий.

---

## 8. Тестирование

Проверка начисления (после `/bhud reload` или рестарта):

1. `/bhud rep list` — список источников.
2. `/bhud rep source <player> <id>` — начисление; проверить рост `reputation` и `reptotal`.
3. `/bhud status` — баланс, всего заработано, место, число источников.
4. `papi parse <player> %bodayanhud_reputation%` / `%bodayanhud_reptotal%` —
   корректное форматирование (≥100 000 → «Nк»; иначе разряды через пробел).
5. Завершение квеста Острова → рост обоих счётчиков и обновление `rankplace`.
6. Квесты НПС (Рыбак/Инженер) → начисление через источник `npc_loot` на значение из колонки `reputation` TSV (Рыбак +10, Инженер +15); Мельник → `miller_quest` + `miller_contribution`.
7. Пропорциональное начисление: `/bhud rep source <player> miller_contribution 5` →
   прирост `reputation` и `reptotal` на `5 × points` (по умолчанию 10).
8. Мельник: завершение серверного сбора → рост objective `mill_level` (уровень) и
   рост норм следующего сбора на `#tier-growth` % (`/scoreboard players get #lvl mill_level`).
9. Проверить, что исходный objective `rubies` больше не создаётся и не используется.
