package ru.applelauncher.islandguard;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.api.addons.GameModeAddon;
import world.bentobox.bentobox.api.events.BentoBoxReadyEvent;
import world.bentobox.bentobox.api.events.island.IslandCreateEvent;
import world.bentobox.bentobox.api.events.island.IslandCreatedEvent;
import world.bentobox.bentobox.api.events.island.IslandDeleteChunksEvent;
import world.bentobox.bentobox.api.events.island.IslandDeletedEvent;
import world.bentobox.bentobox.blueprints.dataobjects.BlueprintBundle;
import world.bentobox.bentobox.database.objects.Island;
import world.bentobox.bentobox.database.objects.IslandDeletion;
import world.bentobox.bentobox.managers.BlueprintsManager;
import world.bentobox.bentobox.managers.IslandsManager;

/**
 * IslandGuard — устраняет рассинхронизацию между метаданными острова (паспорт, /home)
 * и его физическим представлением (блоки в регионе мира).
 *
 * Причина бага: BentoBox сохраняет объект острова ДО завершения асинхронной вставки
 * blueprint, а незавершённое (продолженное после рестарта) удаление чанков может стереть
 * блоки только что созданного острова в той же ячейке сетки. В результате остаётся
 * "остров-фантом": метаданные и /home есть, блоков нет.
 *
 * Что делает плагин:
 *  1) при загрузке мира (BentoBoxReadyEvent) проверяет целостность всех островов
 *     и восстанавливает фантомы повторной вставкой blueprint;
 *  2) после создания острова форсирует запись региона на диск и отложенно перепроверяет
 *     целостность (защита от "стирания" устаревшим удалением чанков);
 *  3) при старте удаления чанков, если в ячейке уже есть живой остров — планирует
 *     восстановление после завершения удаления.
 */
public class IslandGuard extends JavaPlugin implements Listener {

    /** Ключ в island-blueprints.yml: uniqueId острова -> id blueprint bundle. */
    private final Map<String, String> islandBlueprints = new HashMap<>();
    /** Буфер: игрок -> выбранный bundle (IslandCreateEvent приходит до создания острова). */
    private final Map<UUID, String> pendingBundle = new HashMap<>();

    private File bpFile;
    private YamlConfiguration bpConfig;

    private boolean repairOnLoad = true;
    private boolean forceSaveOnCreate = true;
    private int guardDelayTicks = 100;
    private String defaultBlueprint = "";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        repairOnLoad = getConfig().getBoolean("repair-on-load", true);
        forceSaveOnCreate = getConfig().getBoolean("force-save-on-create", true);
        guardDelayTicks = getConfig().getInt("creation-guard-delay-ticks", 100);
        defaultBlueprint = getConfig().getString("default-blueprint", "");
        if (defaultBlueprint == null) {
            defaultBlueprint = "";
        }

        bpFile = new File(getDataFolder(), "island-blueprints.yml");
        loadBlueprintMap();

        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("IslandGuard включён (repair-on-load=" + repairOnLoad
                + ", force-save-on-create=" + forceSaveOnCreate
                + ", default-blueprint='" + defaultBlueprint + "')");
    }

    @Override
    public void onDisable() {
        saveBlueprintMap();
    }

    // ------------------------------------------------------------------ события

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBentoBoxReady(BentoBoxReadyEvent event) {
        if (!repairOnLoad) {
            return;
        }
        // Ждём, пока BentoBox полностью загрузит острова и миры.
        getServer().getScheduler().runTaskLater(this, this::validateAllIslands, 40L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onIslandCreate(IslandCreateEvent event) {
        BlueprintBundle bundle = event.getBlueprintBundle();
        UUID player = event.getPlayerUUID();
        if (bundle != null && player != null) {
            pendingBundle.put(player, bundle.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIslandCreated(IslandCreatedEvent event) {
        Island island = event.getIsland();
        if (island == null || island.isDeleted()) {
            return;
        }
        UUID player = event.getPlayerUUID();
        String bundle = player != null ? pendingBundle.remove(player) : null;
        if (bundle != null) {
            islandBlueprints.put(island.getUniqueId(), bundle);
            saveBlueprintMap();
        }

        // BentoBox сохранил остров ДО вставки blueprint => spawnPoint мог остаться пустым.
        if (island.getSpawnPoint(World.Environment.NORMAL) == null) {
            Location c = island.getCenter();
            if (c != null && c.getWorld() != null) {
                island.setSpawnPoint(World.Environment.NORMAL,
                        new Location(c.getWorld(), c.getBlockX() + 0.5, c.getBlockY() + 1, c.getBlockZ() + 0.5));
                islandManager().save(island);
                getLogger().info("Задан отсутствовавший spawnPoint острова " + island.getUniqueId());
            }
        }

        // Отложенная проверка целостности + принудительная запись региона.
        scheduleGuard(island, 0);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onIslandDeleteChunks(IslandDeleteChunksEvent event) {
        IslandDeletion info = event.getDeletedIslandInfo();
        if (info == null || info.getLocation() == null) {
            return;
        }
        // Устаревшее/продолженное удаление может стереть живой остров в той же ячейке.
        Optional<Island> at = islandManager().getIslandAt(info.getLocation());
        if (at.isPresent() && !at.get().isDeleted()) {
            Island live = at.get();
            getLogger().warning("Удаление чанков по адресу " + fmt(info.getLocation())
                    + " пересекается с живым островом " + live.getUniqueId()
                    + " — будет восстановлен после удаления.");
            getServer().getScheduler().runTaskLater(this, () -> scheduleGuard(live, 0), 200L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onIslandDeleted(IslandDeletedEvent event) {
        IslandDeletion info = event.getDeletedIslandInfo();
        if (info != null && info.getLocation() != null) {
            getLogger().info("Удаление чанков завершено: " + fmt(info.getLocation()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        // На случай "фантома", появившегося в рантайме: у игрока без видимого острова.
        getServer().getScheduler().runTaskLater(this, () -> {
            Island island = islandManager().getIsland(event.getPlayer().getWorld(), event.getPlayer().getUniqueId());
            if (island == null || island.isDeleted() || island.isSpawn()) {
                return;
            }
            if (!islandExists(island)) {
                getLogger().warning("Остров игрока " + event.getPlayer().getName() + " не имеет блоков — восстановление.");
                String bp = resolveBlueprint(island);
                if (bp != null) {
                    repair(island, bp);
                }
            }
        }, 60L);
    }

    // ------------------------------------------------------------------ проверка и восстановление

    private void validateAllIslands() {
        int ok = 0;
        int phantom = 0;
        int repaired = 0;
        for (Island island : islandManager().getIslands()) {
            if (island == null || island.isDeleted() || island.isSpawn()) {
                continue;
            }
            if (islandExists(island)) {
                ok++;
                continue;
            }
            phantom++;
            String bp = resolveBlueprint(island);
            getLogger().warning("Остров " + island.getUniqueId() + " (" + fmt(island.getCenter())
                    + ") без блоков — фантом. Восстановление blueprint='" + bp + "'");
            if (bp != null) {
                repair(island, bp);
                repaired++;
            }
        }
        getLogger().info("Проверка целостности при загрузке: целых=" + ok
                + ", фантомов=" + phantom + ", запущено восстановлений=" + repaired);
    }

    /**
     * Физически ли существует остров. Надёжный якорь — bedrock в центре острова
     * (BentoBox выравнивает bedrock blueprint ровно в центр). Если bedrock нет —
     * делаем грубое сканирование области, чтобы исключить ложные срабатывания.
     */
    private boolean islandExists(Island island) {
        Location c = island.getCenter();
        if (c == null || c.getWorld() == null) {
            return true;
        }
        World w = c.getWorld();
        int cx = c.getBlockX();
        int cy = c.getBlockY();
        int cz = c.getBlockZ();
        if (w.getBlockAt(cx, cy, cz).getType() == Material.BEDROCK) {
            return true;
        }
        int r = island.getProtectionRange();
        if (r < 4) {
            r = island.getRange();
        }
        if (r > 24) {
            r = 24;
        }
        for (int dx = -r; dx <= r; dx += 4) {
            for (int dz = -r; dz <= r; dz += 4) {
                for (int dy = -8; dy <= 12; dy += 2) {
                    if (w.getBlockAt(cx + dx, cy + dy, cz + dz).getType() != Material.AIR) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void scheduleGuard(Island island, int attempt) {
        long delay = attempt == 0 ? Math.max(1, guardDelayTicks) : 200L;
        getServer().getScheduler().runTaskLater(this, () -> {
            if (island.isDeleted()) {
                return;
            }
            if (!islandExists(island)) {
                getLogger().warning("Остров " + island.getUniqueId() + " (" + fmt(island.getCenter())
                        + ") пуст (попытка " + (attempt + 1) + ") — восстановление.");
                String bp = resolveBlueprint(island);
                if (bp != null) {
                    repair(island, bp);
                }
                if (attempt < 2) {
                    scheduleGuard(island, attempt + 1);
                }
            } else {
                flushWorld(island);
            }
        }, delay);
    }

    private void repair(Island island, String bundleId) {
        GameModeAddon addon = findAddon(island);
        if (addon == null) {
            getLogger().severe("Не найден GameModeAddon для острова " + island.getUniqueId() + " — восстановление невозможно.");
            return;
        }
        String bundle = bundleId;
        BlueprintsManager bpm = BentoBox.getInstance().getBlueprintsManager();
        Map<String, BlueprintBundle> bundles = bpm.getBlueprintBundles(addon);
        if (bundles == null || !bundles.containsKey(bundle)) {
            BlueprintBundle def = bpm.getDefaultBlueprintBundle(addon);
            if (def != null) {
                bundle = def.getUniqueId();
            }
        }
        getLogger().info("Вставка blueprint '" + bundle + "' в " + fmt(island.getCenter())
                + " (остров " + island.getUniqueId() + ")");
        boolean started = bpm.paste(addon, island, bundle, () -> {
            // После вставки BentoBox сам заполняет spawnPoint/home. Фиксируем данные и регион на диск.
            islandManager().save(island);
            flushWorld(island);
            getLogger().info("Остров " + island.getUniqueId() + " восстановлен и сохранён.");
        });
        if (!started) {
            getLogger().severe("Не удалось запустить вставку blueprint '" + bundle + "'.");
        }
    }

    private String resolveBlueprint(Island island) {
        String bp = islandBlueprints.get(island.getUniqueId());
        if (bp == null || bp.isEmpty()) {
            bp = defaultBlueprint;
        }
        return (bp == null || bp.isEmpty()) ? null : bp;
    }

    private GameModeAddon findAddon(Island island) {
        World w = island.getWorld();
        if (w == null) {
            return null;
        }
        for (GameModeAddon addon : BentoBox.getInstance().getAddonsManager().getGameModeAddons()) {
            if (w.equals(addon.getOverWorld())) {
                return addon;
            }
        }
        return null;
    }

    /** Принудительно сохраняет мир на диск (блоки прошлой вставки не теряются при рестарте). */
    private void flushWorld(Island island) {
        if (!forceSaveOnCreate) {
            return;
        }
        World w = island.getWorld();
        if (w != null) {
            w.save();
        }
    }

    private IslandsManager islandManager() {
        return BentoBox.getInstance().getIslands();
    }

    private static String fmt(Location loc) {
        if (loc == null) {
            return "null";
        }
        return (loc.getWorld() != null ? loc.getWorld().getName() : "?")
                + " " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }

    // ------------------------------------------------------------------ команда

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "check" : args[0].toLowerCase();
        if (sub.equals("check")) {
            sender.sendMessage("[IslandGuard] Проверка целостности...");
            getServer().getScheduler().runTask(this, () -> {
                int bad = 0;
                for (Island island : islandManager().getIslands()) {
                    if (island == null || island.isDeleted() || island.isSpawn()) {
                        continue;
                    }
                    boolean exists = islandExists(island);
                    if (!exists) {
                        bad++;
                    }
                    sender.sendMessage("  " + island.getUniqueId() + " @ " + fmt(island.getCenter())
                            + " -> " + (exists ? "OK" : "ПУСТО (фантом)"));
                }
                sender.sendMessage("[IslandGuard] Фантомов: " + bad);
            });
            return true;
        }
        if (sub.equals("repair")) {
            sender.sendMessage("[IslandGuard] Восстановление пустых островов...");
            getServer().getScheduler().runTask(this, () -> {
                int n = 0;
                for (Island island : islandManager().getIslands()) {
                    if (island == null || island.isDeleted() || island.isSpawn()) {
                        continue;
                    }
                    if (!islandExists(island)) {
                        String bp = resolveBlueprint(island);
                        if (bp != null) {
                            repair(island, bp);
                            n++;
                        }
                    }
                }
                sender.sendMessage("[IslandGuard] Запущено восстановлений: " + n);
            });
            return true;
        }
        sender.sendMessage("[IslandGuard] Использование: /" + label + " <check|repair>");
        return true;
    }

    // ------------------------------------------------------------------ хранилище blueprint

    private void loadBlueprintMap() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            getLogger().warning("Не удалось создать папку данных плагина.");
        }
        bpConfig = YamlConfiguration.loadConfiguration(bpFile);
        islandBlueprints.clear();
        if (bpConfig.isConfigurationSection("islands")) {
            for (String key : bpConfig.getConfigurationSection("islands").getKeys(false)) {
                islandBlueprints.put(key, bpConfig.getString("islands." + key));
            }
        }
    }

    private void saveBlueprintMap() {
        if (bpConfig == null) {
            return;
        }
        bpConfig.set("islands", null);
        for (Map.Entry<String, String> e : islandBlueprints.entrySet()) {
            bpConfig.set("islands." + e.getKey(), e.getValue());
        }
        try {
            bpConfig.save(bpFile);
        } catch (IOException ex) {
            getLogger().warning("Не удалось сохранить island-blueprints.yml: " + ex.getMessage());
        }
    }
}
