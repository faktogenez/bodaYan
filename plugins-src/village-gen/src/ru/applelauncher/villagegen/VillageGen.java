package ru.applelauncher.villagegen;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.api.addons.GameModeAddon;
import world.bentobox.bentobox.api.events.BentoBoxReadyEvent;
import world.bentobox.bentobox.blueprints.dataobjects.BlueprintBundle;
import world.bentobox.bentobox.database.objects.Island;
import world.bentobox.bentobox.managers.BlueprintsManager;
import world.bentobox.bentobox.managers.IslandsManager;

/**
 * VillageGen — строит "СкайБлок Деревню" на чистой базе BentoBox/BSkyBlock.
 *
 * Что делает:
 *   1) создаёт центральный остров-спавн в ячейке сетки (0,0) с bedrock на (0,85,0)
 *      и точкой входа на платформе, вставляя blueprint-бандл "spawn";
 *   2) создаёт РОВНО 12 островов вокруг спавна по сетке B1 (шаг 72):
 *        - кольцо 1 (радиус 72): 8 ячеек;
 *        - кольцо 2 (радиус 144): 4 осевые ячейки;
 *      тип каждого острова выбирается случайно из 3 бандлов
 *      {village, modern, treehouse} (по 4 каждого, порядок перемешан),
 *      затем вставляется соответствующий blueprint.
 *
 * Запускается один раз автоматически после готовности BentoBox (если есть
 * свободная база) либо вручную командой /villagegen build. Факт постройки
 * фиксируется маркером built.marker, чтобы не дублировать генерацию.
 */
public class VillageGen extends JavaPlugin implements Listener {

    /** Доступные варианты (blueprint bundles) для 12 островов. */
    private static final String[] ISLAND_TYPES = {"village", "modern", "treehouse"};
    /** Бандл центрального спавна. */
    private static final String SPAWN_BUNDLE = "spawn";

    /** Шаг сетки B1: distance-between-islands = 36 => шаг центров = 2 * 36 = 72. */
    private static final int STEP = 72;
    /** Радиус острова (range) = половина шага. */
    private static final int RANGE = STEP / 2;          // 36
    /** Радиус защиты обычного острова. */
    private static final int PROTECTION = 24;
    /** Y центра обычного острова (island-height). */
    private static final int ISLAND_Y = 64;
    /** Y bedrock центрального спавна. */
    private static final double SPAWN_Y = 85.0;

    /**
     * Ячейки 12 островов вокруг спавна (в единицах сетки, умножаются на STEP).
     * Кольцо 1 (8 ячеек, радиус 72) + 4 осевые ячейки кольца 2 (радиус 144).
     */
    private static final int[][] CELLS = {
            {0, 1}, {1, 1}, {1, 0}, {1, -1}, {0, -1}, {-1, -1}, {-1, 0}, {-1, 1},
            {0, 2}, {2, 0}, {0, -2}, {-2, 0}
    };

    private final Random random = new Random();
    private final AtomicInteger pendingPastes = new AtomicInteger(0);
    private boolean building = false;
    private File marker;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        marker = new File(getDataFolder(), "built.marker");
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("VillageGen включён (auto-build=" + getConfig().getBoolean("auto-build", true) + ")");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBentoBoxReady(BentoBoxReadyEvent event) {
        if (!getConfig().getBoolean("auto-build", true)) {
            return;
        }
        if (marker.exists()) {
            getLogger().info("Маркер постройки найден — автогенерация пропущена.");
            return;
        }
        // Дать BentoBox/мирам полностью загрузиться.
        getServer().getScheduler().runTaskLater(this, this::build, 60L);
    }

    // ------------------------------------------------------------------ генерация

    public void build() {
        if (building) {
            getLogger().warning("Генерация уже выполняется.");
            return;
        }
        building = true;
        try {
            GameModeAddon addon = findAddon();
            if (addon == null) {
                getLogger().severe("GameModeAddon BSkyBlock не найден — генерация невозможна.");
                return;
            }
            World world = addon.getOverWorld();
            if (world == null) {
                getLogger().severe("Оверворлд BSkyBlock не найден — генерация невозможна.");
                return;
            }
            IslandsManager im = BentoBox.getInstance().getIslands();
            BlueprintsManager bpm = BentoBox.getInstance().getBlueprintsManager();

            Collection<Island> existing = im.getIslands(world);
            if (existing != null && !existing.isEmpty()) {
                getLogger().warning("В мире уже есть " + existing.size()
                        + " остров(ов) — генерация пропущена во избежание дублирования.");
                return;
            }

            List<Island> created = new ArrayList<>();

            // 1) Центральный спавн.
            Island spawn = im.createIsland(new Location(world, 0.0, SPAWN_Y, 0.0));
            if (spawn == null) {
                getLogger().severe("Не удалось создать остров-спавн.");
                return;
            }
            spawn.setSpawn(true);
            spawn.setReserved(true);
            spawn.setRange(RANGE);
            spawn.setProtectionRange(STEP);           // спавн получает удвоенную защиту (как /bsbadmin setspawn)
            spawn.updateMaxEverProtectionRange();
            spawn.setSpawnPoint(World.Environment.NORMAL,
                    new Location(world, 0.5, SPAWN_Y + 1.0, 18.0, -177.0f, 18.0f));
            im.save(spawn);
            created.add(spawn);
            getLogger().info("Спавн: центр " + fmt(spawn.getCenter())
                    + ", bedrock (0," + (int) SPAWN_Y + ",0), protectionRange=" + STEP);
            paste(addon, spawn, SPAWN_BUNDLE);

            // 2) 12 островов вокруг спавна со случайными типами.
            List<String> types = shuffledTypes();
            for (int i = 0; i < CELLS.length; i++) {
                int cx = CELLS[i][0] * STEP;
                int cz = CELLS[i][1] * STEP;
                Island island = im.createIsland(new Location(world, cx, ISLAND_Y, cz));
                if (island == null) {
                    getLogger().severe("Не удалось создать остров в (" + cx + "," + cz + ").");
                    continue;
                }
                island.setSpawn(false);
                island.setReserved(true);
                island.setRange(RANGE);
                island.setProtectionRange(PROTECTION);
                island.setSpawnPoint(World.Environment.NORMAL,
                        new Location(world, cx + 0.5, ISLAND_Y + 1.0, cz + 0.5));
                im.save(island);
                created.add(island);

                String type = types.get(i);
                getLogger().info("Остров " + (i + 1) + "/12 @ (" + cx + "," + cz + ") -> " + type);
                paste(addon, island, type);
            }

            getLogger().info("Инициировано создание " + created.size()
                    + " островов; идёт асинхронная вставка blueprint'ов...");
        } finally {
            building = false;
        }
    }

    /** bpm.paste(...) с учётом пакетного завершения (маркер ставится после всех вставок). */
    private void paste(GameModeAddon addon, Island island, String bundleId) {
        BlueprintsManager bpm = BentoBox.getInstance().getBlueprintsManager();
        Map<String, BlueprintBundle> bundles = bpm.getBlueprintBundles(addon);
        if (bundles == null || !bundles.containsKey(bundleId)) {
            getLogger().severe("Blueprint bundle '" + bundleId + "' не найден — вставка пропущена ("
                    + fmt(island.getCenter()) + ").");
            return;
        }
        pendingPastes.incrementAndGet();
        boolean started = bpm.paste(addon, island, bundleId, () -> onPasted(island, bundleId));
        if (!started) {
            getLogger().severe("Не удалось запустить вставку bundle '" + bundleId + "' в "
                    + fmt(island.getCenter()) + ".");
            finishOne();
        }
    }

    private void onPasted(Island island, String bundleId) {
        IslandsManager im = BentoBox.getInstance().getIslands();
        im.save(island);
        World w = island.getWorld();
        if (w != null) {
            w.save();
        }
        getLogger().info("Bundle '" + bundleId + "' вставлен: " + fmt(island.getCenter()));
        finishOne();
    }

    private void finishOne() {
        if (pendingPastes.decrementAndGet() <= 0) {
            writeMarker();
            getLogger().info("Готово: центральный спавн (0,0) и 12 островов построены. "
                    + "Проверьте /villagegen info.");
        }
    }

    private List<String> shuffledTypes() {
        List<String> list = new ArrayList<>();
        for (String t : ISLAND_TYPES) {
            for (int i = 0; i < 4; i++) {
                list.add(t);
            }
        }
        Collections.shuffle(list, random);
        return list;
    }

    private void writeMarker() {
        try {
            if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
                getLogger().warning("Не удалось создать папку данных VillageGen.");
            }
            Files.write(marker.toPath(),
                    ("built=" + System.currentTimeMillis() + System.lineSeparator()).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            getLogger().warning("Не удалось записать маркер: " + ex.getMessage());
        }
    }

    private GameModeAddon findAddon() {
        GameModeAddon first = null;
        for (GameModeAddon addon : BentoBox.getInstance().getAddonsManager().getGameModeAddons()) {
            if (first == null) {
                first = addon;
            }
            if (addon.getDescription() != null && "BSkyBlock".equalsIgnoreCase(addon.getDescription().getName())) {
                return addon;
            }
        }
        return first;
    }

    // ------------------------------------------------------------------ команда

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase();
        if (sub.equals("build")) {
            sender.sendMessage("[VillageGen] Запуск генерации (спавн + 12 островов)...");
            getServer().getScheduler().runTask(this, this::build);
            return true;
        }
        if (sub.equals("info")) {
            GameModeAddon addon = findAddon();
            if (addon == null || addon.getOverWorld() == null) {
                sender.sendMessage("[VillageGen] Мир BSkyBlock не найден.");
                return true;
            }
            Collection<Island> islands = BentoBox.getInstance().getIslands().getIslands(addon.getOverWorld());
            int n = 0;
            for (Island isl : islands) {
                if (isl != null && !isl.isDeleted()) {
                    n++;
                    sender.sendMessage("  " + (isl.isSpawn() ? "SPAWN" : "island") + " @ " + fmt(isl.getCenter())
                            + " range=" + isl.getRange() + " prot=" + isl.getProtectionRange());
                }
            }
            sender.sendMessage("[VillageGen] Всего островов: " + n);
            return true;
        }
        sender.sendMessage("[VillageGen] Использование: /" + label + " <build|info>");
        return true;
    }

    private static String fmt(Location loc) {
        if (loc == null) {
            return "null";
        }
        return (loc.getWorld() != null ? loc.getWorld().getName() : "?")
                + " " + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ();
    }
}
