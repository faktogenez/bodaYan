package ru.bodayan.hud;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.advancement.Advancement;
import org.bukkit.advancement.AdvancementProgress;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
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
import java.io.FileOutputStream;
import java.io.IOException;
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
import java.util.Map;
import java.util.Set;

/**
 * BodaYanHud — единый движок островных квестов, рейтинга и управления спавном мобов.
 *
 * Квесты задаются списком в config.yml (quests.list) и разбиты на блоки
 * (quests.block-size, по умолчанию 3). Игрок выполняет активный блок; после
 * выполнения всех квестов блока показывается следующий блок.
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
 * advancement-toast справа сверху (датапак bodayan_quests).
 */
public class BodaYanHud extends JavaPlugin implements Listener {

    /** Описание одного квеста из config.yml (quests.list). */
    private static final class Quest {
        final String id;
        final String label;
        final Material material;
        final int amount;
        final int reward;

        Quest(String id, String label, Material material, int amount, int reward) {
            this.id = id;
            this.label = label;
            this.material = material;
            this.amount = amount;
            this.reward = reward;
        }
    }

    private final List<Quest> quests = new ArrayList<>();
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
        reloadSettings();
        ensureObjectives();
        Bukkit.getPluginManager().registerEvents(this, this);

        mobSpawnBlocked = getConfig().getBoolean("mob-spawn-control.blocked-on-start", false);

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
        reloadConfig();
        blockSize = Math.max(1, getConfig().getInt("quests.block-size", 3));

        quests.clear();
        for (Map<?, ?> m : getConfig().getMapList("quests.list")) {
            Object id = m.get("id");
            Object mat = m.get("material");
            if (id == null || mat == null) {
                getLogger().warning("Пропущен квест без id/material: " + m);
                continue;
            }
            Material material;
            try {
                material = Material.valueOf(String.valueOf(mat).trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                getLogger().warning("Неизвестный материал квеста '" + id + "': " + mat);
                continue;
            }
            Object label = m.get("label");
            int amount = Math.max(1, parseInt(m.get("amount"), 1));
            int reward = parseInt(m.get("reward-rubies"), 0);
            quests.add(new Quest(String.valueOf(id),
                    label == null ? String.valueOf(id) : String.valueOf(label),
                    material, amount, reward));
        }

        popupType = getConfig().getString("quests.popup.type", "advancement");
        popupFadeIn = getConfig().getInt("quests.popup.fade-in-ticks", 10);
        popupStay = getConfig().getInt("quests.popup.stay-ticks", 40);
        popupFadeOut = getConfig().getInt("quests.popup.fade-out-ticks", 10);

        long secs = Math.max(5L, getConfig().getLong("rank.update-interval-seconds", 60L));
        rankIntervalTicks = secs * 20L;

        mobWorlds.clear();
        mobWorlds.addAll(getConfig().getStringList("mob-spawn-control.worlds"));

        mobAllowedReasons.clear();
        for (String reason : getConfig().getStringList("mob-spawn-control.allow-reasons")) {
            try {
                mobAllowedReasons.add(SpawnReason.valueOf(reason.trim().toUpperCase()));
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
        if (q.reward != 0) {
            addScore("rubies", name, q.reward);
        }
        addScore("quests_done", name, 1);
        showQuestComplete(player, q);
        getLogger().info("[Quest] " + name + " выполнил квест «" + q.label + "» (+" + q.reward + " рубинов).");
    }

    /** Всплывающее окно-подтверждение (advancement-toast) + короткое сообщение в чат. */
    private void showQuestComplete(Player player, Quest q) {
        if ("title".equalsIgnoreCase(popupType)) {
            player.sendTitle("§a§l✔ §fКвест выполнен!",
                    "§e" + q.label + " §8• §7Награда: §6+" + q.reward + " рубинов",
                    popupFadeIn, popupStay, popupFadeOut);
        } else {
            grantToast(player, q.id);
        }
        player.sendMessage("§8[§6Квесты§8] §a§l✔ §fКвест «§e" + q.label + "§f» выполнен! "
                + "§7Награда: §6+" + q.reward + " рубинов§7.");
    }

    /** Выдаёт достижение-«тост» справа сверху (датапак bodayan_quests). */
    private void grantToast(Player player, String questId) {
        NamespacedKey key = new NamespacedKey(this, "quests/" + questId);
        Advancement advancement = Bukkit.getAdvancement(key);
        if (advancement == null) {
            getLogger().warning("[Quest] Достижение не найдено: " + key
                    + " — проверьте датапак bodayan_quests (world/datapacks).");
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

    /**
     * Готовая строка для слота активного блока (1..blockSize): зелёная галочка
     * для выполненного квеста, серый маркер + прогресс для активного.
     */
    private String slotLine(OfflinePlayer player, int slot) {
        if (player == null) {
            return "";
        }
        String name = player.getName();
        int start = normalizeStart(score("qidx", name));
        int idx = start + slot - 1;
        if (idx < 0 || idx >= quests.size()) {
            return "";
        }
        Quest q = quests.get(idx);
        if (score(doneObjective(idx), name) == 1) {
            return "§a✔ " + q.label;
        }
        return "§7• " + q.label + " §e" + score(progressObjective(idx), name) + "§7/§e" + q.amount;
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
            String p = params.toLowerCase();
            if (p.equals("qblock")) {
                return blockLabel(player);
            }
            if (p.equals("qall_done")) {
                return player == null ? "false" : (allDone(player.getName()) ? "true" : "false");
            }
            if (p.startsWith("qslot")) {
                int slot;
                try {
                    slot = Integer.parseInt(p.substring(5));
                } catch (NumberFormatException e) {
                    return null;
                }
                if (slot < 1 || slot > blockSize) {
                    return null;
                }
                return slotLine(player, slot);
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
        switch (args[0].toLowerCase()) {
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
                sender.sendMessage("§aBodaYanHud перезагружен. Квестов: " + quests.size() + ".");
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
        switch (args[1].toLowerCase()) {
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
