package ru.applelauncher.islandquestholo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import eu.decentsoftware.holograms.api.DecentHolograms;
import eu.decentsoftware.holograms.api.DecentHologramsAPI;
import eu.decentsoftware.holograms.api.holograms.Hologram;
import eu.decentsoftware.holograms.api.holograms.HologramLine;
import eu.decentsoftware.holograms.api.holograms.HologramManager;
import eu.decentsoftware.holograms.api.holograms.HologramPage;

import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.api.events.BentoBoxReadyEvent;
import world.bentobox.bentobox.api.events.island.IslandEvent;
import world.bentobox.bentobox.database.objects.Island;
import world.bentobox.bentobox.managers.IslandsManager;

/**
 * IslandQuestHolograms — индивидуальная голограмма квестов на каждом острове игрока.
 *
 * Голограмма создаётся автоматически при создании острова и удаляется вместе с ним.
 * Содержимое (плейсхолдеры %bodayanhud_qslotN%/%bodayanhud_qrewN%/%bodayanhud_qhint%)
 * разбирается DecentHolograms персонально для каждого игрока, поэтому полностью
 * дублирует раздел квестов сайдбара.
 *
 * Позиция задаётся смещением от центра острова (конфиг offset-x/offset-z/base-y/
 * height-offset) и вынесена на периферию — вне основной зоны застройки. При размещении
 * выполняется проверка коллизий (блоки постройки, другие голограммы) с автоподбором
 * свободной точки по спирали. Спавн и служебные острова пропускаются: голограммы только
 * на островах игроков.
 */
public class IslandQuestHolograms extends JavaPlugin implements Listener {

    private static final String PREFIX = "§6[IQH]§7 ";
    private static final double EPS = 1.0e-6;

    /** Строка голограммы: содержимое + межстрочный отступ. */
    private static final class LineSpec {
        final String content;
        final double height;

        LineSpec(String content, double height) {
            this.content = content;
            this.height = height;
        }
    }

    // --- настройки (читаются из config.yml) ---
    private String nameFormat = "island_quests_%id%";
    private double offsetX = 3.741;
    private double offsetZ = -21.791;
    private double baseY = 87.0;
    private double heightOffset = 3.5;
    private int displayRange = 48;
    private int updateRange = 48;
    private int updateInterval = 20;
    private float facing = 0.0f;
    private boolean downOrigin = false;

    private double minCenterDistance = 18.0;
    private double searchStep = 1.0;
    private double maxSearchRadius = 8.0;
    private double hologramClearance = 2.5;
    private double cleanupRadius = 4.0;
    private boolean checkBlocks = true;

    private long startupDelayTicks = 200L;
    private long recheckDelayTicks = 80L;

    private final List<LineSpec> lines = new ArrayList<>();
    private double totalHeight = 0.0;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("IslandQuestHolograms включён: строк=" + lines.size()
                + ", offset=(" + offsetX + ", " + offsetZ + "), Y=" + (baseY + heightOffset)
                + ", min-center=" + minCenterDistance);
    }

    private void reloadSettings() {
        nameFormat = getConfig().getString("name-format", "island_quests_%id%");
        offsetX = getConfig().getDouble("offset-x", 3.741);
        offsetZ = getConfig().getDouble("offset-z", -21.791);
        baseY = getConfig().getDouble("base-y", 87.0);
        heightOffset = getConfig().getDouble("height-offset", 3.5);
        displayRange = Math.max(1, getConfig().getInt("display-range", 48));
        updateRange = Math.max(1, getConfig().getInt("update-range", 48));
        updateInterval = Math.max(1, getConfig().getInt("update-interval", 20));
        facing = (float) getConfig().getDouble("facing", 0.0);
        downOrigin = getConfig().getBoolean("down-origin", false);

        minCenterDistance = getConfig().getDouble("placement.min-center-distance", 18.0);
        searchStep = Math.max(0.25, getConfig().getDouble("placement.search-step", 1.0));
        maxSearchRadius = Math.max(0.0, getConfig().getDouble("placement.max-search-radius", 8.0));
        hologramClearance = Math.max(0.0, getConfig().getDouble("placement.hologram-clearance", 2.5));
        cleanupRadius = Math.max(0.0, getConfig().getDouble("placement.cleanup-radius", 4.0));
        checkBlocks = getConfig().getBoolean("placement.check-blocks", true);

        startupDelayTicks = Math.max(1L, getConfig().getLong("startup-delay-ticks", 200L));
        recheckDelayTicks = Math.max(0L, getConfig().getLong("recheck-delay-ticks", 80L));

        lines.clear();
        totalHeight = 0.0;
        List<Map<?, ?>> raw = getConfig().getMapList("lines");
        for (Map<?, ?> entry : raw) {
            Object c = entry.get("content");
            String content = c == null ? "" : String.valueOf(c);
            double height = 0.3;
            Object h = entry.get("height");
            if (h instanceof Number) {
                height = ((Number) h).doubleValue();
            }
            lines.add(new LineSpec(content, height));
            totalHeight += Math.max(0.0, height);
        }
    }

    // ------------------------------------------------------------------ события BentoBox

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBentoBoxReady(BentoBoxReadyEvent event) {
        getServer().getScheduler().runTaskLater(this, this::sweep, startupDelayTicks);
    }

    /** Создание острова — голограмма появляется синхронно с генерацией. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIslandCreated(IslandEvent.IslandCreatedEvent event) {
        final Island island = event.getIsland();
        if (!eligible(island)) {
            return;
        }
        ensureHologram(island);
        if (recheckDelayTicks > 0) {
            // Повторная проверка после завершения асинхронной вставки blueprint.
            getServer().getScheduler().runTaskLater(this, () -> ensureHologram(island), recheckDelayTicks);
        }
    }

    /** Удаление острова — голограмма удаляется вместе с ним. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onIslandDeleted(IslandEvent.IslandDeletedEvent event) {
        removeHologram(event.getIsland());
    }

    // ------------------------------------------------------------------ основная логика

    private boolean eligible(Island island) {
        return island != null
                && !island.isDeleted()
                && island.getWorld() != null
                && !island.isSpawn()
                && island.getOwner() != null;
    }

    private void sweep() {
        if (!DecentHologramsAPI.isRunning()) {
            getLogger().warning("DecentHolograms не запущен — синхронизация пропущена.");
            return;
        }
        IslandsManager im = BentoBox.getInstance().getIslands();
        if (im == null) {
            return;
        }
        int count = 0;
        for (Island island : im.getIslands()) {
            if (!eligible(island)) {
                continue;
            }
            ensureHologram(island);
            count++;
        }
        getLogger().info("Синхронизация голограмм квестов: островов игроков обработано " + count + ".");
    }

    private String hologramName(Island island) {
        return nameFormat.replace("%id%", island.getUniqueId());
    }

    private void ensureHologram(Island island) {
        if (!eligible(island) || !DecentHologramsAPI.isRunning()) {
            return;
        }
        DecentHolograms api = DecentHologramsAPI.get();
        if (api == null) {
            return;
        }
        HologramManager mgr = api.getHologramManager();
        String name = hologramName(island);

        Hologram existing = mgr.getHologram(name);
        if (existing != null) {
            Location target = resolveLocation(island, name);
            if (!sameBlock(existing.getLocation(), target)) {
                existing.setLocation(target);
            }
            applySettings(existing);
            applyLines(existing);
            existing.enable();
            existing.realignLines();
            existing.updateAll();
            existing.save();
            return;
        }

        Location base = baseLocation(island);
        cleanupNearby(mgr, name, base);
        Location target = resolveLocation(island, name);

        Hologram holo = new Hologram(name, target, true);
        applySettings(holo);
        applyLines(holo);
        holo.setEnabled(true);
        holo.setDefaultVisibleState(true);
        holo.setSaveToFile(true);
        mgr.registerHologram(holo);
        holo.save();
        holo.updateAll();
        getLogger().info("Создана голограмма квестов " + name + " @ " + fmt(target));
    }

    private void removeHologram(Island island) {
        if (island == null || !DecentHologramsAPI.isRunning()) {
            return;
        }
        DecentHolograms api = DecentHologramsAPI.get();
        if (api == null) {
            return;
        }
        Hologram holo = api.getHologramManager().getHologram(hologramName(island));
        if (holo != null) {
            getLogger().info("Удалена голограмма квестов " + holo.getName());
            holo.delete();
        }
    }

    private void applySettings(Hologram holo) {
        holo.setDisplayRange(displayRange);
        holo.setUpdateRange(updateRange);
        holo.setUpdateInterval(updateInterval);
        holo.setFacing(facing);
        holo.setDownOrigin(downOrigin);
    }

    private void applyLines(Hologram holo) {
        HologramPage page = holo.getPage(0);
        if (page == null) {
            page = holo.addPage();
        }
        while (page.size() > 0) {
            page.removeLine(0);
        }
        for (LineSpec spec : lines) {
            HologramLine line = new HologramLine(page, page.getNextLineLocation(), spec.content);
            line.setHeight(spec.height);
            page.addLine(line);
        }
        holo.realignLines();
    }

    // ------------------------------------------------------------------ позиция и коллизии

    /** Базовая позиция голограммы: центр острова + смещение из конфига. */
    private Location baseLocation(Island island) {
        Location center = island.getCenter();
        return new Location(island.getWorld(),
                center.getX() + offsetX,
                baseY + heightOffset,
                center.getZ() + offsetZ);
    }

    /**
     * Подбор свободной точки: спираль вокруг базовой позиции. Точка считается valid,
     * только если она на периферии (не ближе min-center-distance к центру острова) и не
     * конфликтует с блоками постройки и другими голограммами.
     */
    private Location resolveLocation(Island island, String ignoreName) {
        World world = island.getWorld();
        Location base = baseLocation(island);

        for (double r = 0.0; r <= maxSearchRadius + EPS; r += searchStep) {
            int n = (r < EPS) ? 1 : Math.max(1, (int) Math.round(2.0 * Math.PI * r / searchStep));
            for (int i = 0; i < n; i++) {
                double angle = (n == 1) ? 0.0 : 2.0 * Math.PI * i / n;
                double x = base.getX() + Math.cos(angle) * r;
                double z = base.getZ() + Math.sin(angle) * r;
                if (!isPeripheral(island, x, z)) {
                    continue;
                }
                if (!isSpotFree(world, x, base.getY(), z, ignoreName)) {
                    continue;
                }
                return new Location(world, x, base.getY(), z);
            }
        }
        getLogger().warning("Свободная позиция не найдена для острова " + island.getUniqueId()
                + " — используется базовая точка.");
        return base;
    }

    /** true, если точка вне основной зоны застройки (достаточно далеко от центра острова). */
    private boolean isPeripheral(Island island, double x, double z) {
        Location center = island.getCenter();
        double dx = x - center.getX();
        double dz = z - center.getZ();
        return Math.sqrt(dx * dx + dz * dz) >= minCenterDistance;
    }

    /** true, если в точке нет препятствий (блоков постройки) и рядом нет других голограмм. */
    private boolean isSpotFree(World world, double x, double y, double z, String ignoreName) {
        if (checkBlocks) {
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            int from = (int) Math.floor(y) - 1;
            int to = (int) Math.ceil(y + totalHeight) + 1;
            for (int by = from; by <= to; by++) {
                Block block = world.getBlockAt(bx, by, bz);
                if (block.getType().isSolid()) {
                    return false;
                }
            }
        }
        DecentHolograms api = DecentHologramsAPI.get();
        if (api == null) {
            return true;
        }
        for (Hologram holo : api.getHologramManager().getHolograms()) {
            if (holo == null || holo.getName().equals(ignoreName)) {
                continue;
            }
            Location l = holo.getLocation();
            if (l == null || l.getWorld() == null || !l.getWorld().equals(world)) {
                continue;
            }
            if (Math.abs(l.getY() - y) > 4.0) {
                continue;
            }
            double dx = l.getX() - x;
            double dz = l.getZ() - z;
            if (Math.sqrt(dx * dx + dz * dz) < hologramClearance) {
                return false;
            }
        }
        return true;
    }

    /**
     * Удаляет устаревшие (вручную поставленные) голограммы в радиусе cleanup-radius от
     * базовой точки острова, чтобы не было дубликатов. Каноническую голограмму не трогает.
     */
    private void cleanupNearby(HologramManager mgr, String keepName, Location base) {
        if (cleanupRadius <= 0.0) {
            return;
        }
        for (Hologram holo : new ArrayList<>(mgr.getHolograms())) {
            if (holo == null || holo.getName().equals(keepName)) {
                continue;
            }
            Location l = holo.getLocation();
            if (l == null || l.getWorld() == null || !l.getWorld().equals(base.getWorld())) {
                continue;
            }
            double dx = l.getX() - base.getX();
            double dz = l.getZ() - base.getZ();
            if (Math.sqrt(dx * dx + dz * dz) <= cleanupRadius) {
                getLogger().info("Заменяю устаревшую голограмму " + holo.getName() + " -> " + keepName);
                holo.delete();
            }
        }
    }

    private static boolean sameBlock(Location a, Location b) {
        if (a == null || b == null) {
            return false;
        }
        return a.getWorld() != null && a.getWorld().equals(b.getWorld())
                && a.getBlockX() == b.getBlockX()
                && a.getBlockY() == b.getBlockY()
                && a.getBlockZ() == b.getBlockZ();
    }

    private static String fmt(Location loc) {
        if (loc == null) {
            return "null";
        }
        return Math.round(loc.getX() * 1000.0) / 1000.0 + "," + Math.round(loc.getY() * 1000.0) / 1000.0
                + "," + Math.round(loc.getZ() * 1000.0) / 1000.0;
    }

    // ------------------------------------------------------------------ команда

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("islandquestholo.admin")) {
            sender.sendMessage(PREFIX + "§cНедостаточно прав.");
            return true;
        }
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("reload")) {
            reloadConfig();
            reloadSettings();
            sweep();
            sender.sendMessage(PREFIX + "Конфиг перезагружен, голограммы синхронизированы.");
            return true;
        }
        if (sub.equals("verify")) {
            sweep();
            sender.sendMessage(PREFIX + "Проверка и синхронизация выполнены.");
            return true;
        }
        if (sub.equals("status")) {
            status(sender);
            return true;
        }
        sender.sendMessage(PREFIX + "Использование: /" + label + " <status|verify|reload>");
        return true;
    }

    private void status(CommandSender sender) {
        if (!DecentHologramsAPI.isRunning()) {
            sender.sendMessage(PREFIX + "§cDecentHolograms не запущен.");
            return;
        }
        DecentHolograms api = DecentHologramsAPI.get();
        if (api == null) {
            sender.sendMessage(PREFIX + "§cDecentHolograms API недоступен.");
            return;
        }
        HologramManager mgr = api.getHologramManager();
        IslandsManager im = BentoBox.getInstance().getIslands();
        int owned = 0;
        int present = 0;
        if (im != null) {
            for (Island island : im.getIslands()) {
                if (!eligible(island)) {
                    continue;
                }
                owned++;
                String name = hologramName(island);
                boolean has = mgr.containsHologram(name);
                if (has) {
                    present++;
                }
                Location c = island.getCenter();
                sender.sendMessage(PREFIX + island.getUniqueId()
                        + " @" + Math.round(c.getX()) + "," + Math.round(c.getZ())
                        + " -> " + (has ? "§aOK" : "§cнет"));
            }
        }
        sender.sendMessage(PREFIX + "Островов игроков: " + owned + ", голограмм: " + present + ".");
    }
}
