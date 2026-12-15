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
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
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
 * Награды: рубины (reward-rubies), опыт (reward-xp) и произвольные предметы через
 * консольные команды (reward-commands, %player% = имя игрока) — это позволяет
 * выдавать любые предметы, в том числе модовые и с NBT.
 *
 * Персистентность — в scoreboard objectives (главный scoreboard):
 *   qidx        — индекс первого квеста активного блока (0/3/6/9)
 *   qp<i>       — прогресс квеста i (0..amount)
 *   qd<i>       — флаг завершения квеста i (0/1)
 *   rankplace   — место игрока в рейтинге по рубинам
 *   rubies      — валюта (существующий objective)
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
 * (скан инвентаря 1 раз в секунду + события взятия/переноса/крафта). Попап —
 * advancement-toast справа сверху; файлы достижений плагин создаёт сам из
 * quests.yml (world/datapacks/bodayan_quests) и применяет через reloadData()
 * при /bhud reload.
 */
public class BodaYanHud extends JavaPlugin implements Listener {

    /** Описание одного квеста из quests.yml. */
    private static final class Quest {
        final String id;
        final String label;
        final Material material;
        final int amount;
        final int rewardRubies;
        final int rewardXp;
        final List<String> rewardCommands;
        final String rewardLabel;

        Quest(String id, String label, Material material, int amount,
              int rewardRubies, int rewardXp, List<String> rewardCommands, String rewardLabel) {
            this.id = id;
            this.label = label;
            this.material = material;
            this.amount = amount;
            this.rewardRubies = rewardRubies;
            this.rewardXp = rewardXp;
            this.rewardCommands = rewardCommands;
            this.rewardLabel = rewardLabel;
        }
    }

    private final List<Quest> quests = new ArrayList<>();
    private File questsFile;
    private int blockSize = 3;
    private long rankIntervalTicks;

    private String popupType = "advancement";
    private int popupFadeIn;
    private int popupStay;
    private int popupFadeOut;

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

        reloadSettings();
        ensureObjectives();
        Bukkit.getPluginManager().registerEvents(this, this);

        mobSpawnBlocked = getConfig().getBoolean("mob-spawn-control.blocked-on-start", false);

        generateAdvancements();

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
            Material material;
            try {
                material = Material.valueOf(String.valueOf(mat).trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                getLogger().warning("Неизвестный материал квеста '" + id + "': " + mat);
                continue;
            }
            Object labelRaw = m.get("label");
            String label = labelRaw == null ? String.valueOf(id) : String.valueOf(labelRaw);
            int amount = Math.max(1, parseInt(m.get("amount"), 1));
            int rubies = parseInt(m.get("reward-rubies"), 0);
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
            quests.add(new Quest(String.valueOf(id), label, material, amount, rubies, xp, commands, rewardLabel));
        }

        popupType = getConfig().getString("popup.type", "advancement");
        popupFadeIn = getConfig().getInt("popup.fade-in-ticks", 10);
        popupStay = getConfig().getInt("popup.stay-ticks", 40);
        popupFadeOut = getConfig().getInt("popup.fade-out-ticks", 10);

        long secs = Math.max(5L, getConfig().getLong("rank.update-interval-seconds", 60L));
        rankIntervalTicks = secs * 20L;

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

    // ---------------------------------------------------------------- objectives

    private Scoreboard mainScoreboard() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    private void ensureObjectives() {
        Scoreboard sb = mainScoreboard();
        ensure(sb, "rankplace");
        ensure(sb, "rubies");
        ensure(sb, "qidx");
        ensure(sb, "quests_done");
        for (int i = 0; i < quests.size(); i++) {
            ensure(sb, progressObjective(i));
            ensure(sb, doneObjective(i));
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
        if (q.rewardRubies != 0) {
            addScore("rubies", name, q.rewardRubies);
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
        getLogger().info("[Quest] " + name + " выполнил квест «" + q.label + "» (рубины=" + q.rewardRubies
                + ", xp=" + q.rewardXp + ", команд=" + q.rewardCommands.size() + ").");
    }

    /** Всплывающее окно-подтверждение (advancement-toast) + короткое сообщение в чат. */
    private void showQuestComplete(Player player, Quest q) {
        String reward = rewardText(q);
        if ("title".equalsIgnoreCase(popupType)) {
            player.sendTitle("§a§l✔ §fКвест выполнен!",
                    "§e" + q.label + " §8• §7Награда: " + reward,
                    popupFadeIn, popupStay, popupFadeOut);
        } else {
            grantToast(player, q.id);
        }
        player.sendMessage("§8[§6Квесты§8] §a§l✔ §fКвест «§e" + q.label + "§f» выполнен! §7Награда: " + reward + "§7.");
    }

    /** Выдаёт достижение-«тост» справа сверху (датапак bodayan_quests). */
    private void grantToast(Player player, String questId) {
        NamespacedKey key = new NamespacedKey(this, "quests/" + questId);
        Advancement advancement = Bukkit.getAdvancement(key);
        if (advancement == null) {
            getLogger().warning("[Quest] Достижение не найдено: " + key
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

    /** Каталог датапака достижений (world/datapacks/bodayan_quests). */
    private File datapackDir() {
        File container = Bukkit.getWorldContainer();
        String level = null;
        List<World> worlds = Bukkit.getWorlds();
        if (!worlds.isEmpty()) {
            level = worlds.get(0).getName();
        }
        if (level == null) {
            level = readLevelName(container);
        }
        if (level == null || level.isEmpty()) {
            level = "world";
        }
        return new File(new File(container, level), "datapacks" + File.separator + "bodayan_quests");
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

    /** Создаёт/обновляет датапак с достижениями-тостами. Возвращает число квестов. */
    private int generateAdvancements() {
        if (quests.isEmpty()) {
            return 0;
        }
        File root = datapackDir();
        File dir = new File(root, "data" + File.separator + "bodayanhud"
                + File.separator + "advancements" + File.separator + "quests");
        if (!dir.exists() && !dir.mkdirs()) {
            getLogger().warning("Не удалось создать каталог достижений: " + dir);
            return 0;
        }
        writeFile(new File(root, "pack.mcmeta"),
                "{\n  \"pack\": {\n    \"pack_format\": 6,\n"
                        + "    \"description\": \"bodaYan — тосты-достижения островных квестов\"\n  }\n}\n");
        for (Quest q : quests) {
            writeFile(new File(dir, q.id + ".json"), advancementJson(q));
        }
        return quests.size();
    }

    private String advancementJson(Quest q) {
        String title = "§a✔ §fКвест выполнен!";
        String desc = "§e" + q.label + " §8• §7Награда: " + rewardText(q);
        return "{\n"
                + "  \"display\": {\n"
                + "    \"icon\": { \"item\": \"minecraft:" + q.material.name().toLowerCase(Locale.ROOT) + "\" },\n"
                + "    \"title\": \"" + jsonEscape(title) + "\",\n"
                + "    \"description\": \"" + jsonEscape(desc) + "\",\n"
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

    private void updateAllRanks() {
        Scoreboard sb = mainScoreboard();
        Objective rankObjective = sb.getObjective("rankplace");
        if (rankObjective == null) {
            return;
        }
        Objective rubies = sb.getObjective("rubies");

        Set<String> names = new LinkedHashSet<>();
        for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
            String n = op.getName();
            if (n != null) {
                names.add(n);
            }
        }

        Map<String, Integer> values = new HashMap<>();
        for (String n : names) {
            values.put(n, scoreOf(rubies, n));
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
            setScore("rankplace", n, place);
        }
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
     * Форматирует число для отображения (монеты/рубины) по правилу заказчика:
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
        if (q.rewardRubies > 0) {
            parts.add("§6+" + q.rewardRubies + " рубинов");
        }
        if (q.rewardXp > 0) {
            parts.add("§b+" + q.rewardXp + " опыта");
        }
        if (parts.isEmpty()) {
            return q.rewardCommands.isEmpty() ? "§7—" : "§fпредметы";
        }
        return String.join("§7, ", parts);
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

    /** Подсказка под голограммой: показывается только для первого блока. */
    private String hintLine(OfflinePlayer player) {
        if (player == null || quests.isEmpty()) {
            return "";
        }
        int start = normalizeStart(score("qidx", player.getName()));
        if (start != 0) {
            return "";
        }
        return "§7Собери предметы и выполни все квесты — откроется новый блок!";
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
            if (p.equals("rubies")) {
                return player == null ? "0" : formatNumber(score("rubies", player.getName()));
            }
            if (p.equals("qhint")) {
                return hintLine(player);
            }
            if (p.equals("qall_done")) {
                return player == null ? "false" : (allDone(player.getName()) ? "true" : "false");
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
            sender.sendMessage("§eBodaYanHud §7— §f/bhud <status|reload|rank|mobs <on|off|toggle|status>|reset <player>>");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status":
                sender.sendMessage("§eBodaYanHud §7status §8(квестов: " + quests.size()
                        + ", блок: " + blockSize + ", попап: " + popupType + ")");
                sender.sendMessage("§7Спавн мобов: " + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён")
                        + " §8(миры: " + mobWorlds + ")");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    String n = p.getName();
                    int start = normalizeStart(score("qidx", n));
                    sender.sendMessage("§7- §f" + n + "§7: рубины=" + score("rubies", n)
                            + ", место=#" + score("rankplace", n)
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
            default:
                sender.sendMessage("§cНеизвестная подкоманда: " + args[0]);
                return true;
        }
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
