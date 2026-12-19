package ru.applelauncher.islandbounds;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.api.addons.GameModeAddon;
import world.bentobox.bentobox.api.events.BentoBoxReadyEvent;
import world.bentobox.bentobox.database.objects.Island;
import world.bentobox.bentobox.managers.IslandsManager;

/**
 * IslandBounds — проверка корректности границ острова игрока.
 *
 * Игрок: команда /isbounds (без параметров) показывает координаты углов,
 * сторону, площадь и высотные границы зоны защиты и подсвечивает периметр
 * частицами в течение нескольких секунд. Проверка чисто метаданных (BentoBox)
 * + одно чтение блока (bedrock-якорь), поэтому выполняется за считанные мс.
 *
 * Админ: /isbounds check [all|&lt;ник&gt;] — полная проверка (целостность,
 * пересечения, отступы), запись в plugins/IslandBounds/checks.log и уведомление
 * операторов. Дополнительно запускается один раз при старте сервера.
 */
public class IslandBounds extends JavaPlugin implements Listener {

    private Particle particle = Particle.REDSTONE;
    private int displaySeconds = 10;
    private int particleStep = 2;
    private int expectedProtection = 24;
    private int expectedSpawnProtection = 30;
    private int minCenterDistance = 72;
    private int expectedIslandY = 64;
    private boolean startupCheck = true;
    private long startupCheckDelay = 600L;

    /** Активные задачи отрисовки границ: игрок -> id задачи. */
    private final Map<UUID, Integer> activeTasks = new HashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("IslandBounds включён (protection=" + expectedProtection
                + ", min-distance=" + minCenterDistance + ", island-y=" + expectedIslandY + ")");
    }

    @Override
    public void onDisable() {
        for (Integer id : activeTasks.values()) {
            if (id != null) {
                getServer().getScheduler().cancelTask(id);
            }
        }
        activeTasks.clear();
    }

    private void reloadSettings() {
        displaySeconds = Math.max(1, getConfig().getInt("display-seconds", 10));
        particleStep = Math.max(1, getConfig().getInt("particle-step", 2));
        expectedProtection = getConfig().getInt("expected.protection-range", 24);
        expectedSpawnProtection = getConfig().getInt("expected.spawn-protection-range", 24);
        minCenterDistance = getConfig().getInt("expected.min-center-distance", 72);
        expectedIslandY = getConfig().getInt("expected.island-height", 64);
        startupCheck = getConfig().getBoolean("startup-check", true);
        startupCheckDelay = getConfig().getLong("startup-check-delay-ticks", 600L);
        String name = getConfig().getString("particle", "REDSTONE");
        try {
            particle = Particle.valueOf(name.toUpperCase());
        } catch (IllegalArgumentException ex) {
            getLogger().warning("Неизвестный тип частиц '" + name + "', используется REDSTONE.");
            particle = Particle.REDSTONE;
        }
    }

    // ------------------------------------------------------------------ панель старта

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        if (player.hasPlayedBefore()) {
            return;
        }
        getServer().getScheduler().runTaskLater(this, () -> sendStartPanel(player), 40L);
    }

    private void sendStartPanel(Player player) {
        if (!player.isOnline()) {
            return;
        }
        player.sendMessage("§6§l▬▬▬ SkyBlock: с чего начать ▬▬▬");
        player.sendMessage("§e/is §7— создать остров или вернуться домой");
        player.sendMessage("§e/zone §7— показать границы");
        player.sendMessage("§e/ishelp §7— остальные команды");
        player.sendMessage("§e/spawn §7— телепорт на центральный остров");
    }

    // ------------------------------------------------------------------ команда

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(java.util.Locale.ROOT);
        switch (name) {
            case "zone":
                return handleZone(sender);
            case "ishelp":
                return handleHelp(sender);
            case "trust":
                return delegate(sender, "team trust", args, "/trust <ник>");
            case "untrust":
                return delegate(sender, "team untrust", args, "/untrust <ник>");
            case "invite":
                return delegate(sender, "team invite", args, "/invite <ник>");
            case "accept":
                return delegate(sender, "team accept", args, null);
            case "lock":
                return delegate(sender, "lock", args, null);
            case "unlock":
                return delegate(sender, "unlock", args, null);
            default:
                break;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("check")) {
            if (!sender.hasPermission("islandbounds.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            adminCheck(sender, args.length > 1 ? args[1] : null);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("panel")) {
            if (!(sender instanceof Player)) {
                sender.sendMessage("Команда доступна только игрокам.");
                return true;
            }
            sendStartPanel((Player) sender);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("islandbounds.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            reloadSettings();
            sender.sendMessage("§6[IslandBounds] §7Конфиг перезагружен: spawn-protection-range="
                    + expectedSpawnProtection + ", protection-range=" + expectedProtection + ".");
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage("§7Использование: /" + label + " [check [all|<ник>] | reload | panel]");
            return true;
        }
        showBounds((Player) sender);
        return true;
    }

    // ------------------------------------------------------------------ команды-ярлыки

    /**
     * Делегирует команду-ярлык (например /trust) штатной команде BentoBox /is.
     * Так игрок получает привычный синтаксис, а вся логика и сообщения остаются
     * за BentoBox. Требуется имя игрока — параметр usage.
     */
    private boolean delegate(CommandSender sender, String sub, String[] args, String usage) {
        if (!(sender instanceof Player)) {
            sender.sendMessage("§7Команда доступна только игрокам.");
            return true;
        }
        if (!sender.hasPermission("islandbounds.use")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        if (usage != null && args.length == 0) {
            sender.sendMessage("§7Использование: §f" + usage);
            return true;
        }
        StringBuilder cmd = new StringBuilder("is ").append(sub);
        for (String arg : args) {
            cmd.append(' ').append(arg);
        }
        Bukkit.dispatchCommand(sender, cmd.toString());
        return true;
    }

    // ------------------------------------------------------------------ /zone

    private boolean handleZone(CommandSender sender) {
        if (!sender.hasPermission("islandbounds.use")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage("§7Команда доступна только игрокам.");
            return true;
        }
        showZone((Player) sender);
        return true;
    }

    /** Границы своей приватизированной территории: размер и права доступа. */
    private void showZone(Player player) {
        long start = System.nanoTime();
        GameModeAddon addon = addonFor(player.getWorld());
        if (addon == null) {
            player.sendMessage("§cВы не в мире островов.");
            return;
        }
        World islandWorld = addon.getOverWorld();
        Island island = ownIsland(islandWorld, player.getUniqueId());
        if (island == null) {
            player.sendMessage("§cУ вас пока нет острова. Создайте его командой §f/is§c.");
            return;
        }
        if (!islandWorld.equals(player.getWorld())) {
            player.sendMessage("§cГраницы видно только на самом острове. Вернитесь домой командой §f/is§c.");
            return;
        }
        if (!inside(player.getLocation(), island)) {
            player.sendMessage("§cКоманда §f/zone§c работает только внутри вашего привата.");
            return;
        }

        int sideX = island.getMaxProtectedX() - island.getMinProtectedX() + 1;
        int sideZ = island.getMaxProtectedZ() - island.getMinProtectedZ() + 1;
        long area = (long) sideX * sideZ;

        player.sendMessage("§6§l▬▬▬ Приват вашего острова ▬▬▬");
        player.sendMessage("§7Размер: §f" + sideX + "×" + sideZ + "§7 блоков (радиус §f"
                + island.getProtectionRange() + "§7 от центра), площадь §f" + area + "§7 блок².");
        player.sendMessage("§7Доступ: " + accessSummary(island));
        player.sendMessage("§c§lГраницы подсвечены красным§7 по периметру (" + displaySeconds + " сек).");
        drawBounds(player, island, player.getWorld());
    }

    /** Краткая сводка прав доступа: владелец, участники, доверенные, кооператоры. */
    private String accessSummary(Island island) {
        int subs = 0;
        int members = 0;
        int trusted = 0;
        int coop = 0;
        for (UUID id : island.getMemberSet()) {
            int rank = island.getRank(id);
            if (rank >= 1000) {
                continue; // владелец
            } else if (rank >= 900) {
                subs++;
            } else if (rank >= 500) {
                members++;
            } else if (rank >= 400) {
                trusted++;
            } else if (rank >= 200) {
                coop++;
            }
        }
        return "владелец §f" + playerName(island.getOwner())
                + "§7, участников §f" + (subs + members)
                + "§7, доверенных §f" + trusted
                + "§7, кооператоров §f" + coop + "§7.";
    }

    // ------------------------------------------------------------------ /ishelp

    private boolean handleHelp(CommandSender sender) {
        if (!sender.hasPermission("islandbounds.use")) {
            sender.sendMessage("§cНедостаточно прав.");
            return true;
        }
        sender.sendMessage("§6§l▬▬▬ Справка по островам ▬▬▬");
        sender.sendMessage("§e§lОсновное");
        sender.sendMessage("§f/is §7— создать остров или вернуться домой");
        sender.sendMessage("§f/zone §7— показать границы и права вашего острова");
        sender.sendMessage("§f/spawn §7— телепорт на центральный спавн");
        sender.sendMessage("§f/ishelp §7— эта справка");
        sender.sendMessage("§e§lУчастники острова");
        sender.sendMessage("§f/trust <ник> §7— добавить игрока в доверенные (совместная игра)");
        sender.sendMessage("§f/untrust <ник> §7— убрать игрока из доверенных");
        sender.sendMessage("§f/invite <ник> §7— пригласить игрока на остров");
        sender.sendMessage("§f/accept §7— принять входящее приглашение");
        sender.sendMessage("§e§lДоступ на остров");
        sender.sendMessage("§f/lock §7— закрыть остров для сторонних посетителей");
        sender.sendMessage("§f/unlock §7— открыть остров для сторонних посетителей");
        sender.sendMessage("§7Полный список: §f/is help§7. Открыть снова: §f/ishelp§7.");
        return true;
    }

    // ------------------------------------------------------------------ проверка игрока

    private void showBounds(Player player) {
        long start = System.nanoTime();
        World world = player.getWorld();
        Island island = findOwnIsland(player);
        if (island == null) {
            player.sendMessage("§cУ вас пока нет острова. Создайте его командой §f/island create§c.");
            return;
        }
        Report r = analyze(island, world);

        player.sendMessage("§6§l=== Границы вашего острова ===");
        player.sendMessage("§7Центр: §f" + r.cx + ", " + r.cy + ", " + r.cz + "§7 (мир §f" + world.getName() + "§7)");
        player.sendMessage("§7Разрешённая зона: §f" + r.sideX + "×" + r.sideZ + "§7 блоков (§f" + r.prot + "§7 бл. от центра), площадь §f" + r.area + "§7 блок²");
        player.sendMessage("§7Углы зоны: §f(" + r.minX + "; " + r.minZ + ")§7 — §f(" + r.maxX + "; " + r.maxZ + ")");
        player.sendMessage("§7Ближайший сосед: §f" + (r.nearestDist < Double.MAX_VALUE ? fmt1(r.nearestDist) + " бл." : "нет") + "§7 (минимум по проекту " + minCenterDistance + ")");
        player.sendMessage("§7Уровень острова: §f" + r.cy + "§7 | высота постройки: §f0…" + (world.getMaxHeight() - 1));
        if (r.problems.isEmpty()) {
            player.sendMessage("§aГраницы соответствуют проекту ✔");
        } else {
            player.sendMessage("§eГраницы отличаются от проекта — сообщите администратору ✘");
            player.sendMessage("§8  " + String.join("; ", r.problems));
        }
        player.sendMessage("§7Периметр подсвечен частицами (" + displaySeconds + " сек).");

        drawBounds(player, island, world);
        player.sendMessage("§8Проверка заняла " + ms(start) + " мс");
    }

    private Island findOwnIsland(Player player) {
        IslandsManager im = BentoBox.getInstance().getIslands();
        Island island = im.getIsland(player.getWorld(), player.getUniqueId());
        if (island != null && !island.isDeleted()) {
            return island;
        }
        return null;
    }

    private Report analyze(Island island, World world) {
        Report r = new Report();
        r.minX = island.getMinProtectedX();
        r.maxX = island.getMaxProtectedX();
        r.minZ = island.getMinProtectedZ();
        r.maxZ = island.getMaxProtectedZ();
        r.sideX = r.maxX - r.minX + 1;
        r.sideZ = r.maxZ - r.minZ + 1;
        r.area = (long) r.sideX * r.sideZ;
        r.prot = island.getProtectionRange();
        r.range = island.getRange();
        Location c = island.getCenter();
        r.cx = c.getBlockX();
        r.cy = c.getBlockY();
        r.cz = c.getBlockZ();
        r.bedrock = hasBedrockAnchor(world, r.cx, r.cy, r.cz);

        IslandsManager im = BentoBox.getInstance().getIslands();
        for (Island other : im.getIslands(world)) {
            if (other == null || other.isDeleted() || other.getUniqueId().equals(island.getUniqueId())) {
                continue;
            }
            // Спавн — центр сетки: его защита равна обычному острову, а первый кольцевой
            // остров стоит ближе, чем обычный сосед (0.5 по X/Z от центра), поэтому пары
            // с участием спавна исключаем и из проверки пересечений, и из проверки дистанции.
            if (island.isSpawn() || other.isSpawn()) {
                continue;
            }
            double dx = other.getCenter().getX() - c.getX();
            double dz = other.getCenter().getZ() - c.getZ();
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d < r.nearestDist) {
                r.nearestDist = d;
                r.nearestId = other.getUniqueId();
            }
            if (other.getMinProtectedX() <= r.maxX && other.getMaxProtectedX() >= r.minX
                    && other.getMinProtectedZ() <= r.maxZ && other.getMaxProtectedZ() >= r.minZ) {
                r.overlap = true;
                r.overlapWith = other.getUniqueId();
            }
        }

        int expProt = island.isSpawn() ? expectedSpawnProtection : expectedProtection;
        if (!r.bedrock) {
            r.problems.add("нет bedrock-якоря в центре (ошибка генерации)");
        }
        if (r.prot != expProt) {
            r.problems.add("protection-range=" + r.prot + " вместо " + expProt);
        }
        if (r.nearestDist < Double.MAX_VALUE && r.nearestDist < minCenterDistance) {
            r.problems.add("слишком близко к соседу (" + fmt1(r.nearestDist) + " < " + minCenterDistance + ")");
        }
        if (r.overlap) {
            r.problems.add("пересечение зон защиты с " + r.overlapWith);
        }
        if (!island.isSpawn() && r.cy != expectedIslandY) {
            r.problems.add("центр по Y=" + r.cy + " вместо " + expectedIslandY);
        }
        return r;
    }

    // ------------------------------------------------------------------ отрисовка границ

    private void drawBounds(Player player, Island island, World world) {
        Integer previous = activeTasks.remove(player.getUniqueId());
        if (previous != null) {
            getServer().getScheduler().cancelTask(previous);
        }
        final int minX = island.getMinProtectedX();
        final int maxX = island.getMaxProtectedX();
        final int minZ = island.getMinProtectedZ();
        final int maxZ = island.getMaxProtectedZ();
        final int totalTicks = displaySeconds * 20;
        final int[] elapsed = {0};

        int taskId = getServer().getScheduler().scheduleSyncRepeatingTask(this, () -> {
            if (!player.isOnline()) {
                Integer id = activeTasks.remove(player.getUniqueId());
                if (id != null) {
                    getServer().getScheduler().cancelTask(id);
                }
                return;
            }
            // Якорь «стены» — текущая высота игрока, а не island.getCenter(): остров
            // может быть построен намного выше отметки центра (в записи центр нередко
            // на Y=64, а площадка игрока — на Y≈87). Иначе частицы оказываются за
            // пределами 32 блоков и клиенту вообще не отправляются (границы «не видно»).
            drawSquare(player, world, minX, maxX, minZ, maxZ, player.getLocation().getBlockY());
            elapsed[0] += 5;
            if (elapsed[0] >= totalTicks) {
                Integer id = activeTasks.remove(player.getUniqueId());
                if (id != null) {
                    getServer().getScheduler().cancelTask(id);
                }
            }
        }, 0L, 5L);
        activeTasks.put(player.getUniqueId(), taskId);
    }

    /**
     * Рисует чёткую границу привата: сплошной красный «забор» из частиц по периметру.
     * В каждой точке периметра — вертикальный столбик частиц, поэтому граница видна
     * с любого расстояния и не сливается с меняющимся фоном (небо, дождь, закат).
     */
    private void drawSquare(Player player, World world, int minX, int maxX, int minZ, int maxZ, int baseY) {
        // Стена частиц на уровне игрока (3 блока вниз и вверх): видна и на земле,
        // и в воздухе, независимо от реальной высоты постройки острова.
        int bottom = baseY - 3;
        int top = baseY + 3;
        for (int x = minX; x <= maxX; x += particleStep) {
            column(player, world, x, minZ, bottom, top);
            column(player, world, x, maxZ, bottom, top);
        }
        for (int z = minZ; z <= maxZ; z += particleStep) {
            column(player, world, minX, z, bottom, top);
            column(player, world, maxX, z, bottom, top);
        }
        // Углы — выше остальных: читаются как «ключевые точки» границы.
        int[][] corners = {{minX, minZ}, {minX, maxZ}, {maxX, minZ}, {maxX, maxZ}};
        for (int[] c : corners) {
            column(player, world, c[0], c[1], bottom, top + 3);
        }
    }

    /** Вертикальный столбик красных частиц — «штрих» границы. */
    private void column(Player player, World world, int x, int z, int fromY, int toY) {
        for (int y = fromY; y <= toY; y++) {
            spawnMark(player, new Location(world, x + 0.5, y + 0.5, z + 0.5));
        }
    }

    /** Одна частица границы: красный REDSTONE (или тип из конфига, если он задан). */
    private void spawnMark(Player player, Location loc) {
        if (particle == Particle.REDSTONE) {
            player.spawnParticle(Particle.REDSTONE, loc, 1, 0, 0, 0, 0,
                    new Particle.DustOptions(Color.RED, 1.0f));
        } else {
            player.spawnParticle(particle, loc, 1);
        }
    }

    // ------------------------------------------------------------------ админ-проверка

    @EventHandler
    public void onBentoBoxReady(BentoBoxReadyEvent event) {
        if (!startupCheck) {
            return;
        }
        getServer().getScheduler().runTaskLater(this, () -> adminCheck(getServer().getConsoleSender(), "all"),
                startupCheckDelay);
    }

    private void adminCheck(CommandSender sender, String target) {
        long start = System.nanoTime();
        IslandsManager im = BentoBox.getInstance().getIslands();
        Collection<Island> islands;
        if (target == null || target.equalsIgnoreCase("all")) {
            islands = im.getIslands();
        } else {
            Player tp = Bukkit.getPlayerExact(target);
            if (tp == null) {
                sender.sendMessage("§cИгрок не найден: " + target);
                return;
            }
            Island isl = im.getIsland(tp.getWorld(), tp.getUniqueId());
            islands = isl == null ? Collections.emptyList() : Collections.singletonList(isl);
        }

        int ok = 0;
        int bad = 0;
        StringBuilder log = new StringBuilder();
        for (Island island : islands) {
            if (island == null || island.isDeleted() || island.getWorld() == null) {
                continue;
            }
            Report r = analyze(island, island.getWorld());
            if (r.problems.isEmpty()) {
                ok++;
            } else {
                bad++;
                String line = "ANOMALY " + island.getUniqueId() + " @ " + fmt(r) + " -> "
                        + String.join("; ", r.problems);
                getLogger().warning(line);
                log.append(line).append(System.lineSeparator());
            }
        }

        long elapsedMs = ms(start);
        String summary = "Проверка границ: островов=" + (ok + bad) + ", корректных=" + ok
                + ", аномалий=" + bad + " (" + elapsedMs + " мс)";
        getLogger().info(summary);
        if (elapsedMs > 100) {
            getLogger().warning("Проверка заняла " + elapsedMs + " мс — превышен лимит 100 мс.");
        }
        log.append(summary).append(System.lineSeparator());
        writeLog(log.toString());

        sender.sendMessage("§6[IslandBounds] §7" + summary);
        if (bad > 0) {
            sender.sendMessage("§eПодробности: plugins/IslandBounds/checks.log и консоль.");
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("islandbounds.admin") && !p.equals(sender)) {
                p.sendMessage("§6[IslandBounds] §7" + summary);
                if (bad > 0) {
                    p.sendMessage("§eНайдены аномалии границ: см. plugins/IslandBounds/checks.log");
                }
            }
        }
    }

    private void writeLog(String text) {
        try {
            if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
                return;
            }
            File file = new File(getDataFolder(), "checks.log");
            String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            String block = "[" + stamp + "]" + System.lineSeparator() + text;
            Files.write(file.toPath(), block.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            getLogger().warning("Не удалось записать checks.log: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ утилиты

    /** Режим игры (addon), которому принадлежит мир игрока (overworld/nether/end). */
    private static GameModeAddon addonFor(World world) {
        for (GameModeAddon addon : BentoBox.getInstance().getAddonsManager().getGameModeAddons()) {
            if (world.equals(addon.getOverWorld()) || world.equals(addon.getNetherWorld())
                    || world.equals(addon.getEndWorld())) {
                return addon;
            }
        }
        return null;
    }

    /** Свой (не удалённый) остров игрока в указанном мире. */
    private static Island ownIsland(World world, UUID uuid) {
        Island island = BentoBox.getInstance().getIslands().getIsland(world, uuid);
        return island != null && !island.isDeleted() ? island : null;
    }

    /** Находится ли точка внутри защитной зоны острова. */
    private static boolean inside(Location loc, Island island) {
        int x = loc.getBlockX();
        int z = loc.getBlockZ();
        return x >= island.getMinProtectedX() && x <= island.getMaxProtectedX()
                && z >= island.getMinProtectedZ() && z <= island.getMaxProtectedZ();
    }

    /** Имя игрока по UUID из кэша BentoBox без обращения к сети. */
    private static String playerName(UUID id) {
        if (id == null) {
            return "—";
        }
        Player online = Bukkit.getPlayer(id);
        if (online != null) {
            return online.getName();
        }
        String name = BentoBox.getInstance().getPlayers().getName(id);
        return name != null ? name : id.toString();
    }

    /**
     * Ищет bedrock-якорь в центральной колонке острова. Разные типы blueprint
     * кладут опорный блок на разной высоте относительно центра области, поэтому
     * колонка сканируется с запасом по Y.
     */
    private static boolean hasBedrockAnchor(World world, int x, int y, int z) {
        for (int dy = -6; dy <= 12; dy++) {
            int yy = y + dy;
            if (yy < 0 || yy >= world.getMaxHeight()) {
                continue;
            }
            if (world.getBlockAt(x, yy, z).getType() == Material.BEDROCK) {
                return true;
            }
        }
        return false;
    }

    private static long ms(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String fmt1(double value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private static String fmt(Report r) {
        return "(" + r.cx + "," + r.cy + "," + r.cz + ") prot=" + r.prot + " side=" + r.sideX + "x" + r.sideZ;
    }

    /** Результат анализа одного острова. */
    private static final class Report {
        int minX, maxX, minZ, maxZ, sideX, sideZ, prot, range, cx, cy, cz;
        long area;
        boolean bedrock;
        boolean overlap;
        String overlapWith = "-";
        double nearestDist = Double.MAX_VALUE;
        String nearestId = "-";
        final List<String> problems = new ArrayList<>();
    }
}
