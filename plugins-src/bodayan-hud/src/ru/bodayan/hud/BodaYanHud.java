package ru.bodayan.hud;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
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
 * Единственный источник данных — scoreboard objectives главного scoreboard:
 *   qcb (0..N) — прогресс «Булыжник»  (N = cobblestone.target)
 *   qgr (0..M) — прогресс «Гравий»     (M = gravel.target)
 *   qdonewb / qdonecb / qdonegr — флаги завершения квестов (0/1)
 *   rankplace — место игрока в рейтинге по рубинам
 * Балансы coins/rubies НЕ дублируются: используются существующие objectives.
 *
 * ВАЖНО: имена objectives НЕ должны содержать символов «_». Расширение
 * PlaceholderAPI «ScoreboardObjectives» разбирает аргумент по «_», поэтому
 * объективы вида rank_place / q_done_* давали «#PNF» (Player Not Found) и «0».
 *
 * Оба интерфейса (голограмма DecentHolograms и сайдбар TAB) читают эти
 * значения через PlaceholderAPI (%objective_scorep_<obj>%) — второй системы
 * учёта не создаётся.
 *
 * Завершение квестов происходит в момент появления предмета квеста в инвентаре
 * игрока (скан инвентаря 1 раз в секунду + события взятия/переноса/крафта).
 */
public class BodaYanHud extends JavaPlugin implements Listener {

    private int targetCobble;
    private int targetGravel;
    private int rewardWorkbench;
    private int rewardCobble;
    private int rewardGravel;
    private long rankIntervalTicks;

    private boolean popupEnabled;
    private int popupFadeIn;
    private int popupStay;
    private int popupFadeOut;

    private boolean mobSpawnBlocked;
    private final Set<String> mobWorlds = new HashSet<>();
    private final Set<SpawnReason> mobAllowedReasons = EnumSet.noneOf(SpawnReason.class);
    private File mobLogFile;

    private final SimpleDateFormat timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();
        ensureObjectives();
        Bukkit.getPluginManager().registerEvents(this, this);

        mobSpawnBlocked = getConfig().getBoolean("mob-spawn-control.blocked-on-start", false);

        // Периодический скан инвентарей — завершение квестов по факту наличия предмета.
        for (Player p : Bukkit.getOnlinePlayers()) {
            checkPlayer(p);
        }
        updateAllRanks();

        long rankInterval = rankIntervalTicks;
        Bukkit.getScheduler().runTaskTimer(this, this::updateAllRanks, rankInterval, rankInterval);
        Bukkit.getScheduler().runTaskTimer(this, this::scanInventories, 20L, 20L);

        getLogger().info("BodaYanHud включён. Булыжник=0.." + targetCobble
                + ", гравий=0.." + targetGravel
                + "; награды (рубины): верстак=" + rewardWorkbench
                + ", булыжник=" + rewardCobble + ", гравий=" + rewardGravel
                + ". Спавн мобов: " + (mobSpawnBlocked ? "ОТКЛЮЧЁН" : "включён") + ".");
    }

    private void reloadSettings() {
        reloadConfig();
        targetCobble = Math.max(1, getConfig().getInt("quests.cobblestone.target", 32));
        targetGravel = Math.max(1, getConfig().getInt("quests.gravel.target", 16));
        rewardWorkbench = getConfig().getInt("quests.workbench.reward-rubies", 10);
        rewardCobble = getConfig().getInt("quests.cobblestone.reward-rubies", 15);
        rewardGravel = getConfig().getInt("quests.gravel.reward-rubies", 25);
        long secs = Math.max(5L, getConfig().getLong("rank.update-interval-seconds", 60L));
        rankIntervalTicks = secs * 20L;

        popupEnabled = getConfig().getBoolean("quests.popup.enabled", true);
        popupFadeIn = getConfig().getInt("quests.popup.fade-in-ticks", 10);
        popupStay = getConfig().getInt("quests.popup.stay-ticks", 60);
        popupFadeOut = getConfig().getInt("quests.popup.fade-out-ticks", 20);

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

    // ---------------------------------------------------------------- objectives

    private Scoreboard mainScoreboard() {
        return Bukkit.getScoreboardManager().getMainScoreboard();
    }

    private void ensureObjectives() {
        Scoreboard sb = mainScoreboard();
        ensure(sb, "qcb");
        ensure(sb, "qgr");
        ensure(sb, "qdonewb");
        ensure(sb, "qdonecb");
        ensure(sb, "qdonegr");
        ensure(sb, "rankplace");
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

    /**
     * Проверяет инвентарь игрока и завершает квесты, предметы которых появились
     * в нужном количестве. Прогресс квестов «Булыжник»/«Гравий» = число предметов
     * в инвентаре (с потолком равным цели).
     */
    private void checkPlayer(Player player) {
        if (player == null) {
            return;
        }
        String name = player.getName();
        PlayerInventory inv = player.getInventory();

        if (score("qdonewb", name) == 0 && countItem(inv, Material.CRAFTING_TABLE) >= 1) {
            completeQuest(player, "qdonewb", rewardWorkbench, "Верстак");
        }

        if (score("qdonecb", name) == 0) {
            int cobble = countItem(inv, Material.COBBLESTONE);
            if (cobble >= targetCobble) {
                setScore("qcb", name, targetCobble);
                completeQuest(player, "qdonecb", rewardCobble, "Булыжник");
            } else {
                setScore("qcb", name, cobble);
            }
        }

        if (score("qdonegr", name) == 0) {
            int gravel = countItem(inv, Material.GRAVEL);
            if (gravel >= targetGravel) {
                setScore("qgr", name, targetGravel);
                completeQuest(player, "qdonegr", rewardGravel, "Гравий");
            } else {
                setScore("qgr", name, gravel);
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

    private void completeQuest(Player player, String doneObjective, int rubies, String label) {
        String name = player.getName();
        setScore(doneObjective, name, 1);
        if (rubies != 0) {
            addScore("rubies", name, rubies);
        }
        addScore("quests_done", name, 1);
        showQuestComplete(player, label, rubies);
        getLogger().info("[Quest] " + name + " выполнил квест «" + label + "» (+" + rubies + " рубинов).");
    }

    /** Всплывающее информационное окно (title + subtitle) и подтверждение в чате. */
    private void showQuestComplete(Player player, String label, int rubies) {
        if (popupEnabled) {
            player.sendTitle("§a§l✔ §fКвест выполнен!",
                    "§e" + label + " §8• §7Награда: §6+" + rubies + " рубинов",
                    popupFadeIn, popupStay, popupFadeOut);
        }
        player.sendMessage("§8[§6Квесты§8] §a§l✔ §fКвест «§e" + label + "§f» выполнен! "
                + "§7Награда: §6+" + rubies + " рубинов§7.");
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

    // ---------------------------------------------------------------- command

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§eBodaYanHud §7— §f/bhud <status|reload|rank|mobs <on|off|toggle|status>|reset <player> <all|cobble|gravel|workbench>>");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "status":
                sender.sendMessage("§eBodaYanHud §7status");
                sender.sendMessage("§7Булыжник: 0.." + targetCobble + " (+" + rewardCobble + "♦)");
                sender.sendMessage("§7Гравий: 0.." + targetGravel + " (+" + rewardGravel + "♦)");
                sender.sendMessage("§7Верстак: +" + rewardWorkbench + "♦");
                sender.sendMessage("§7Спавн мобов: " + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён")
                        + " §8(миры: " + mobWorlds + ")");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    String n = p.getName();
                    sender.sendMessage("§7- §f" + n + "§7: монеты=" + score("coins", n)
                            + ", рубины=" + score("rubies", n)
                            + ", место=#" + score("rankplace", n)
                            + ", верстак=" + score("qdonewb", n)
                            + ", булыжник=" + score("qcb", n) + "/" + targetCobble
                            + ", гравий=" + score("qgr", n) + "/" + targetGravel);
                }
                return true;
            case "reload":
                reloadSettings();
                ensureObjectives();
                sender.sendMessage("§aBodaYanHud перезагружен. Спавн мобов: "
                        + (mobSpawnBlocked ? "§cОТКЛЮЧЁН" : "§aвключён") + "§a.");
                return true;
            case "rank":
                updateAllRanks();
                sender.sendMessage("§aРейтинг пересчитан.");
                return true;
            case "mobs":
                return handleMobs(sender, args);
            case "reset":
                if (args.length < 3) {
                    sender.sendMessage("§c/bhud reset <player> <all|cobble|gravel|workbench>");
                    return true;
                }
                String target = args[1];
                String what = args[2].toLowerCase();
                if (what.equals("all") || what.equals("cobble")) {
                    setScore("qcb", target, 0);
                    setScore("qdonecb", target, 0);
                }
                if (what.equals("all") || what.equals("gravel")) {
                    setScore("qgr", target, 0);
                    setScore("qdonegr", target, 0);
                }
                if (what.equals("all") || what.equals("workbench")) {
                    setScore("qdonewb", target, 0);
                }
                sender.sendMessage("§aСброшено: " + target + " (" + what + ").");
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
