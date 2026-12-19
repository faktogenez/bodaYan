package ru.bodayan.hud;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * BodaYanHud — единый движок островных квестов, рейтинга и управления спавном мобов.
 *
 * КВЕСТЫ задаются в отдельном файле quests.yml (единственный файл, который нужно
 * править, чтобы добавить/убрать квест или изменить награду). Квесты разбиты на
 * блоки (quests.block-size, по умолчанию 3). Игрок выполняет активный блок; после
 * выполнения всех квестов блока автоматически открывается следующий блок.
 *
 * Награды: репутация (reward-reputation), опыт (reward-xp) и произвольные предметы
 * через консольные команды (reward-commands, %player% = имя игрока) — это позволяет
 * выдавать любые предметы, в том числе модовые и с NBT.
 *
 * ЭКОНОМИКА РЕПУТАЦИИ (переименование бывшей валюты «рубины») настраивается в
 * отдельном файле reputation.yml:
 *   currency.name        — отображаемое название (меняется БЕЗ правки кода: сайдбар,
 *                          голограммы, тосты, чат, /bhud status берут его отсюда);
 *   sources.&lt;id&gt;.points — сколько очков начислять за произвольный источник
 *                          (команда /bhud rep source &lt;player&gt; &lt;id&gt;).
 * Островные квесты — ОСНОВНОЙ источник: за завершение каждого квеста начисляется
 * reward-reputation из quests.yml. Новые источники добавляются секцией в
 * reputation.yml — код плагина не меняется.
 *
 * Персистентность — в scoreboard objectives (главный scoreboard):
 *   qidx        — индекс первого квеста активного блока (0/3/6/9)
 *   qp<i>       — прогресс квеста i (0..amount)
 *   qd<i>       — флаг завершения квеста i (0/1)
 *   rankplace   — место игрока в рейтинге по ВСЕЙ заработанной репутации
 *   reputation  — текущий баланс репутации (валюта)
 *   reptotal    — всего заработано репутации (для таблицы лидеров, не убывает)
 *
 * ВАЖНО: имена objectives НЕ должны содержать символов «_». Расширение
 * PlaceholderAPI «ScoreboardObjectives» разбирает аргумент по «_», поэтому
 * объективы вида rank_place / q_done_* давали «#PNF» (Player Not Found).
 *
 * Оба интерфейса (голограмма DecentHolograms и сайдбар TAB) читают значения
 * через собственное расширение PlaceholderAPI этого плагина (identifier
 * «bodayanhud») — второй системы учёта не создаётся.
 *
 * Завершение квестов — в момент появления предмета квеста в инвентаре игрока
 * (скан инвентаря 1 раз в секунду + события взятия/переноса/крафта).
 *
 * УВЕДОМЛЕНИЯ о завершении квестов настраиваются отдельно — в файле notify.yml
 * (единое расширяемое правило на каждый источник: island/fisher/engineer/miller/...).
 * Типы: toast (плашка-достижение справа сверху), subtitle, title, chat, broadcast,
 * none. Скрипты CustomNPCs вызывают движок командой /bhud notify &lt;source&gt; &lt;player&gt; [detail].
 * Датапак достижений-тостов (world/datapacks/bodayan_quests) плагин создаёт сам из
 * quests.yml и notify.yml и применяет через reloadData() (/bhud reload).
 */
public class BodaYanHud extends JavaPlugin implements Listener {

    /** Описание одного квеста из quests.yml. */
    private static final class Quest {
        final String id;
        final String label;
        final String itemId;     // исходный id предмета как в quests.yml (ванильный или модовый)
        final Material material;  // резолвнутый ванильный/модовый Material (для подсчёта в инвентаре)
        final int amount;
        final int rewardReputation;
        final int rewardXp;
        final List<String> rewardCommands;
        final String rewardLabel;

        Quest(String id, String label, String itemId, Material material, int amount,
              int rewardReputation, int rewardXp, List<String> rewardCommands, String rewardLabel) {
            this.id = id;
            this.label = label;
            this.itemId = itemId;
            this.material = material;
            this.amount = amount;
            this.rewardReputation = rewardReputation;
            this.rewardXp = rewardXp;
            this.rewardCommands = rewardCommands;
            this.rewardLabel = rewardLabel;
        }
    }

    /**
     * Источник начисления репутации из reputation.yml (секция sources.&lt;id&gt;).
     * Позволяет задать количество очков за произвольное действие БЕЗ правки кода:
     * новый источник = новая секция в файле.
     */
    private static final class RepSource {
        String id = "";
        boolean enabled = true;
        int points;
    }

    /**
     * Унифицированное правило уведомления из notify.yml (секция notifications.&lt;source&gt;).
     * Позволяет задать тип уведомления и его внешний вид для любого источника квестов
     * (НПС/островной квест) БЕЗ изменения кода плагина.
     */
    private static final class NotifyRule {
        String source = "";
        String type = "toast";        // toast | subtitle | title | chat | broadcast | none
        String tag = "";              // короткая метка в чате, например «Рыбак»
        String label = "";            // название квеста/задания
        String icon = "minecraft:paper";
        String toastDescription = "§e{label}";
        String titleText = "";
        String subtitleText = "";
        int fadeIn;
        int stay;
        int fadeOut;
        boolean global;               // title/subtitle — всем игрокам, а не только сдавшему
        boolean chatEnabled;          // дополнительное сообщение в чат (по умолчанию выключено)
        String chatFormat = "§8[§6{tag}§8] §a✔ §f{label} §7— §f{detail}";
    }

    private final List<Quest> quests = new ArrayList<>();
    private File questsFile;
    private int blockSize = 3;
    private long rankIntervalTicks;
    /** Сколько первых мест показывать в таблице лидеров (config.yml: rank.top-size). */
    private int topSize = 5;
    /**
     * Снимок ТОП-N по ВСЕЙ заработанной репутации (reptotal) для голограммы-таблицы
     * лидеров. Пересчитывается в updateAllRanks() на главном потоке и читается из
     * PAPI-запросов (тоже главный поток); volatile — один неизменяемый список.
     */
    private volatile List<LeaderEntry> topEntries = Collections.emptyList();

    private File notifyFile;
    private String toastTitle = "§a✔ §fКвест выполнен!";
    private final Map<String, NotifyRule> notifyRules = new LinkedHashMap<>();

    // --- Экономика репутации (бывш. «рубины»), файл reputation.yml ---
    /** Технические ключи scoreboard-объективов (без «_» — требование PAPI #PNF). */
    private static final String OBJ_REPUTATION = "reputation";
    private static final String OBJ_REPTOTAL = "reptotal";
    private static final String OBJ_RANK = "rankplace";

    private File reputationFile;
    private String currencyName = "Репутация";            // отображаемое название валюты
    private String currencyGenitive = "репутации";        // «награда в репутации»
    private String currencyColor = "§6";                  // цвет значения валюты
    private String currencyRewardText = "§6+{amount} очков репутации"; // шаблон строки награды
    private final Map<String, RepSource> repSources = new LinkedHashMap<>();

    // --- Балансировка экономики (анти-инфляция), файл economy.yml ---
    /**
     * Зеркало множителей баланса для ДАТАПАКОВ и скриптов CustomNPCs: objective
     * «economy», ключи #eco_&lt;секция&gt;_&lt;ключ&gt; = round(множитель × 1000).
     * Так эвенты (mcfunction) и НПС (JS) читают множители монет/материалов/цен
     * из общего runtime-состояния без обращения к YAML.
     */
    private static final String OBJ_ECONOMY = "economy";
    private static final String OBJ_COINS = "coins";
    private static final String ECON_MIRROR_PREFIX = "#eco_";

    private File economyFile;
    /** Key «секция.ключ» (например «coins.events») → множитель. */
    private final Map<String, Double> econMul = new LinkedHashMap<>();

    private boolean mobSpawnBlocked;
    private final Set<String> mobWorlds = new HashSet<>();
    private final Set<SpawnReason> mobAllowedReasons = EnumSet.noneOf(SpawnReason.class);
    private File mobLogFile;

    private HudExpansion expansion;

    private final SimpleDateFormat timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        questsFile = new File(getDataFolder(), "quests.yml");
        saveResource("quests.yml", false);
        notifyFile = new File(getDataFolder(), "notify.yml");
        saveResource("notify.yml", false);
        reputationFile = new File(getDataFolder(), "reputation.yml");
        saveResource("reputation.yml", false);
        economyFile = new File(getDataFolder(), "economy.yml");
        saveResource("economy.yml", false);

        reloadSettings();
        ensureObjectives();
        Bukkit.getPluginManager().registerEvents(this, this);

        mobSpawnBlocked = getConfig().getBoolean("mob-spawn-control.blocked-on-start", false);

        generateAdvancements();
        // Достижения-«тосты» пишутся на диск здесь же; если сервер их ещё не загрузил
        // (первый запуск после обновления плагина) — подгружаем датапаки сразу,
        // чтобы плашки работали без второго перезапуска.
        if (!advancementsLoaded()) {
            try {
                Bukkit.reloadData();
            } catch (Throwable t) {
                getLogger().warning("reloadData не удался: " + t.getMessage());
            }
        }

        for (Player p : Bukkit.getOnlinePlayers()) {
            checkPlayer(p);
        }
        updateAllRanks();

        long rankInterval = rankIntervalTicks;
        Bukkit.getScheduler().runTaskTimer(this, this::updateAllRanks, rankInterval, rankInterval);
        Bukkit.getScheduler().runTaskTimer(this, this::scanInventories, 20L, 20L);

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            expansion = new HudExpansion();
            expansion.register();
        } else {
            getLogger().warning("PlaceholderAPI не найден — плейсхолдеры BodaYanHud недоступны.");
        }

        getLogger().info("BodaYanHud включён. Квестов: " + quests.size()
                + " (блок=" + blockSize + "). Спавн мобов: "
                + (mobSpawnBlocked ? "ОТКЛЮЧЁН" : "включён") + ".");
    }

    @Override
    public void onDisable() {
        if (expansion != null) {
            expansion.unregister();
            expansion = null;
        }
    }

    private void reloadSettings() {
        reloadConfig(); // config.yml — попап, рейтинг, спавн мобов

        YamlConfiguration yq = YamlConfiguration.loadConfiguration(questsFile);
        blockSize = Math.max(1, yq.getInt("block-size", 3));

        quests.clear();
        for (Map<?, ?> m : yq.getMapList("quests")) {
            Object id = m.get("id");
            Object mat = m.get("material");
            if (id == null || mat == null) {
                getLogger().warning("Пропущен квест без id/material: " + m);
                continue;
            }
            String itemId = String.valueOf(mat).trim();
            Material material = resolveMaterial(itemId);
            if (material == null) {
                getLogger().warning("Неизвестный предмет квеста '" + id + "': " + mat
                        + " (ванильные — Material 1.16.5; модовые — namespaced-id, напр. create:andesite_alloy)");
                continue;
            }
            Object labelRaw = m.get("label");
            String label = labelRaw == null ? String.valueOf(id) : String.valueOf(labelRaw);
            int amount = Math.max(1, parseInt(m.get("amount"), 1));
            int reputation = parseInt(m.get("reward-reputation"), 0);
            int xp = Math.max(0, parseInt(m.get("reward-xp"), 0));
            List<String> commands = new ArrayList<>();
            Object rc = m.get("reward-commands");
            if (rc instanceof List) {
                for (Object o : (List<?>) rc) {
                    if (o != null && !String.valueOf(o).trim().isEmpty()) {
                        commands.add(String.valueOf(o));
                    }
                }
            }
            Object rl = m.get("reward-label");
            String rewardLabel = rl == null ? null : String.valueOf(rl);
            quests.add(new Quest(String.valueOf(id), label, itemId, material, amount, reputation, xp, commands, rewardLabel));
        }

        loadNotify();
        loadReputation();
        loadEconomy();

        long secs = Math.max(5L, getConfig().getLong("rank.update-interval-seconds", 60L));
        rankIntervalTicks = secs * 20L;
        topSize = (int) Math.max(1L, getConfig().getLong("rank.top-size", 5L));

        mobWorlds.clear();
        mobWorlds.addAll(getConfig().getStringList("mob-spawn-control.worlds"));

        mobAllowedReasons.clear();
        for (String reason : getConfig().getStringList("mob-spawn-control.allow-reasons")) {
            try {
                mobAllowedReasons.add(SpawnReason.valueOf(reason.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Неизвестный allow-reason спавна мобов: " + reason);
            }
        }

        mobLogFile = new File(getDataFolder(), "mob-spawn.log");
    }

    private int parseInt(Object value, int def) {
        if (value == null) {
            return def;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ---------------------------------------------------------------- notify.yml

    /**
     * Загружает унифицированные правила уведомлений из notify.yml.
     * Каждая секция notifications.&lt;source&gt; — отдельное правило; чтобы добавить
     * нового НПС, достаточно дописать секцию в файл (код плагина не меняется).
     */
    private void loadNotify() {
        notifyRules.clear();
        YamlConfiguration yn = YamlConfiguration.loadConfiguration(notifyFile);
        toastTitle = yn.getString("toast-title", "§a✔ §fКвест выполнен!");
        int defFadeIn = yn.getInt("fade-in-ticks", 10);
        int defStay = yn.getInt("stay-ticks", 60);
        int defFadeOut = yn.getInt("fade-out-ticks", 20);

        ConfigurationSection sec = yn.getConfigurationSection("notifications");
        if (sec == null) {
            getLogger().warning("notify.yml: секция notifications отсутствует — уведомления отключены.");
            return;
        }
        for (String source : sec.getKeys(false)) {
            ConfigurationSection s = sec.getConfigurationSection(source);
            if (s == null) {
                continue;
            }
            NotifyRule r = new NotifyRule();
            r.source = source;
            r.type = s.getString("type", "toast").trim().toLowerCase(Locale.ROOT);
            r.tag = s.getString("tag", source);
            r.label = s.getString("label", source);
            r.icon = s.getString("icon", "minecraft:paper");
            r.toastDescription = s.getString("toast.description", "§e{label}");
            r.titleText = s.getString("title", "");
            r.subtitleText = s.getString("subtitle", "");
            r.fadeIn = s.getInt("fade-in-ticks", defFadeIn);
            r.stay = s.getInt("stay-ticks", defStay);
            r.fadeOut = s.getInt("fade-out-ticks", defFadeOut);
            r.global = s.getBoolean("global", false);
            r.chatEnabled = s.getBoolean("chat.enabled", false);
            r.chatFormat = s.getString("chat.format", "§8[§6{tag}§8] §a✔ §f{label} §7— §f{detail}");
            notifyRules.put(source, r);
        }
        getLogger().info("notify.yml: загружено правил — " + notifyRules.size() + ".");
    }

    /** Подставляет токены {tag}/{label}/{detail}/{reward}/{player} в шаблон. */
    private String applyTokens(String template, NotifyRule r, String label, String detail, String playerName) {
        if (template == null) {
            return "";
        }
        return template
                .replace("{tag}", r == null || r.tag == null ? "" : r.tag)
                .replace("{label}", label == null ? "" : label)
                .replace("{detail}", detail == null ? "" : detail)
                .replace("{reward}", detail == null ? "" : detail)
                .replace("{player}", playerName == null ? "" : playerName);
    }

    // ---------------------------------------------------------------- reputation.yml

    /**
     * Загружает экономику репутации из reputation.yml: отображаемое название валюты
     * (секция currency) и таблицу источников начисления (sources.&lt;id&gt;.points).
     *
     * Название валюты берётся отсюда во ВСЕХ интерфейсах (сайдбар/тосты/чат/status),
     * поэтому для переименования валюты достаточно изменить currency.name — код не
     * трогается. Новый источник начисления = новая секция sources.&lt;id&gt;.
     */
    private void loadReputation() {
        repSources.clear();
        YamlConfiguration yr = YamlConfiguration.loadConfiguration(reputationFile);
        currencyName = yr.getString("currency.name", "Репутация");
        currencyGenitive = yr.getString("currency.genitive", "репутации");
        currencyColor = yr.getString("currency.color", "§6");
        currencyRewardText = yr.getString("currency.reward-text", "§6+{amount} очков репутации");

        ConfigurationSection sec = yr.getConfigurationSection("sources");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) {
                    continue;
                }
                RepSource rs = new RepSource();
                rs.id = id;
                rs.enabled = s.getBoolean("enabled", true);
                rs.points = parseInt(s.get("points"), 0);
                repSources.put(id, rs);
            }
        }
        getLogger().info("reputation.yml: валюта «" + currencyName + "», источников начисления — " + repSources.size() + ".");
    }

    // ---------------------------------------------------------------- economy.yml

    /**
     * Загружает множители баланса экономики из economy.yml (секция balance.&lt;секция&gt;.&lt;ключ&gt;)
     * и зеркалирует их в scoreboard objective «economy». Значение по умолчанию — 1.0
     * (без изменений). Новые секции/ключи добавляются в файл — код править не нужно.
     */
    private void loadEconomy() {
        econMul.clear();
        // Значения по умолчанию (если файла/ключей нет).
        defaultEcon("coins", new String[]{"global", "events", "npc_quests", "village_quests", "island_quests"});
        defaultEcon("items", new String[]{"global", "event_loot", "npc_loot"});
        defaultEcon("prices", new String[]{"global", "seller"});
        if (economyFile != null && economyFile.exists()) {
            YamlConfiguration ye = YamlConfiguration.loadConfiguration(economyFile);
            ConfigurationSection sec = ye.getConfigurationSection("balance");
            if (sec != null) {
                for (String section : sec.getKeys(false)) {
                    ConfigurationSection s = sec.getConfigurationSection(section);
                    if (s == null) {
                        continue;
                    }
                    for (String key : s.getKeys(false)) {
                        double d = s.getDouble(key, Double.NaN);
                        if (!Double.isNaN(d) && d >= 0) {
                            econMul.put(section + "." + key, d);
                        }
                    }
                }
            }
        }
        mirrorEconomy();
        getLogger().info("economy.yml: множителей баланса — " + econMul.size() + ".");
    }

    private void defaultEcon(String section, String[] keys) {
        for (String k : keys) {
            econMul.put(section + "." + k, 1.0);
        }
    }

    /** Публикует множители в scoreboard objective «economy» (значение = ×1000). */
    private void mirrorEconomy() {
        Scoreboard sb = mainScoreboard();
        ensure(sb, OBJ_ECONOMY);
        for (Map.Entry<String, Double> e : econMul.entrySet()) {
            String entry = ECON_MIRROR_PREFIX + e.getKey().replace('.', '_');
            setScore(OBJ_ECONOMY, entry, (int) Math.round(e.getValue() * 1000.0));
        }
    }

    /** Итоговый множитель категории = global × категория. */
    private double econMul(String section, String key) {
        Double g = econMul.get(section + ".global");
        Double c = econMul.get(section + "." + key);
        double gv = (g == null) ? 1.0 : g;
        double cv = (c == null) ? 1.0 : c;
        return gv * cv;
    }

    /** Применяет множитель баланса к базовой величине (монеты/материалы/цена). */
    private int applyEcon(int base, String section, String key) {
        return (int) Math.round(base * econMul(section, key));
    }

    private String fmtMul(double v) {
        return new java.text.DecimalFormat("0.###").format(v);
    }

    /** Сохраняет один множитель обратно в economy.yml (тонкая настройка из игры). */
    private void saveEconomy(String path, double value) {
        try {
            YamlConfiguration ye = YamlConfiguration.loadConfiguration(economyFile);
            ye.set("balance." + path, value);
            ye.save(economyFile);
        } catch (Exception e) {
            getLogger().warning("Не удалось сохранить economy.yml: " + e.getMessage());
        }
    }

    /**
     * Начисляет репутацию по идентификатору источника из reputation.yml.
     * Увеличивает и текущий баланс (reputation), и суммарный заработок (reptotal,
     * не убывает — основа таблицы лидеров). Возвращает начисленное количество
     * (0 — источник не найден/выключен). Так новые способы заработка добавляются
     * без правки кода: достаточно секции sources.&lt;id&gt; в reputation.yml.
     */
    private int applyReputation(String playerName, String sourceId) {
        return applyReputation(playerName, sourceId, 1);
    }

    /**
     * Как applyReputation(name, id), но начисляет points × multiplier (multiplier ≥ 1).
     * Кратное начисление позволяет источнику платить ПРОПОРЦИОНАЛЬНО вкладу без правки
     * кода — например, Мельник платит «очки за каждую порцию сданных ресурсов»:
     * /bhud rep source &lt;player&gt; &lt;id&gt; &lt;multiplier&gt;. Это ядро борьбы за таблицу лидеров.
     */
    private int applyReputation(String playerName, String sourceId, int multiplier) {
        RepSource rs = repSources.get(sourceId);
        if (rs == null || !rs.enabled || rs.points == 0 || playerName == null || playerName.isEmpty()) {
            return 0;
        }
        if (multiplier < 1) {
            multiplier = 1;
        }
        int total = rs.points * multiplier;
        addScore(OBJ_REPUTATION, playerName, total);
        addScore(OBJ_REPTOTAL, playerName, total);
        updateAllRanks();
        return total;
    }

    // ---------------------------------------------------------------- objectives

    private Scoreboard mainScoreboard() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    private void ensureObjectives() {
        Scoreboard sb = mainScoreboard();
        ensure(sb, OBJ_RANK);
        ensure(sb, OBJ_REPUTATION);
        ensure(sb, OBJ_REPTOTAL);
        ensure(sb, OBJ_ECONOMY);
        ensure(sb, OBJ_COINS);
        ensure(sb, "qidx");
        ensure(sb, "quests_done");
        for (int i = 0; i < quests.size(); i++) {
            ensure(sb, progressObjective(i));
            ensure(sb, doneObjective(i));
        }
        removeOrphanQuestObjectives(sb);
    }

    /**
     * Удаляет «осиротевшие» objectives прогресса/завершения квестов (qpN/qdN),
     * индекс которых вышел за пределы текущего списка квестов (например, после
     * уменьшения числа квестов в quests.yml). Иначе список objectives разрастается
     * при каждой правке quests.yml и остаётся мусор. Вызывается при enable/reload.
     */
    private void removeOrphanQuestObjectives(Scoreboard sb) {
        int removed = 0;
        for (Objective o : new ArrayList<>(sb.getObjectives())) {
            String name = o.getName();
            if (isQuestObjective(name) && questObjectiveIndex(name) >= quests.size()) {
                o.unregister();
                removed++;
            }
        }
        if (removed > 0) {
            getLogger().info("Удалено осиротевших objectives квестов: " + removed + " (индекс ≥ " + quests.size() + ").");
        }
    }

    /** true, если имя — служебный objective квестов вида qpN или qdN (N — цифры). */
    private static boolean isQuestObjective(String name) {
        if (name == null || name.length() < 3) {
            return false;
        }
        if (!(name.startsWith("qp") || name.startsWith("qd"))) {
            return false;
        }
        for (int i = 2; i < name.length(); i++) {
            if (!Character.isDigit(name.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static int questObjectiveIndex(String name) {
        try {
            return Integer.parseInt(name.substring(2));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String progressObjective(int index) {
        return "qp" + index;
    }

    private String doneObjective(int index) {
        return "qd" + index;
    }

    private void ensure(Scoreboard sb, String name) {
        if (sb.getObjective(name) == null) {
            sb.registerNewObjective(name, "dummy", name);
        }
    }

    private int score(String objective, String entry) {
        Objective o = mainScoreboard().getObjective(objective);
        if (o == null) {
            return 0;
        }
        Score s = o.getScore(entry);
        return s.isScoreSet() ? s.getScore() : 0;
    }

    private void setScore(String objective, String entry, int value) {
        Objective o = mainScoreboard().getObjective(objective);
        if (o != null) {
            o.getScore(entry).setScore(value);
        }
    }

    private void addScore(String objective, String entry, int delta) {
        setScore(objective, entry, score(objective, entry) + delta);
    }

    // ---------------------------------------------------------------- quests

    private void scanInventories() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            checkPlayer(p);
        }
    }

    /** Индекс первого квеста активного блока (нормализованный). */
    private int normalizeStart(int raw) {
        int total = quests.size();
        if (total == 0) {
            return 0;
        }
        int maxStart = ((total - 1) / blockSize) * blockSize;
        if (raw < 0) {
            return 0;
        }
        if (raw > maxStart) {
            return maxStart;
        }
        return (raw / blockSize) * blockSize;
    }

    private boolean blockDone(String name, int start) {
        for (int i = start; i < start + blockSize && i < quests.size(); i++) {
            if (score(doneObjective(i), name) != 1) {
                return false;
            }
        }
        return true;
    }

    /**
     * Проверяет инвентарь игрока и завершает квесты активного блока, предметы
     * которых появились в нужном количестве. Прогресс = число предметов в
     * инвентаре (с потолком равным цели). Квест остаётся активным, пока цель не
     * достигнута; после выполнения всего блока активируется следующий.
     */
    private void checkPlayer(Player player) {
        if (player == null || quests.isEmpty()) {
            return;
        }
        String name = player.getName();
        PlayerInventory inv = player.getInventory();
        int start = normalizeStart(score("qidx", name));

        for (int i = start; i < start + blockSize && i < quests.size(); i++) {
            Quest q = quests.get(i);
            if (score(doneObjective(i), name) == 1) {
                continue;
            }
            int count = countItem(inv, q.material);
            if (count >= q.amount) {
                setScore(progressObjective(i), name, q.amount);
                completeQuest(player, i, q);
            } else {
                setScore(progressObjective(i), name, count);
            }
        }

        // Переход к следующему блоку, когда весь активный блок выполнен.
        int current = normalizeStart(score("qidx", name));
        if (current == start && blockDone(name, start)) {
            int next = start + blockSize;
            if (next < quests.size()) {
                setScore("qidx", name, next);
            }
        }
    }

    /**
     * Резолвит предмет-требование квеста из строки quests.yml.
     * Поддерживает: ванильные имена enum (STONE, OAK_LOG), форму minecraft:stone и
     * МОДОВЫЕ namespaced-id (create:andesite_alloy, mekanism:ingot_steel,
     * appliedenergistics2:certus_quartz_crystal). Модовые предметы на Mohist/Forge
     * доступны через реестр Material (Material.matchMaterial / Material.getKey()).
     * Возвращает null, если предмет не найден (квест тогда пропускается при загрузке).
     */
    private static Material resolveMaterial(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        // 1) Прямое совпадение: ванильный enum, minecraft:stone и модовые namespaced-id.
        Material m = Material.matchMaterial(s);
        if (m != null) {
            return m;
        }
        // 2) Ванильный enum в верхнем регистре (старое поведение), напр. STONE.
        try {
            return Material.valueOf(s.toUpperCase(Locale.ROOT).replace(':', '_'));
        } catch (IllegalArgumentException ignored) {
            // продолжаем поиск
        }
        // 3) Поиск по namespaced-ключу реестра (modid:name).
        String want = s.toLowerCase(Locale.ROOT);
        for (Material v : Material.values()) {
            if (v.getKey().toString().equalsIgnoreCase(want)) {
                return v;
            }
        }
        return null;
    }

    private int countItem(PlayerInventory inv, Material material) {
        int total = 0;
        for (ItemStack stack : inv.getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private void completeQuest(Player player, int index, Quest q) {
        String name = player.getName();
        setScore(doneObjective(index), name, 1);
        if (q.rewardReputation != 0) {
            addScore(OBJ_REPUTATION, name, q.rewardReputation);
            addScore(OBJ_REPTOTAL, name, q.rewardReputation);
            updateAllRanks();
        }
        if (q.rewardXp > 0) {
            player.giveExp(q.rewardXp);
        }
        addScore("quests_done", name, 1);
        for (String raw : q.rewardCommands) {
            String cmd = raw.replace("%player%", name);
            try {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            } catch (Exception e) {
                getLogger().warning("Ошибка команды-награды квеста '" + q.id + "': " + raw + " → " + e.getMessage());
            }
        }
        showQuestComplete(player, q);
        getLogger().info("[Quest] " + name + " выполнил квест «" + q.label + "» (" + currencyName + "=" + q.rewardReputation
                + ", xp=" + q.rewardXp + ", команд=" + q.rewardCommands.size() + ").");
    }

    /**
     * Уведомление о завершении ОСТРОВНОГО квеста. Тип и внешний вид берутся из
     * правила notifications.island файла notify.yml (по умолчанию — тост-плашка),
     * а достижение выбирается по конкретному квесту (иконка/название квеста).
     */
    private void showQuestComplete(Player player, Quest q) {
        NotifyRule r = notifyRules.get("island");
        if (r == null) {
            r = new NotifyRule();
            r.source = "island";
            r.type = "toast";
            r.tag = "Острова";
            r.label = q.label;
            r.toastDescription = "§e{label} §8• §7Награда: {reward}";
        }
        dispatch(r, player, q.label, rewardText(q), "quests/" + q.id);
    }

    /** Уведомление о завершении квеста НПС (source — ключ правила в notify.yml). */
    private void notify(String source, Player target, String detail) {
        NotifyRule r = notifyRules.get(source);
        if (r == null) {
            getLogger().warning("[Notify] Нет правила '" + source + "' в notify.yml — уведомление пропущено.");
            return;
        }
        dispatch(r, target, r.label, detail, "notify/" + source);
    }

    /**
     * Единая точка доставки уведомления любого типа. Сюда сводятся все источники,
     * поэтому добавление нового НПС = только новая секция в notify.yml.
     *
     * @param toastPath путь достижения для type: toast (quests/&lt;id&gt; либо notify/&lt;source&gt;)
     */
    private void dispatch(NotifyRule r, Player target, String label, String detail, String toastPath) {
        String playerName = target == null ? "" : target.getName();
        switch (r.type) {
            case "toast":
                if (target != null && toastPath != null) {
                    grantToast(target, toastPath);
                }
                break;
            case "subtitle":
            case "title":
                sendTitle(r, target, label, detail, playerName);
                break;
            case "chat":
                if (target != null) {
                    target.sendMessage(applyTokens(r.chatFormat, r, label, detail, playerName));
                }
                break;
            case "broadcast":
                Bukkit.broadcastMessage(applyTokens(r.chatFormat, r, label, detail, playerName));
                break;
            default:
                break; // none
        }
        // Дополнительное сообщение в чат (по умолчанию выключено, чтобы не спамить в общий чат).
        if (r.chatEnabled && target != null
                && !"chat".equals(r.type) && !"broadcast".equals(r.type)) {
            target.sendMessage(applyTokens(r.chatFormat, r, label, detail, playerName));
        }
    }

    /** Отправляет title/subtitle (глобально либо только сдавшему — по флагу rule.global). */
    private void sendTitle(NotifyRule r, Player target, String label, String detail, String playerName) {
        String title = applyTokens(r.titleText, r, label, detail, playerName);
        String subtitle = applyTokens(r.subtitleText, r, label, detail, playerName);
        if (r.global) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendTitle(title, subtitle, r.fadeIn, r.stay, r.fadeOut);
            }
        } else if (target != null) {
            target.sendTitle(title, subtitle, r.fadeIn, r.stay, r.fadeOut);
        }
    }

    /** Выдаёт достижение-«тост» справа сверху (датапак bodayan_quests). */
    private void grantToast(Player player, String path) {
        NamespacedKey key = new NamespacedKey(this, path);
        Advancement advancement = Bukkit.getAdvancement(key);
        if (advancement == null) {
            getLogger().warning("[Notify] Достижение не найдено: " + key
                    + " — выполните /bhud reload, чтобы плагин создал достижения.");
            return;
        }
        AdvancementProgress progress = player.getAdvancementProgress(advancement);
        if (!progress.isDone()) {
            for (String criteria : new ArrayList<>(progress.getRemainingCriteria())) {
                progress.awardCriteria(criteria);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player) {
            checkPlayer((Player) event.getEntity());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player) {
            checkPlayer((Player) event.getWhoClicked());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (event.getWhoClicked() instanceof Player) {
            checkPlayer((Player) event.getWhoClicked());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        checkPlayer(event.getPlayer());
        updateAllRanks();
    }

    // ---------------------------------------------------------------- advancements (toast)

    /**
     * Каталог датапака достижений (&lt;папка мира&gt;/datapacks/bodayan_quests).
     *
     * Путь строится от фактической папки основного мира (World.getWorldFolder()),
     * потому что на некоторых ядрах (Mohist) Bukkit.getWorldContainer() возвращает
     * не корень сервера, а саму папку мира — тогда путь «контейнер + имя мира»
     * давал ошибочную вложенность world/world/datapacks, и сервер датапак не грузил.
     */
    private File datapackDir() {
        File worldFolder = null;
        List<World> worlds = Bukkit.getWorlds();
        if (!worlds.isEmpty()) {
            worldFolder = worlds.get(0).getWorldFolder();
        }
        if (worldFolder == null) {
            File container = Bukkit.getWorldContainer();
            String level = readLevelName(container);
            worldFolder = new File(container, level == null || level.isEmpty() ? "world" : level);
        }
        return new File(worldFolder, "datapacks" + File.separator + "bodayan_quests");
    }

    private String readLevelName(File container) {
        File sp = new File(container, "server.properties");
        if (!sp.isFile()) {
            return "world";
        }
        Properties p = new Properties();
        try (InputStream in = new FileInputStream(sp)) {
            p.load(in);
        } catch (IOException e) {
            return "world";
        }
        return p.getProperty("level-name", "world");
    }

    /**
     * Создаёт/обновляет датапак с достижениями-«тостами». Возвращает число созданных
     * достижений: по одному на каждый островной квест (quests/&lt;id&gt;) и на каждый
     * источник с type: toast из notify.yml (notify/&lt;source&gt;).
     */
    private int generateAdvancements() {
        if (quests.isEmpty() && notifyRules.isEmpty()) {
            return 0;
        }
        File root = datapackDir();
        File questsDir = new File(root, "data" + File.separator + "bodayanhud"
                + File.separator + "advancements" + File.separator + "quests");
        File notifyDir = new File(root, "data" + File.separator + "bodayanhud"
                + File.separator + "advancements" + File.separator + "notify");
        if (!questsDir.exists() && !questsDir.mkdirs()) {
            getLogger().warning("Не удалось создать каталог достижений: " + questsDir);
            return 0;
        }
        writeFile(new File(root, "pack.mcmeta"),
                "{\n  \"pack\": {\n    \"pack_format\": 6,\n"
                        + "    \"description\": \"bodaYan — тосты-уведомления квестов\"\n  }\n}\n");

        int count = 0;

        // Островные квесты: отдельное достижение на квест (своя иконка и текст награды).
        NotifyRule island = notifyRules.get("island");
        for (Quest q : quests) {
            String desc = island != null
                    ? applyTokens(island.toastDescription, island, q.label, rewardText(q), null)
                    : "§e" + q.label + " §8• §7Награда: " + rewardText(q);
            String icon = q.itemId.contains(":")
                    ? q.itemId.toLowerCase(Locale.ROOT)
                    : "minecraft:" + q.material.name().toLowerCase(Locale.ROOT);
            writeFile(new File(questsDir, q.id + ".json"), advancementJson(desc, icon));
            count++;
        }

        // Источники-НПС с типом toast: одно достижение на источник (можно добавить
        // новый НПС правкой только notify.yml).
        if (!notifyDir.exists() && !notifyDir.mkdirs() && hasNotifyToasts()) {
            getLogger().warning("Не удалось создать каталог достижений: " + notifyDir);
        }
        for (NotifyRule r : notifyRules.values()) {
            if (!"toast".equals(r.type) || "island".equals(r.source)) {
                continue;
            }
            String desc = applyTokens(r.toastDescription, r, r.label, null, null);
            writeFile(new File(notifyDir, r.source + ".json"), advancementJson(desc, r.icon));
            count++;
        }
        getLogger().info("Датапак достижений обновлён: " + root + " (достижений: " + count + ").");
        return count;
    }

    private boolean hasNotifyToasts() {
        for (NotifyRule r : notifyRules.values()) {
            if ("toast".equals(r.type) && !"island".equals(r.source)) {
                return true;
            }
        }
        return false;
    }

    /** Проверяет, загружены ли сервером созданные датапаком достижения. */
    private boolean advancementsLoaded() {
        for (Quest q : quests) {
            if (Bukkit.getAdvancement(new NamespacedKey(this, "quests/" + q.id)) == null) {
                return false;
            }
        }
        for (NotifyRule r : notifyRules.values()) {
            if ("toast".equals(r.type) && !"island".equals(r.source)
                    && Bukkit.getAdvancement(new NamespacedKey(this, "notify/" + r.source)) == null) {
                return false;
            }
        }
        return true;
    }

    private String advancementJson(String description, String icon) {
        return "{\n"
                + "  \"display\": {\n"
                + "    \"icon\": { \"item\": \"" + icon + "\" },\n"
                + "    \"title\": \"" + jsonEscape(toastTitle) + "\",\n"
                + "    \"description\": \"" + jsonEscape(description) + "\",\n"
                + "    \"frame\": \"goal\",\n"
                + "    \"show_toast\": true,\n"
                + "    \"announce_to_chat\": false,\n"
                + "    \"hidden\": true\n"
                + "  },\n"
                + "  \"criteria\": { \"impossible\": { \"trigger\": \"minecraft:impossible\" } }\n"
                + "}\n";
    }

    private String jsonEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private void writeFile(File file, String content) {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            w.write(content);
        } catch (IOException e) {
            getLogger().warning("Не удалось записать " + file + ": " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- mob spawn control

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!mobSpawnBlocked) {
            return;
        }
        if (!mobWorlds.contains(event.getEntity().getWorld().getName())) {
            return;
        }
        if (mobAllowedReasons.contains(event.getSpawnReason())) {
            return;
        }
        event.setCancelled(true);
    }

    private void setMobSpawnBlocked(boolean value, String actor) {
        if (value == mobSpawnBlocked) {
            logMobAction(actor, "состояние без изменений: " + stateText());
            return;
        }
        mobSpawnBlocked = value;
        logMobAction(actor, "спавн мобов " + (value ? "ОТКЛЮЧЁН" : "ВКЛЮЧЁН"));
    }

    private String stateText() {
        return mobSpawnBlocked ? "ОТКЛЮЧЁН" : "включён";
    }

    private void logMobAction(String actor, String action) {
        String line = timestamp.format(new Date()) + " | " + actor + " | " + action;
        getLogger().info("[MobSpawn] " + line);
        try {
            if (!getDataFolder().exists()) {
                getDataFolder().mkdirs();
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(mobLogFile, true), StandardCharsets.UTF_8)) {
                writer.write(line + System.lineSeparator());
            }
        } catch (IOException e) {
            getLogger().warning("Не удалось записать mob-spawn.log: " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- rank

    /** Запись таблицы лидеров: имя игрока и вся заработанная им репутация (reptotal). */
    private static final class LeaderEntry {
        final String name;
        final int value;

        LeaderEntry(String name, int value) {
            this.name = name;
            this.value = value;
        }
    }

    private void updateAllRanks() {
        Scoreboard sb = mainScoreboard();
        Objective rankObjective = sb.getObjective(OBJ_RANK);
        if (rankObjective == null) {
            return;
        }
        // Ранжируем по СУММАРНО заработанной репутации (reptotal), а не по текущему
        // балансу (reputation): траты не должны понижать место в таблице лидеров.
        Objective total = sb.getObjective(OBJ_REPTOTAL);

        Set<String> names = new LinkedHashSet<>();
        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            String n = op.getName();
            if (n != null) {
                names.add(n);
            }
        }

        Map<String, Integer> values = new HashMap<>();
        for (String n : names) {
            values.put(n, scoreOf(total, n));
        }

        List<String> sorted = new ArrayList<>(names);
        sorted.sort((a, b) -> Integer.compare(values.get(b), values.get(a)));

        int index = 0;
        int place = 0;
        int lastValue = Integer.MIN_VALUE;
        for (String n : sorted) {
            index++;
            int value = values.get(n);
            if (value != lastValue) {
                place = index;
                lastValue = value;
            }
            setScore(OBJ_RANK, n, place);
        }

        // Снимок ТОП-N для голограммы-таблицы лидеров. Учитываем только игроков
        // с ненулевым итогом: список отсортирован по убыванию, поэтому на первом
        // же нуле можно остановиться (дальше все значения тоже ≤ 0).
        List<LeaderEntry> top = new ArrayList<>();
        for (String n : sorted) {
            if (top.size() >= topSize) {
                break;
            }
            int value = values.get(n);
            if (value <= 0) {
                break;
            }
            top.add(new LeaderEntry(n, value));
        }
        topEntries = top;
    }

    private int scoreOf(Objective o, String entry) {
        if (o == null) {
            return 0;
        }
        Score s = o.getScore(entry);
        return s.isScoreSet() ? s.getScore() : 0;
    }

    // ---------------------------------------------------------------- число → строка

    /**
     * Форматирует число для отображения (монеты/репутация) по правилу заказчика:
     *   • число ≥ 100 000 → сокращение с суффиксом «к» (в тысячах): 100000 → «100к»;
     *   • число  &lt; 100 000 → разряды разделяются пробелом: 12568 → «12 568».
     *
     * Почему НЕ java.text.NumberFormat / String.format("%,d"):
     *   1) зависят от Locale JVM — на других сборках дают запятую/неразрывный
     *      пробел, т.е. нестабильный результат (сервер RU/EN — разный вывод);
     *   2) дороже: DecimalFormat парсит паттерн, создаёт объект и синхронизирован;
     *   3) правило «≥100000 → к» всё равно требует отдельной ветки.
     * Ручная группировка детерминирована, потокобезопасна (без общего состояния) и
     * аллокационно лёгкая: один StringBuilder предрасчитанной ёмкости, O(разрядов).
     * Метод вызывается в контексте PAPI-запросов (обновление сайдбара ~2 раза/с на
     * игрока) — стоимости в наносекунды достаточно, кэш не требуется.
     */
    private static String formatNumber(long value) {
        if (value < 0) {
            return "-" + formatNumber(-value);
        }
        if (value >= 100_000L) {
            return Long.toString(value / 1000L) + "к";
        }
        if (value < 1000L) {
            return Long.toString(value);
        }
        String s = Long.toString(value);
        int n = s.length();
        StringBuilder sb = new StringBuilder(n + (n - 1) / 3);
        int head = n % 3;
        if (head == 0) {
            head = 3;
        }
        sb.append(s, 0, head);
        for (int i = head; i < n; i += 3) {
            sb.append(' ').append(s, i, i + 3);
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- placeholder expansion

    private int totalBlocks() {
        if (quests.isEmpty()) {
            return 0;
        }
        return (quests.size() + blockSize - 1) / blockSize;
    }

    private String blockLabel(OfflinePlayer player) {
        if (player == null) {
            return "";
        }
        int start = normalizeStart(score("qidx", player.getName()));
        return (start / blockSize + 1) + "/" + totalBlocks();
    }

    private boolean allDone(String name) {
        for (int i = 0; i < quests.size(); i++) {
            if (score(doneObjective(i), name) != 1) {
                return false;
            }
        }
        return !quests.isEmpty();
    }

    /** Награда квеста в виде строки с цветами (для голограммы/сайдбара/тоста/чата). */
    private String rewardText(Quest q) {
        if (q.rewardLabel != null && !q.rewardLabel.isEmpty()) {
            return q.rewardLabel;
        }
        List<String> parts = new ArrayList<>();
        if (q.rewardReputation > 0) {
            parts.add(rewardAmountText(q.rewardReputation));
        }
        if (q.rewardXp > 0) {
            parts.add("§b+" + q.rewardXp + " опыта");
        }
        if (parts.isEmpty()) {
            return q.rewardCommands.isEmpty() ? "§7—" : "§fпредметы";
        }
        return String.join("§7, ", parts);
    }

    /**
     * Строка «+N очков репутации» по шаблону currency.reward-text из reputation.yml.
     * Токены: {amount}/{currency}/{genitive}. Позволяет менять формулировку и цвет
     * награды БЕЗ правки кода (например, «{currency}» → «Влияние»).
     */
    private String rewardAmountText(int amount) {
        return currencyRewardText
                .replace("{amount}", String.valueOf(amount))
                .replace("{currency}", currencyName)
                .replace("{genitive}", currencyGenitive);
    }

    /** Индекс квеста слота (1..blockSize) в активном блоке, либо -1. */
    private int questIndex(OfflinePlayer player, int slot) {
        if (player == null || quests.isEmpty()) {
            return -1;
        }
        int start = normalizeStart(score("qidx", player.getName()));
        int idx = start + slot - 1;
        if (idx < 0 || idx >= quests.size()) {
            return -1;
        }
        return idx;
    }

    /**
     * Готовая строка для слота активного блока (1..blockSize): зелёная галочка
     * для выполненного квеста, серый маркер + прогресс для активного.
     */
    private String slotLine(OfflinePlayer player, int slot) {
        int idx = questIndex(player, slot);
        if (idx < 0) {
            return "";
        }
        Quest q = quests.get(idx);
        if (score(doneObjective(idx), player.getName()) == 1) {
            return "§a✔ " + q.label;
        }
        return "§7• " + q.label + " §e" + score(progressObjective(idx), player.getName()) + "§7/§e" + q.amount;
    }

    /** Строка награды для слота активного блока. */
    private String rewardLine(OfflinePlayer player, int slot) {
        int idx = questIndex(player, slot);
        if (idx < 0) {
            return "";
        }
        return "§8▸ §7Награда: " + rewardText(quests.get(idx));
    }

    /**
     * Минималистичная строка квеста для ГОЛОГРАММЫ (отдельно от сайдбара, который
     * продолжает использовать qslot). Выполненный квест — полностью зелёный с
     * галочкой; активный — белое название с выделенным жёлтым прогрессом.
     */
    private String holoSlotLine(OfflinePlayer player, int slot) {
        int idx = questIndex(player, slot);
        if (idx < 0) {
            return "";
        }
        Quest q = quests.get(idx);
        if (score(doneObjective(idx), player.getName()) == 1) {
            return "§a§l✔ " + q.label + " " + q.amount + "/" + q.amount;
        }
        return "§f§l• " + q.label + "  §e§l" + score(progressObjective(idx), player.getName()) + "/" + q.amount;
    }

    /**
     * Минималистичная строка награды для ГОЛОГРАММЫ: без слова «Награда».
     * Числовое значение выделено золотым, пояснение приглушено серым.
     */
    private String holoRewardLine(OfflinePlayer player, int slot) {
        int idx = questIndex(player, slot);
        if (idx < 0) {
            return "";
        }
        Quest q = quests.get(idx);
        if (q.rewardLabel != null && !q.rewardLabel.isEmpty()) {
            return "§8" + q.rewardLabel;
        }
        List<String> parts = new ArrayList<>();
        if (q.rewardReputation > 0) {
            parts.add("§8+§6§l" + q.rewardReputation + " §8" + currencyGenitive);
        }
        if (q.rewardXp > 0) {
            parts.add("§8+§6§l" + q.rewardXp + " §8опыта");
        }
        if (parts.isEmpty()) {
            return q.rewardCommands.isEmpty() ? "§8—" : "§8предметы";
        }
        return String.join(" §8• ", parts);
    }

    /** Подсказка под голограммой: показывается только для первого блока. */
    private String hintLine(OfflinePlayer player) {
        if (player == null || quests.isEmpty()) {
            return "";
        }
        int start = normalizeStart(score("qidx", player.getName()));
        if (start != 0) {
            return "";
        }
        return "§8Выполни 3 задания, откроются новые";
    }

    private final class HudExpansion extends PlaceholderExpansion {

        @Override
        public String getIdentifier() {
            return "bodayanhud";
        }

        @Override
        public String getAuthor() {
            return String.join(", ", BodaYanHud.this.getDescription().getAuthors());
        }

        @Override
        public String getVersion() {
            return BodaYanHud.this.getDescription().getVersion();
        }

        @Override
        public boolean persist() {
            return true;
        }

        @Override
        public String onRequest(OfflinePlayer player, String params) {
            if (params == null) {
                return null;
            }
            String p = params.toLowerCase(Locale.ROOT);
            if (p.equals("qblock")) {
                return blockLabel(player);
            }
            if (p.equals("coins")) {
                return player == null ? "0" : formatNumber(score("coins", player.getName()));
            }
            if (p.equals("reputation")) {
                return player == null ? "0" : formatNumber(score(OBJ_REPUTATION, player.getName()));
            }
            if (p.equals("reptotal")) {
                return player == null ? "0" : formatNumber(score(OBJ_REPTOTAL, player.getName()));
            }
            if (p.equals("rankplace")) {
                // Место игрока по ВСЕЙ заработанной репутации (objective rankplace).
                return player == null ? "" : String.valueOf(score(OBJ_RANK, player.getName()));
            }
            if (p.startsWith("topname") || p.startsWith("topvalue")) {
                // Участник ТОП-N: %bodayanhud_topname<N>% — имя, %bodayanhud_topvalue<N>% — сумма.
                boolean wantValue = p.startsWith("topvalue");
                int prefixLen = wantValue ? 8 : 7; // "topvalue" = 8, "topname" = 7
                int n;
                try {
                    n = Integer.parseInt(p.substring(prefixLen));
                } catch (NumberFormatException e) {
                    return null;
                }
                List<LeaderEntry> snap = topEntries;
                if (n < 1 || n > snap.size()) {
                    return "";
                }
                LeaderEntry entry = snap.get(n - 1);
                return wantValue ? formatNumber(entry.value) : entry.name;
            }
            if (p.equals("currency")) {
                return currencyName;
            }
            if (p.equals("qhint")) {
                return hintLine(player);
            }
            if (p.equals("qall_done")) {
                return player == null ? "false" : (allDone(player.getName()) ? "true" : "false");
            }
            if (p.startsWith("hslot") || p.startsWith("hrew")) {
                // Минималистичное оформление ГОЛОГРАММЫ (сайдбар продолжает использовать qslot/qrew).
                boolean reward = p.startsWith("hrew");
                int prefixLen = reward ? 4 : 5; // "hrew" = 4, "hslot" = 5
                int slot;
                try {
                    slot = Integer.parseInt(p.substring(prefixLen));
                } catch (NumberFormatException e) {
                    return null;
                }
                if (slot < 1 || slot > blockSize) {
                    return null;
                }
                return reward ? holoRewardLine(player, slot) : holoSlotLine(player, slot);
            }
            if (p.startsWith("qslot") || p.startsWith("qrew")) {
                boolean reward = p.startsWith("qrew");
                int prefixLen = reward ? 4 : 5; // "qrew" = 4, "qslot" = 5
                int slot;
                try {
                    slot = Integer.parseInt(p.substring(prefixLen));
                } catch (NumberFormatException e) {
                    return null;
                }
                if (slot < 1 || slot > blockSize) {
                    return null;
                }
                return reward ? rewardLine(player, slot) : slotLine(player, slot);
            }
            return null;
        }
    }

    // ---------------------------------------------------------------- command

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§eBodaYanHud §7— §f/bhud <status|reload|rank|mobs <on|off|toggle|status>|reset <player>|notify <source> <player> [detail]|rep <source <player> <id> [множитель]|list>|eco <list|set <секция.ключ> <value>|coins <player> <base> [категория]>>");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status":
                sender.sendMessage("§eBodaYanHud §7status §8(квестов: " + quests.size()
                        + ", блок: " + blockSize + ", правил уведомлений: " + notifyRules.size()
                        + ", источников " + currencyGenitive + ": " + repSources.size() + ")");
                sender.sendMessage("§7Правила (source→type): " + notifySummary());
                sender.sendMessage("§7Баланс экономики: множителей — " + econMul.size()
                        + " §8(/bhud eco list)");
                sender.sendMessage("§7Спавн мобов: " + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён")
                        + " §8(миры: " + mobWorlds + ")");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    String n = p.getName();
                    int start = normalizeStart(score("qidx", n));
                    sender.sendMessage("§7- §f" + n + "§7: " + currencyName + "=" + score(OBJ_REPUTATION, n)
                            + ", всего " + currencyGenitive + "=" + score(OBJ_REPTOTAL, n)
                            + ", место=#" + score(OBJ_RANK, n)
                            + ", блок=" + (start / blockSize + 1) + "/" + totalBlocks());
                    for (int i = start; i < start + blockSize && i < quests.size(); i++) {
                        Quest q = quests.get(i);
                        sender.sendMessage("§8    • " + q.label + ": "
                                + score(progressObjective(i), n) + "/" + q.amount
                                + (score(doneObjective(i), n) == 1 ? " §a✔" : ""));
                    }
                }
                return true;
            case "reload":
                reloadSettings();
                ensureObjectives();
                int created = generateAdvancements();
                boolean applied = false;
                try {
                    Bukkit.reloadData();
                    applied = true;
                } catch (Throwable t) {
                    getLogger().warning("reloadData не удался: " + t.getMessage());
                }
                sender.sendMessage("§aBodaYanHud перезагружен. Квестов: " + quests.size()
                        + ". Достижения-тосты: " + created + (applied ? " §7(применены)." : " §7(созданы; примените /reload)."));
                return true;
            case "rank":
                updateAllRanks();
                sender.sendMessage("§aРейтинг пересчитан.");
                return true;
            case "mobs":
                return handleMobs(sender, args);
            case "reset":
                if (args.length < 2) {
                    sender.sendMessage("§c/bhud reset <player>");
                    return true;
                }
                String target = args[1];
                setScore("qidx", target, 0);
                for (int i = 0; i < quests.size(); i++) {
                    setScore(progressObjective(i), target, 0);
                    setScore(doneObjective(i), target, 0);
                }
                sender.sendMessage("§aПрогресс квестов сброшен: " + target + ".");
                return true;
            case "notify":
                return handleNotify(sender, args);
            case "rep":
                return handleRep(sender, args);
            case "eco":
                return handleEco(sender, args);
            case "mat":
                return handleMat(sender, args);
            default:
                sender.sendMessage("§cНеизвестная подкоманда: " + args[0]);
                return true;
        }
    }

    /**
     * Диагностика резолва предмета квеста: /bhud mat &lt;id&gt;. Показывает, как
     * namespaced-id (ванильный/модовый) сопоставляется с реестром Material на этом
     * ядре (Mohist) — используется при настройке модовых требований quests.yml.
     */
    private boolean handleMat(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§c/bhud mat <itemId>  §7(напр. minecraft:stone, create:andesite_alloy)");
            return true;
        }
        String id = args[1];
        Material mm = Material.matchMaterial(id);
        sender.sendMessage("§7matchMaterial('" + id + "') = §f"
                + (mm == null ? "null" : mm.name() + " §8key=" + mm.getKey()));
        Material vv = null;
        try {
            vv = Material.valueOf(id.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            // ожидаемо для модовых id
        }
        sender.sendMessage("§7valueOf(upper) = §f" + (vv == null ? "null" : vv.name()));
        String want = id.toLowerCase(Locale.ROOT);
        Material scanned = null;
        for (Material v : Material.values()) {
            if (v.getKey().toString().equalsIgnoreCase(want)) {
                scanned = v;
                break;
            }
        }
        sender.sendMessage("§7scan(getKey) = §f" + (scanned == null ? "null" : scanned.name()));
        Material resolved = resolveMaterial(id);
        sender.sendMessage("§7RESOLVED = §f" + (resolved == null ? "null §c(квест будет пропущен)" : resolved.name())
                + "  §8всего Material=" + Material.values().length);
        return true;
    }

    /**
     * /bhud notify &lt;source&gt; &lt;player&gt; [detail] — уведомление о завершении квеста НПС.
     * Вызывается из скриптов CustomNPCs; тип/вид берутся из notify.yml по ключу source.
     * Так новые НПС подключаются без правок кода плагина.
     */
    private boolean handleNotify(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("§c/bhud notify <source> <player> [detail]");
            return true;
        }
        String source = args[1];
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().equalsIgnoreCase(args[2])) {
                    target = p;
                    break;
                }
            }
        }
        if (target == null) {
            sender.sendMessage("§cИгрок не найден: " + args[2]);
            return true;
        }
        StringBuilder detail = new StringBuilder();
        for (int i = 3; i < args.length; i++) {
            if (detail.length() > 0) {
                detail.append(' ');
            }
            detail.append(args[i]);
        }
        notify(source, target, detail.toString());
        return true;
    }

    /**
     * /bhud rep source &lt;player&gt; &lt;id&gt; [множитель] — начислить репутацию из
     * источника reputation.yml (id) указанному игроку. Основной источник — островные
     * квесты (начисляются плагином автоматически); эта команда подключает НОВЫЕ
     * источники (например, квесты НПС) без правки кода плагина. Множитель (≥ 1)
     * позволяет платить пропорционально (например, Мельник — за каждую порцию вклада).
     * /bhud rep list — показать все источники и их значения.
     */
    private boolean handleRep(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("list")) {
            if (repSources.isEmpty()) {
                sender.sendMessage("§cИсточники " + currencyGenitive + " не заданы в reputation.yml.");
                return true;
            }
            sender.sendMessage("§eИсточники " + currencyGenitive + " (§f" + currencyName + "§e):");
            for (RepSource rs : repSources.values()) {
                sender.sendMessage("§7- §f" + rs.id + "§7: " + (rs.enabled ? "§a" + rs.points : "§cвыкл"));
            }
            return true;
        }
        if (args.length < 4 || !args[1].equalsIgnoreCase("source")) {
            sender.sendMessage("§c/bhud rep source <player> <id> [множитель]  |  /bhud rep list");
            return true;
        }
        String playerName = args[2];
        String sourceId = args[3];
        int multiplier = args.length >= 5 ? Math.max(1, parseInt(args[4], 1)) : 1;
        if (!repSources.containsKey(sourceId)) {
            sender.sendMessage("§cНет источника '" + sourceId + "' в reputation.yml. Список: /bhud rep list");
            return true;
        }
        int gained = applyReputation(playerName, sourceId, multiplier);
        sender.sendMessage("§aНачислено " + currencyColor + gained + " " + currencyGenitive
                + " §a→ §f" + playerName + " §7(источник: " + sourceId
                + (multiplier > 1 ? ", ×" + multiplier : "") + ").");
        Player target = Bukkit.getPlayerExact(playerName);
        if (target != null && gained > 0) {
            target.sendMessage(currencyColor + "+" + gained + " " + currencyGenitive + " §7(" + sourceId + ")");
        }
        return true;
    }

    /**
     * /bhud eco — управление слоем балансировки экономики (economy.yml).
     *   list                                  — показать все множители;
     *   set &lt;секция.ключ&gt; &lt;value&gt;   — задать множитель (пишет в economy.yml и в scoreboard);
     *   coins &lt;player&gt; &lt;base&gt; [категория] — выдать монеты с учётом множителя категории
     *                                          (единая точка выдачи награды монетами для скриптов/датапаков).
     */
    private boolean handleEco(CommandSender sender, String[] args) {
        if (args.length < 2 || args[1].equalsIgnoreCase("list")) {
            sender.sendMessage("§eМножители баланса экономики §7(1.0 = без изменений):");
            for (Map.Entry<String, Double> e : econMul.entrySet()) {
                sender.sendMessage("§7- §f" + e.getKey() + " §7= §a" + fmtMul(e.getValue())
                        + " §8(#eco_" + e.getKey().replace('.', '_') + "=" + Math.round(e.getValue() * 1000) + ")");
            }
            sender.sendMessage("§7Правка: §f/bhud eco set <секция.ключ> <значение>");
            sender.sendMessage("§7Выдача монет: §f/bhud eco coins <player> <base> [категория] §7(категория = events|npc_quests|village_quests|island_quests)");
            return true;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("set")) {
            if (args.length < 4) {
                sender.sendMessage("§c/bhud eco set <секция.ключ> <значение>");
                return true;
            }
            String path = args[2];
            double val;
            try {
                val = Double.parseDouble(args[3].replace(',', '.'));
            } catch (NumberFormatException ex) {
                sender.sendMessage("§cНеверное значение: " + args[3]);
                return true;
            }
            if (val < 0) {
                val = 0;
            }
            econMul.put(path, val);
            saveEconomy(path, val);
            mirrorEconomy();
            sender.sendMessage("§aМножитель §f" + path + " §a= §f" + fmtMul(val) + " §7(применён и сохранён).");
            return true;
        }
        if (sub.equals("coins")) {
            if (args.length < 4) {
                sender.sendMessage("§c/bhud eco coins <player> <base> [категория]");
                return true;
            }
            String playerName = args[2];
            int base = parseInt(args[3], 0);
            String category = args.length >= 5 ? args[4] : "events";
            int amount = applyEcon(base, "coins", category);
            addScore(OBJ_COINS, playerName, amount);
            sender.sendMessage("§aМонеты: §f" + playerName + " §a+§f" + amount
                    + " §7(база " + base + " × " + fmtMul(econMul("coins", category)) + ", категория " + category + ")");
            return true;
        }
        sender.sendMessage("§c/bhud eco <list|set <секция.ключ> <значение>|coins <player> <base> [категория]>");
        return true;
    }

    /** Краткая сводка правил уведомлений для /bhud status. */
    private String notifySummary() {
        if (notifyRules.isEmpty()) {
            return "§cнет";
        }
        StringBuilder sb = new StringBuilder();
        for (NotifyRule r : notifyRules.values()) {
            if (sb.length() > 0) {
                sb.append("§7, ");
            }
            sb.append("§f").append(r.source).append("§7→§e").append(r.type);
        }
        return sb.toString();
    }

    private boolean handleMobs(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§c/bhud mobs <on|off|toggle|status>");
            return true;
        }
        String actor = sender.getName();
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "on":
                setMobSpawnBlocked(false, actor);
                sender.sendMessage("§aСпавн мобов ВКЛЮЧЁН на островах.");
                return true;
            case "off":
                setMobSpawnBlocked(true, actor);
                sender.sendMessage("§aСпавн мобов ОТКЛЮЧЁН на островах (" + mobWorlds + ").");
                return true;
            case "toggle":
                setMobSpawnBlocked(!mobSpawnBlocked, actor);
                sender.sendMessage("§aСпавн мобов: " + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён") + "§a.");
                return true;
            case "status":
                sender.sendMessage("§eСпавн мобов: " + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён")
                        + " §7(миры: " + mobWorlds + "; разрешённые причины: " + mobAllowedReasons + ")");
                return true;
            default:
                sender.sendMessage("§c/bhud mobs <on|off|toggle|status>");
                return true;
        }
    }
}
