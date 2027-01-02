package ru.skyblock.petguard;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * PetGuard — управление поведением и сохранностью питомцев мода AnimePets.
 *
 * Мод AnimePets создаёт всех питомцев как net.minecraft.entity.passive.TameableEntity,
 * поэтому в Bukkit они видны как org.bukkit.entity.Tameable. Это позволяет определять
 * владельца штатным API ((Tameable) entity).getOwner() без работы с NMS.
 *
 * Поведение питомца:
 *   1. Плавное следование за владельцем. Мод даёт питомцу обычный FollowOwnerGoal
 *      (старт на 10 блоках), из-за чего питомец «гуляет» далеко и потом резко
 *      возвращается. Плагин дополнительно подруливает питомца собственной навигацией:
 *      как только он отошёл дальше {@code follow-distance} (по умолчанию 4 блока),
 *      ему задаётся путь к владельцу — движение идёт штатной ходьбой, без скачков.
 *   2. Самостоятельный отход ограничен зоной 3–5 блоков (follow-distance).
 *   3. На расстоянии больше {@code teleport-distance} (по умолчанию 10 блоков) питомец
 *      мгновенно переносится к владельцу (смена мира, падение в пустоту — тоже перенос).
 *   4. Посадка питомца (sit-форма мода) — единственная оставленная «интерактивная»
 *      механика; посаженный питомец неподвижен и не тянется за игроком (sit-формы
 *      исключены из отслеживания).
 *   5. Покеболы и ловля/вызов питомца из предмета отключены: предметы-покеболы
 *      удаляются из инвентарей, взаимодействия с ними блокируются.
 *
 * Дополнительно закрываются сценарии потери питомцев:
 *   - перенос питомцев вместе с владельцем при телепортации / смене мира / респавне / входе;
 *   - восстановление питомцев из выгруженных чанков (реестр data.yml + принудительная загрузка);
 *   - периодическая защита от падения в пустоту;
 *   - полный иммунитет к урону (EntityDamageEvent + setInvulnerable + setPersistent).
 */
public final class PetGuard extends JavaPlugin implements Listener, CommandExecutor {

    // ------- настройки -------
    private boolean immunity = true;
    private double followDistance = 4.0D;
    private double teleportDistance = 10.0D;
    private double followSpeed = 1.0D;
    private long checkPeriodTicks = 10L;
    private double voidY = -64.0D;
    private long savePeriodTicks = 600L;
    private boolean recoverUnloaded = true;
    private boolean blockPokeballs = true;
    private long purgePeriodTicks = 100L;

    // ------- состояние -------
    /** UUID питомца -> UUID владельца. */
    private final Map<UUID, UUID> petOwner = new HashMap<>();
    /** UUID питомца -> последняя известная позиция. */
    private final Map<UUID, Location> petLoc = new HashMap<>();
    /** Кэш метода getHandle() по классу Bukkit-сущности. */
    private final Map<Class<?>, Method> handleCache = new HashMap<>();
    /** Кэш метода getNavigation() (MobEntity) по классу NMS-сущности. */
    private final Map<Class<?>, Method> navCache = new HashMap<>();
    /** Кэш метода навигации к точке (tryMoveToXYZ). */
    private final Method[] navXyzHolder = new Method[1];
    /** Кэш результата «это питомец AnimePets?» по классу NMS-сущности. */
    private final Map<Class<?>, Boolean> petClassCache = new HashMap<>();
    /** Счётчик подтверждений отсутствия питомца (для очистки «мёртвых» записей реестра). */
    private final Map<UUID, Integer> missCount = new HashMap<>();
    /** Сколько раз подряд нужно не найти питомца в загруженном чанке, чтобы убрать запись. */
    private static final int MISS_THRESHOLD = 3;

    /** Кэш «это sit-форма питомца?» по классу NMS-сущности. */
    private final Map<Class<?>, Boolean> sitClassCache = new HashMap<>();
    /** UUID sit-питомца -> UUID владельца (sit-формы не Tameable, владелец только здесь). */
    private final Map<UUID, UUID> sitOwner = new HashMap<>();
    /** UUID sit-питомца -> последняя известная позиция. */
    private final Map<UUID, Location> sitLoc = new HashMap<>();
    /** UUID sit-питомца -> регистровое имя «бегущего» типа (для возврата к следованию). */
    private final Map<UUID, String> sitRunType = new HashMap<>();
    /** Кэш метода getHandle() по классу Bukkit-мира (для NMS-спавна мод-сущностей). */
    private final Map<Class<?>, Method> worldHandleCache = new HashMap<>();

    /** Соответствие «бегущий тип» -> «sit-форма» (локальные имена animepets:<name>). */
    private static final Map<String, String> RUN_TO_SIT = new HashMap<>();
    /** Соответствие «sit-форма» -> «бегущий тип». */
    private static final Map<String, String> SIT_TO_RUN = new HashMap<>();

    static {
        link("pikachupetmob", "pikachu_pet_sit");
        link("eevee", "eevee_pet_sit");
        link("happy_pet", "happy_pet_sit");
        link("piplup_pet", "piplup_pet_sit");
    }

    private static void link(String run, String sit) {
        RUN_TO_SIT.put(run, sit);
        SIT_TO_RUN.put(sit, run);
    }

    /** Пакет org.bukkit.craftbukkit.<версия> — определяется при включении. */
    private String craftPackage = "org.bukkit.craftbukkit.v1_16_R3";

    private File dataFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        try {
            craftPackage = Bukkit.getServer().getClass().getPackage().getName();
        } catch (Throwable ignored) {
        }
        dataFile = new File(getDataFolder(), "data.yml");
        loadData();

        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("petguard") != null) {
            getCommand("petguard").setExecutor(this);
        }

        // Периодический контроль: следование, возврат отставших питомцев, защита от пустоты.
        new BukkitRunnable() {
            @Override
            public void run() {
                adoptTaggedPets();
            sweep();
            }
        }.runTaskTimer(this, checkPeriodTicks, checkPeriodTicks);

        // Автосохранение реестра питомцев.
        new BukkitRunnable() {
            @Override
            public void run() {
                saveData();
            }
        }.runTaskTimer(this, savePeriodTicks, savePeriodTicks);

        // Удаление предметов-покеболов из инвентарей (механика ловли отключена).
        if (blockPokeballs) {
            new BukkitRunnable() {
                @Override
                public void run() {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        purgePokeballs(p);
                    }
                }
            }.runTaskTimer(this, purgePeriodTicks, purgePeriodTicks);
        }

        getLogger().info("PetGuard включён: иммунитет=" + immunity
                + ", зона следования=" + followDistance
                + ", телепорт на=" + teleportDistance
                + ", покеболы отключены=" + blockPokeballs
                + ", void-y=" + voidY
                + ", период=" + checkPeriodTicks + " тиков.");
        logSitItem();
    }

    @Override
    public void onDisable() {
        getServer().getScheduler().cancelTasks(this);
        saveData();
        getLogger().info("PetGuard выключен, реестр сохранён (" + petOwner.size() + " питомцев).");
    }

    private void loadSettings() {
        reloadConfig();
        immunity = getConfig().getBoolean("immunity", true);
        followDistance = Math.max(1.0D, getConfig().getDouble("follow-distance", 4.0D));
        teleportDistance = Math.max(followDistance + 1.0D,
                getConfig().getDouble("teleport-distance", 10.0D));
        followSpeed = Math.max(0.3D, getConfig().getDouble("follow-speed", 1.0D));
        checkPeriodTicks = Math.max(1L, getConfig().getLong("check-period-ticks", 10L));
        voidY = getConfig().getDouble("void-y", -64.0D);
        savePeriodTicks = Math.max(20L, getConfig().getLong("save-period-ticks", 600L));
        recoverUnloaded = getConfig().getBoolean("recover-unloaded", true);
        blockPokeballs = getConfig().getBoolean("block-pokeballs", true);
        purgePeriodTicks = Math.max(20L, getConfig().getLong("purge-period-ticks", 100L));
    }

    // ======================= определение питомца и владельца =======================

    /**
     * Питомец ли это AnimePets.
     * Все мобы мода наследуют net.minecraft.entity.passive.TameableEntity,
     * значит в Bukkit проходят instanceof Tameable; принадлежность моду проверяем
     * по имени NMS-класса (пример: net.mcreator.animepets.entity.PikachupetmobEntity$CustomEntity).
     * Sit-формы (…PetSitEntity) игнорируем: это «посаженный» питомец, который должен
     * стоять на месте, и его нельзя тянуть за игроком.
     */
    private boolean isPet(Entity e) {
        if (!(e instanceof Tameable)) return false;
        Object nms = nmsHandle(e);
        if (nms == null) return false;
        return isPetNmsClass(nms.getClass());
    }

    private boolean isPetNmsClass(Class<?> nmsClass) {
        Boolean cached = petClassCache.get(nmsClass);
        if (cached != null) return cached;
        String cn = nmsClass.getName().toLowerCase(Locale.ROOT);
        boolean pet = cn.contains("animepets") && !cn.contains("petsit");
        petClassCache.put(nmsClass, pet);
        return pet;
    }

    /** NMS-сущность (getHandle) для Bukkit-сущности, с кэшем метода. */
    private Object nmsHandle(Entity e) {
        try {
            Class<?> craft = e.getClass();
            Method h = handleCache.get(craft);
            if (h == null) {
                h = craft.getMethod("getHandle");
                handleCache.put(craft, h);
            }
            return h.invoke(e);
        } catch (Throwable t) {
            return null;
        }
    }

    private UUID ownerOf(Entity e) {
        if (!(e instanceof Tameable)) return null;
        try {
            AnimalTamer tamer = ((Tameable) e).getOwner();
            return tamer == null ? null : tamer.getUniqueId();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * sit-форма питомца AnimePets (…PetSitEntity). Это CreatureEntity, а не Tameable:
     * владельца штатно получить нельзя, поэтому учёт ведётся в {@link #sitOwner}.
     */
    private boolean isSitPet(Entity e) {
        Object nms = nmsHandle(e);
        if (nms == null) return false;
        Class<?> c = nms.getClass();
        Boolean cached = sitClassCache.get(c);
        if (cached != null) return cached;
        String cn = c.getName().toLowerCase(Locale.ROOT);
        boolean sit = cn.contains("animepets") && cn.contains("petsit");
        sitClassCache.put(c, sit);
        return sit;
    }

    /** UUID владельца sit-формы (или null, если запись отсутствует). */
    private UUID sitOwnerOf(Entity e) {
        return sitOwner.get(e.getUniqueId());
    }

    // ======================= защита =======================

    /** Постоянность (без деспавна) + иммунитет к урону. */
    private void applyProtection(Entity pet) {
        try {
            pet.setPersistent(true);
        } catch (Throwable ignored) {
        }
        if (!immunity) return;
        try {
            if (!pet.isInvulnerable()) {
                pet.setInvulnerable(true);
            }
        } catch (Throwable ignored) {
        }
    }

    // ======================= перемещение и следование =======================

    /**
     * Обработать одного питомца: смена мира / падение в пустоту / слишком большое
     * расстояние — перенос к владельцу; умеренный отход (зона 3–5 … телепорт) —
     * плавное подруливание штатной навигацией питомца.
     */
    private void followOrRecall(Entity pet, Player owner) {
        if (pet == null || owner == null || !pet.isValid()) return;
        Location pl = owner.getLocation();
        Location el = pet.getLocation();
        World pw = pl.getWorld();
        World ew = el.getWorld();
        if (pw == null || ew == null) return;
        if (!ew.equals(pw) || el.getY() < voidY) {
            teleportToOwner(pet, owner);
            return;
        }
        double dx = el.getX() - pl.getX();
        double dy = el.getY() - pl.getY();
        double dz = el.getZ() - pl.getZ();
        double d2 = dx * dx + dy * dy + dz * dz;
        if (d2 > teleportDistance * teleportDistance) {
            teleportToOwner(pet, owner);
            return;
        }
        if (d2 > followDistance * followDistance) {
            steer(pet, pl);
        }
    }

    /**
     * Задать питомцу путь к точке средствами штатной навигации (PathNavigator#tryMoveToXYZ).
     * Движение выполняется собственным ИИ моба — плавно, без телепортов и скачков.
     * Имена NMS-методов — SRG (сервер Mohist/Forge 1.16.5).
     */
    private void steer(Entity pet, Location target) {
        Object nms = nmsHandle(pet);
        if (nms == null) return;
        Object nav;
        try {
            Class<?> c = nms.getClass();
            Method m = navCache.get(c);
            if (m == null) {
                m = c.getMethod("func_70661_as"); // MobEntity#getNavigation()
                navCache.put(c, m);
            }
            nav = m.invoke(nms);
        } catch (Throwable t) {
            return;
        }
        if (nav == null) return;
        try {
            Method m = navXyzHolder[0];
            if (m == null) {
                // PathNavigator#tryMoveToXYZ(double, double, double, double)
                m = nav.getClass().getMethod("func_75492_a",
                        double.class, double.class, double.class, double.class);
                navXyzHolder[0] = m;
            }
            m.invoke(nav, target.getX(), target.getY(), target.getZ(), followSpeed);
        } catch (Throwable ignored) {
        }
    }

    private void teleportToOwner(Entity pet, Player owner) {
        if (pet == null || owner == null || !pet.isValid()) return;
        Location dest;
        try {
            dest = owner.getLocation().clone();
            pet.teleport(dest);
        } catch (Throwable t) {
            return;
        }
        try {
            pet.setFallDistance(0.0F);
        } catch (Throwable ignored) {
        }
        applyProtection(pet);
        petOwner.put(pet.getUniqueId(), owner.getUniqueId());
        petLoc.put(pet.getUniqueId(), dest);
        missCount.remove(pet.getUniqueId());
    }

    /**
     * Привязка питомцев по тегу: сущность, заспавненная командой с тегом
     * pg_owner_<ник>, регистрируется за этим игроком (без яйца и без NMS).
     */
    private void adoptTaggedPets() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String tag = "pg_owner_" + p.getName();
            for (World w : Bukkit.getWorlds()) {
                for (Entity e : w.getEntities()) {
                    if (!e.getScoreboardTags().contains(tag)) continue;
                    if (petOwner.containsKey(e.getUniqueId())) continue;
                    petOwner.put(e.getUniqueId(), p.getUniqueId());
                    petLoc.put(e.getUniqueId(), e.getLocation());
                    getLogger().info("[PetGuard] питомец " + e.getType().getName()
                            + " привязан к " + p.getName() + " по тегу.");
                }
            }
        }
    }

    /** Питомцы владельца, загруженные в данный момент в его текущем мире. */
    private List<Entity> collectOwnedPets(Player p) {
        List<Entity> out = new ArrayList<>();
        World w = p.getWorld();
        if (w == null) return out;
        List<Entity> list;
        try {
            list = w.getEntities();
        } catch (Throwable t) {
            return out;
        }
        for (Entity e : list) {
            if (!isPet(e)) continue;
            UUID o = ownerOf(e);
            if (o != null && o.equals(p.getUniqueId())) out.add(e);
        }
        return out;
    }

    /**
     * Вернуть всех питомцев игрока.
     * caught — питомцы, найденные рядом до телепортации (необязательно).
     * Дополнительно используется реестр: питомцы в незагруженных чанках при необходимости
     * восстанавливаются принудительной загрузкой чанка.
     */
    private void recall(Player p, List<Entity> caught) {
        if (p == null || !p.isOnline()) return;
        Set<UUID> handled = new HashSet<>();

        if (caught != null) {
            for (Entity e : caught) {
                if (e == null || !e.isValid()) continue;
                teleportToOwner(e, p);
                handled.add(e.getUniqueId());
            }
        }

        List<UUID> owned = new ArrayList<>();
        for (Map.Entry<UUID, UUID> en : petOwner.entrySet()) {
            if (p.getUniqueId().equals(en.getValue())) owned.add(en.getKey());
        }
        for (UUID pid : owned) {
            if (handled.contains(pid)) continue;
            Entity e = Bukkit.getEntity(pid);
            if (e == null && recoverUnloaded) {
                Location loc = petLoc.get(pid);
                if (loc != null && loc.getWorld() != null) {
                    try {
                        loc.getWorld().loadChunk(loc.getBlockX() >> 4, loc.getBlockZ() >> 4, true);
                    } catch (Throwable ignored) {
                    }
                    e = Bukkit.getEntity(pid);
                }
            }
            if (e != null && e.isValid() && isPet(e)) {
                teleportToOwner(e, p);
                handled.add(pid);
            }
        }
    }

    // ======================= спавн и посадка питомца =======================

    /**
     * Создать питомца AnimePets заданного типа прямо в мире (минуя яйцо призыва).
     * Мод-сущности не входят в org.bukkit.entity.EntityType, поэтому спавн идёт через
     * NMS: тип берётся из Forge-реестра, сущность создаётся и добавляется в мир.
     * Возвращает Bukkit-сущность или null при неудаче.
     */
    private Entity spawnAnimePet(World world, Location loc, String localType) {
        try {
            Object nmsWorld = craftWorldHandle(world);
            if (nmsWorld == null) return null;
            Class<?> rlClass = Class.forName("net.minecraft.util.ResourceLocation");
            Object rl = rlClass.getConstructor(String.class, String.class)
                    .newInstance("animepets", localType);
            Class<?> forgeRegistries = Class.forName("net.minecraftforge.registries.ForgeRegistries");
            Object registry = forgeRegistries.getField("ENTITIES").get(null);
            Class<?> iface = Class.forName("net.minecraftforge.registries.IForgeRegistry");
            Method getValue = iface.getMethod("getValue", rlClass);
            Object entityType = getValue.invoke(registry, rl);
            if (entityType == null) {
                getLogger().warning("PetGuard: тип сущности animepets:" + localType + " не найден.");
                return null;
            }
            Method create = entityType.getClass().getMethod("func_200721_a",
                    Class.forName("net.minecraft.world.World"));
            Object nmsEntity = create.invoke(entityType, nmsWorld);
            if (nmsEntity == null) return null;
            Method setPos = nmsEntity.getClass().getMethod("func_70107_b",
                    double.class, double.class, double.class);
            setPos.invoke(nmsEntity, loc.getX(), loc.getY(), loc.getZ());
            if (!addEntityToWorld(nmsWorld, nmsEntity)) {
                getLogger().warning("PetGuard: не удалось добавить питомца animepets:"
                        + localType + " в мир.");
                return null;
            }
            Entity bukkit = bukkitOf(nmsEntity);
            if (bukkit == null) {
                try {
                    Method uuidMethod = nmsEntity.getClass().getMethod("func_110124_au");
                    Object id = uuidMethod.invoke(nmsEntity);
                    if (id instanceof UUID) bukkit = Bukkit.getEntity((UUID) id);
                } catch (Throwable ignored) {
                }
            }
            return bukkit;
        } catch (Throwable t) {
            getLogger().log(java.util.logging.Level.WARNING,
                    "PetGuard: не удалось создать питомца animepets:" + localType, t);
            return null;
        }
    }

    /** getHandle() для Bukkit-мира (CraftWorld#getHandle -> NMS World), с кэшем метода. */
    private Object craftWorldHandle(World w) {
        try {
            Class<?> c = w.getClass();
            Method m = worldHandleCache.get(c);
            if (m == null) {
                m = c.getMethod("getHandle");
                worldHandleCache.put(c, m);
            }
            return m.invoke(w);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Bukkit-обёртка NMS-сущности (getBukkitEntity), либо null. */
    private Entity bukkitOf(Object nmsEntity) {
        try {
            Method m = nmsEntity.getClass().getMethod("getBukkitEntity");
            Object be = m.invoke(nmsEntity);
            return be instanceof Entity ? (Entity) be : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Добавить NMS-сущность в мир. Пробуем известные SRG-имена метода addEntity
     * (func_217376_c — публичный, func_72838_d — приватный в ServerWorld).
     */
    private boolean addEntityToWorld(Object nmsWorld, Object nmsEntity) {
        Class<?> wc = nmsWorld.getClass();
        Class<?> ec = nmsEntity.getClass();
        // Чанк в точке появления должен быть загружен, иначе питомец не приживается в мире.
        try {
            Entity be0 = bukkitOf(nmsEntity);
            if (be0 != null) be0.getLocation().getChunk().load(true);
        } catch (Throwable ignoredChunk) {
        }
        getLogger().info("[dbg] addEntity: world=" + wc.getName()
                + " entity=" + ec.getName() + " interfaces="
                + java.util.Arrays.toString(wc.getInterfaces()));
        List<Method> cands = findAddCandidateMethods(wc);
        boolean anyAssignable = false;
        for (Method m : cands) {
            Class<?> pt = m.getParameterTypes()[0];
            boolean ok = pt.isAssignableFrom(ec);
            getLogger().info("[dbg] addEntity: cand " + m.getName()
                    + "(" + pt.getName() + ") @ " + m.getDeclaringClass().getName()
                    + " ret=" + m.getReturnType().getName() + " assignable=" + ok);
            if (!ok) continue;
            anyAssignable = true;
            try {
                try {
                    m.setAccessible(true);
                } catch (Throwable ignoredSa) {
                }
                Object r = m.invoke(nmsWorld, nmsEntity);
                if (r instanceof Boolean && !((Boolean) r).booleanValue()) {
                    // Метод отработал, но сообщил, что сущность не добавлена — пробуем следующий.
                    getLogger().info("[dbg] addEntity: " + m.getName() + " -> false, пробую дальше");
                    continue;
                }
                if (!isInWorld(nmsEntity)) {
                    getLogger().info("[dbg] addEntity: " + m.getName() + " вернул " + r
                            + ", но питомца нет в мире — пробую дальше");
                    continue;
                }
                getLogger().info("[dbg] addEntity: " + m.getName() + " OK (проверено в мире)");
                return true;
            } catch (Throwable t) {
                getLogger().log(java.util.logging.Level.WARNING,
                        "[dbg] addEntity: " + m.getName() + " error (world="
                                + wc.getName() + ")", t);
            }
        }
        if (!anyAssignable) {
            getLogger().warning("[dbg] addEntity: нет кандидатов с совместимым типом параметра");
        }
        dumpWorldMethods(wc);
        return false;
    }

    /** Проверка: сущность реально присутствует в загруженных сущностях своего мира. */
    private boolean isInWorld(Object nmsEntity) {
        Entity be = bukkitOf(nmsEntity);
        if (be == null) return false;
        try {
            UUID id = be.getUniqueId();
            for (Entity e : be.getWorld().getEntities()) {
                if (id.equals(e.getUniqueId())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Собрать методы-кандидаты добавления сущности: declared (класс+предки) и public (incl. интерфейсы). */
    private List<Method> findAddCandidateMethods(Class<?> wc) {
        List<Method> out = new ArrayList<Method>();
        Set<String> seen = new HashSet<String>();
        for (Class<?> k = wc; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (isAddCandidate(m) && seen.add(key(m))) out.add(m);
            }
        }
        for (Method m : wc.getMethods()) {
            if (isAddCandidate(m) && seen.add(key(m))) out.add(m);
        }
        java.util.Collections.sort(out, new java.util.Comparator<Method>() {
            @Override
            public int compare(Method a, Method b) {
                int ia = ADD_METHOD_ORDER.indexOf(a.getName());
                int ib = ADD_METHOD_ORDER.indexOf(b.getName());
                return Integer.compare(ia, ib);
            }
        });
        return out;
    }

    /** Ключ метода для дедупликации (имя + тип параметра). */
    private static String key(Method m) {
        return m.getName() + "#" + m.getParameterTypes()[0].getName();
    }

    /**
     * Известные имена метода добавления сущности в мир, в порядке предпочтения.
     * В рантайме Spigot-класс мира (net.minecraft.server.v1_16_R3.WorldServer)
     * держит ванильные методы под обфусцированными именами (func_217376_c -> c),
     * а добавленные Spigot/Forge методы — под «человеческими» (addAllEntities и т.п.).
     * Mohist ремапит вызовы Forge-мода (func_217376_c) в обфусцированное имя, поэтому
     * основной рабочий кандидат — c(Entity).
     */
    private static final List<String> ADD_METHOD_ORDER = java.util.Arrays.asList(
            "func_217376_c", "c", "addAllEntities", "func_72838_d", "addFreshEntity", "addEntitySerialized",
            "addEntity", "addEntityChunk", "addAllEntitiesSafely",
            "addEntity0", "entityJoinedWorld");

    private boolean isAddCandidate(Method m) {
        if (m.getParameterCount() != 1) return false;
        return ADD_METHOD_ORDER.contains(m.getName());
    }

    /** Диагностика: вывести все одноаргументные методы мира (последняя попытка понять имена). */
    private void dumpWorldMethods(Class<?> wc) {
        getLogger().warning("[dbg] addEntity: кандидаты не найдены; дамп одноаргументных методов:");
        for (Class<?> k = wc; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getParameterCount() == 1) {
                    getLogger().warning("[dbg]   " + k.getSimpleName() + "." + m.getName()
                            + "(" + m.getParameterTypes()[0].getSimpleName() + ")");
                }
            }
        }
        for (Method m : wc.getMethods()) {
            if (m.getParameterCount() == 1) {
                getLogger().warning("[dbg]   pub " + m.getDeclaringClass().getSimpleName()
                        + "." + m.getName() + "(" + m.getParameterTypes()[0].getSimpleName() + ")");
            }
        }
    }

    /** Локальное регистровое имя типа сущности (без неймспейса), например pikachupetmob. */
    private String registryLocalName(Entity e) {
        Object nms = nmsHandle(e);
        if (nms == null) return null;
        try {
            Method getType = nms.getClass().getMethod("func_200600_R");
            Object type = getType.invoke(nms);
            Method getReg = type.getClass().getMethod("getRegistryName");
            Object rl = getReg.invoke(type);
            if (rl == null) return null;
            String s = rl.toString().toLowerCase(Locale.ROOT);
            int i = s.indexOf(':');
            return i >= 0 ? s.substring(i + 1) : s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Приручить питомца к игроку (владелец + «сидит» по умолчанию — идёт за игроком). */
    private void tameTo(Entity pet, Player p) {
        if (!(pet instanceof Tameable)) return;
        try {
            ((Tameable) pet).setTamed(true);
        } catch (Throwable ignored) {
        }
        try {
            ((Tameable) pet).setOwner(p);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Выдать игроку приручённого питомца заданного типа (команда /petguard give).
     * Используется магазином: вместо яйца сразу появляется приручённый питомец.
     */
    private boolean givePet(Player p, String localType) {
        if (p == null || !p.isOnline()) return false;
        Location loc = p.getLocation();
        World w = loc.getWorld();
        if (w == null) return false;
        Entity pet = spawnAnimePet(w, loc, localType);
        if (pet == null) return false;
        tameTo(pet, p);
        applyProtection(pet);
        petOwner.put(pet.getUniqueId(), p.getUniqueId());
        petLoc.put(pet.getUniqueId(), pet.getLocation());
        return true;
    }

    /** Посадить питомца: подмена «бегущей» сущности на sit-форму мода (владелец переносится). */
    private void sitPet(Entity pet, Player p) {
        String runType = registryLocalName(pet);
        String sitType = runType == null ? null : RUN_TO_SIT.get(runType);
        if (sitType == null) {
            getLogger().warning("PetGuard: неизвестный тип питомца для посадки: "
                    + pet.getType() + " (" + runType + ").");
            return;
        }
        Location loc = pet.getLocation();
        World w = loc.getWorld();
        if (w == null) return;
        UUID pid = pet.getUniqueId();
        Entity sit = spawnAnimePet(w, loc, sitType);
        if (sit == null) return;
        try {
            pet.remove();
        } catch (Throwable ignored) {
        }
        petOwner.remove(pid);
        petLoc.remove(pid);
        missCount.remove(pid);
        applyProtection(sit);
        sitOwner.put(sit.getUniqueId(), p.getUniqueId());
        sitLoc.put(sit.getUniqueId(), sit.getLocation());
        sitRunType.put(sit.getUniqueId(), runType);
        p.sendMessage(ChatColor.GRAY + "[Питомец] Сидит на месте (ПКМ — снова следовать).");
    }

    /** Поднять питомца: подмена sit-формы обратно на «бегущую» сущность с приручением. */
    private void standPet(Entity sit, Player p) {
        UUID sid = sit.getUniqueId();
        String runType = sitRunType.get(sid);
        if (runType == null) {
            String sName = registryLocalName(sit);
            runType = sName == null ? null : SIT_TO_RUN.get(sName);
        }
        if (runType == null) return;
        Location loc = sit.getLocation();
        World w = loc.getWorld();
        if (w == null) return;
        Entity pet = spawnAnimePet(w, loc, runType);
        if (pet == null) return;
        try {
            sit.remove();
        } catch (Throwable ignored) {
        }
        sitOwner.remove(sid);
        sitLoc.remove(sid);
        sitRunType.remove(sid);
        tameTo(pet, p);
        applyProtection(pet);
        petOwner.put(pet.getUniqueId(), p.getUniqueId());
        petLoc.put(pet.getUniqueId(), pet.getLocation());
        p.sendMessage(ChatColor.GRAY + "[Питомец] Следует за вами.");
    }

    // ======================= периодический контроль =======================

    private void sweep() {
        for (World w : Bukkit.getWorlds()) {
            // Мир без игроков и без отслеживаемых питомцев можно пропустить.
            if (w.getPlayers().isEmpty() && !tracksPetsIn(w)) continue;
            List<Entity> list;
            try {
                list = w.getEntities();
            } catch (Throwable t) {
                continue;
            }
            for (Entity e : list) {
                if (!isPet(e)) continue;
                applyProtection(e);
                UUID owner = ownerOf(e);
                if (owner == null) continue;
                petOwner.put(e.getUniqueId(), owner);
                petLoc.put(e.getUniqueId(), e.getLocation());
                Player p = Bukkit.getPlayer(owner);
                if (p == null || !p.isOnline()) continue;
                followOrRecall(e, p);
            }
        }
        validateRegistry();
    }

    /**
     * Проверка реестра: если питомец числится в реестре, а его последний известный чанк
     * загружен и сущности в мире нет — запись «мёртвая» (питомец удалён без EntityDeathEvent,
     * например через NBT или при посадке). Такие записи убираем после MISS_THRESHOLD подтверждений.
     * Если чанк выгружен — питомец может просто ждать загрузки, запись сохраняем.
     */
    private void validateRegistry() {
        if (petOwner.isEmpty()) return;
        for (UUID pid : new ArrayList<>(petOwner.keySet())) {
            Entity e = Bukkit.getEntity(pid);
            if (e != null && e.isValid()) {
                if (!isPet(e)) {
                    // Сущность больше не отслеживаемый питомец (например, sit-форма) — запись убираем.
                    petOwner.remove(pid);
                    petLoc.remove(pid);
                    missCount.remove(pid);
                    getLogger().info("PetGuard: питомец " + pid
                            + " переведён в sit-форму — удалён из реестра.");
                    continue;
                }
                missCount.remove(pid);
                continue;
            }
            Location loc = petLoc.get(pid);
            World w = loc == null ? null : loc.getWorld();
            if (w == null) continue; // нет данных о мире — проверить нельзя
            int cx = loc.getBlockX() >> 4;
            int cz = loc.getBlockZ() >> 4;
            boolean loaded;
            try {
                loaded = w.isChunkLoaded(cx, cz);
            } catch (Throwable t) {
                continue;
            }
            if (!loaded) continue; // чанк выгружен — отсутствие сущности не означает пропажу
            int miss = missCount.merge(pid, 1, Integer::sum);
            if (miss >= MISS_THRESHOLD) {
                petOwner.remove(pid);
                petLoc.remove(pid);
                missCount.remove(pid);
                getLogger().info("PetGuard: питомец " + pid
                        + " отсутствует в загруженном чанке — удалён из реестра.");
            }
        }
    }

    private boolean tracksPetsIn(World w) {
        for (Location l : petLoc.values()) {
            if (l.getWorld() != null && l.getWorld().equals(w)) return true;
        }
        return false;
    }

    // ======================= покеболы =======================

    /**
     * Идентификатор предмета по реестровому имени (например animepets:pokeball_iten).
     * Для модовых предметов Mohist отдаёт их в Material, поэтому дополнительно
     * используется имя Material как запасной вариант.
     */
    private String itemId(ItemStack it) {
        if (it == null || it.getType() == Material.AIR) return "";
        try {
            Class<?> craftItemStack = Class.forName(craftPackage + ".inventory.CraftItemStack");
            Method asNms = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
            Object nms = asNms.invoke(null, it);
            if (nms != null) {
                Method getItem = nms.getClass().getMethod("func_77973_b"); // ItemStack#getItem()
                Object item = getItem.invoke(nms);
                if (item != null) {
                    Method reg = item.getClass().getMethod("getRegistryName");
                    Object rl = reg.invoke(item);
                    if (rl != null) return rl.toString().toLowerCase(Locale.ROOT);
                }
            }
        } catch (Throwable ignored) {
        }
        return String.valueOf(it.getType().name()).toLowerCase(Locale.ROOT);
    }

    /** Предмет относится к покеболам (пустой покебол) или к «пойманным» питомцам. */
    private boolean isPokeballItem(ItemStack it) {
        String id = itemId(it);
        if (id.isEmpty()) return false;
        return id.contains("pokeball") || id.contains("catched");
    }

    /** Убрать предметы-покеболы из инвентаря игрока (ловля/вызов отключены). */
    private boolean purgePokeballs(Player p) {
        if (p == null || !p.isOnline()) return false;
        PlayerInventory inv = p.getInventory();
        ItemStack[] contents;
        try {
            contents = inv.getContents();
        } catch (Throwable t) {
            return false;
        }
        boolean changed = false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack it = contents[i];
            if (it == null || it.getType() == Material.AIR) continue;
            if (!isPokeballItem(it)) continue;
            inv.setItem(i, null);
            changed = true;
            getLogger().info("PetGuard: у игрока " + p.getName()
                    + " изъят предмет-покебол (" + itemId(it) + ").");
        }
        if (changed) p.updateInventory();
        return changed;
    }

    /** Определить предмет посадки питомца (для справки; логируется при включении). */
    private void logSitItem() {
        try {
            Class<?> items = Class.forName("net.minecraft.item.Items");
            Object item = items.getField("field_151055_y").get(null);
            Method reg = item.getClass().getMethod("getRegistryName");
            Object rl = reg.invoke(item);
            getLogger().info("PetGuard: предмет посадки питомца (AnimePets) = " + rl);
        } catch (Throwable t) {
            getLogger().info("PetGuard: не удалось определить предмет посадки: " + t);
        }
    }

    // ======================= обработчики событий =======================

    /** Полный иммунитет: любой урон по питомцу отменяется. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDamage(EntityDamageEvent event) {
        if (!immunity) return;
        if (isPet(event.getEntity()) || isSitPet(event.getEntity())) {
            event.setCancelled(true);
            try {
                event.getEntity().setFireTicks(0);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Регистрация питомца при появлении. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent event) {
        Entity e = event.getEntity();
        if (!isPet(e)) return;
        applyProtection(e);
        UUID owner = ownerOf(e);
        if (owner != null) {
            petOwner.put(e.getUniqueId(), owner);
            petLoc.put(e.getUniqueId(), e.getLocation());
        }
    }

    /** Приручение: фиксируем владельца. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTame(EntityTameEvent event) {
        Entity e = event.getEntity();
        if (!isPet(e)) return;
        petOwner.put(e.getUniqueId(), event.getOwner().getUniqueId());
        petLoc.put(e.getUniqueId(), e.getLocation());
        applyProtection(e);
    }

    /** Питомец погиб (например, принудительно) — убираем из реестра. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent event) {
        Entity e = event.getEntity();
        if (!isPet(e)) return;
        UUID id = e.getUniqueId();
        petOwner.remove(id);
        petLoc.remove(id);
        missCount.remove(id);
        getLogger().warning("Питомец " + id + " погиб и удалён из реестра.");
    }

    /**
     * ПКМ по питомцу:
     *   1. предметом-покеболом — ловля отключена (предмет изымается);
     *   2. пустой рукой — переключение «следовать ↔ сидеть» (подмена на sit-форму мода);
     *   3. палкой — родная механика мода отключена, чтобы не ломать учёт владельца.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Entity target = event.getRightClicked();
        if (target == null) return;
        Player p = event.getPlayer();
        ItemStack it = event.getHand() == EquipmentSlot.OFF_HAND
                ? p.getInventory().getItemInOffHand()
                : p.getInventory().getItemInMainHand();

        // 1) Ловля питомца покеболом отключена.
        if (blockPokeballs && isPet(target) && isPokeballItem(it)) {
            event.setCancelled(true);
            purgePokeballs(p);
            return;
        }

        // Управление посадкой обрабатываем только основной рукой (событие приходит на каждую руку).
        if (event.getHand() != EquipmentSlot.HAND) return;

        // 2) Посаженный питомец: ПКМ пустой рукой — снова «следовать».
        if (isSitPet(target)) {
            UUID owner = sitOwnerOf(target);
            if (owner == null || !owner.equals(p.getUniqueId())) return;
            event.setCancelled(true);
            if (isEmptyHand(it)) {
                standPet(target, p);
            }
            return;
        }

        // 3) Идущий питомец: ПКМ пустой рукой — «сидеть».
        if (!isPet(target)) return;
        UUID owner = ownerOf(target);
        if (owner == null) owner = petOwner.get(target.getUniqueId());
        if (owner == null || !owner.equals(p.getUniqueId())) return;
        if (isEmptyHand(it)) {
            event.setCancelled(true);
            sitPet(target, p);
        } else if (isStickItem(it)) {
            // Родная посадка палкой отключена, чтобы питомец всегда оставался в учёте PetGuard.
            event.setCancelled(true);
        }
    }

    /** Пустая рука (воздух). */
    private boolean isEmptyHand(ItemStack it) {
        return it == null || it.getType() == Material.AIR;
    }

    /** Палка — родной предмет посадки AnimePets. */
    private boolean isStickItem(ItemStack it) {
        String id = itemId(it);
        return id.equals("minecraft:stick") || id.equals("stick");
    }

    /** ПКМ в воздухе/по блоку предметом-покеболом: блокируем вызов питомца из предмета. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        if (!blockPokeballs) return;
        ItemStack it = event.getItem();
        if (it == null || it.getType() == Material.AIR) return;
        if (!isPokeballItem(it)) return;
        event.setCancelled(true);
        purgePokeballs(event.getPlayer());
    }

    /** Телепорт игрока: питомцы, найденные рядом до перемещения, летят вместе с ним. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        final Player p = event.getPlayer();
        final List<Entity> caught = collectOwnedPets(p);
        Bukkit.getScheduler().runTask(this, new Runnable() {
            @Override
            public void run() {
                recall(p, caught);
            }
        });
    }

    /** Смена мира: возврат по реестру (старый мир уже недоступен из события). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        final Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(this, new Runnable() {
            @Override
            public void run() {
                recall(p, null);
            }
        });
    }

    /** Респавн: возврат питомцев к точке возрождения. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        final Player p = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(this, new Runnable() {
            @Override
            public void run() {
                recall(p, null);
            }
        }, 5L);
    }

    /** Вход игрока: восстановление питомцев (в том числе из незагруженных чанков). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        final Player p = event.getPlayer();
        if (blockPokeballs) {
            Bukkit.getScheduler().runTaskLater(this, new Runnable() {
                @Override
                public void run() {
                    purgePokeballs(p);
                }
            }, 40L);
        }
        Bukkit.getScheduler().runTaskLater(this, new Runnable() {
            @Override
            public void run() {
                recall(p, collectOwnedPets(p));
            }
        }, 20L);
    }

    /** Загрузка чанка: если тут оказался питомец с онлайн-владельцем — сразу возвращаем. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        Entity[] entities;
        try {
            entities = event.getChunk().getEntities();
        } catch (Throwable t) {
            return;
        }
        for (Entity e : entities) {
            if (!isPet(e)) continue;
            applyProtection(e);
            UUID owner = ownerOf(e);
            if (owner == null) continue;
            petOwner.put(e.getUniqueId(), owner);
            petLoc.put(e.getUniqueId(), e.getLocation());
            final Entity pet = e;
            final Player p = Bukkit.getPlayer(owner);
            if (p == null || !p.isOnline()) continue;
            Bukkit.getScheduler().runTask(this, new Runnable() {
                @Override
                public void run() {
                    if (pet.isValid() && p.isOnline()) {
                        followOrRecall(pet, p);
                    }
                }
            });
        }
    }

    // ======================= реестр (data.yml) =======================

    private void loadData() {
        petOwner.clear();
        petLoc.clear();
        sitOwner.clear();
        sitLoc.clear();
        sitRunType.clear();
        if (!getDataFolder().exists()) {
            getDataFolder().mkdirs();
        }
        if (dataFile == null || !dataFile.exists()) return;
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
            ConfigurationSection sec = y.getConfigurationSection("pets");
            if (sec != null) {
                for (String key : sec.getKeys(false)) {
                    try {
                        UUID petId = UUID.fromString(key);
                        UUID ownerId = UUID.fromString(String.valueOf(sec.get(key + ".owner")));
                        petOwner.put(petId, ownerId);
                        String worldName = sec.getString(key + ".world");
                        World w = worldName == null ? null : Bukkit.getWorld(worldName);
                        if (w != null) {
                            petLoc.put(petId, new Location(w,
                                    sec.getDouble(key + ".x"),
                                    sec.getDouble(key + ".y"),
                                    sec.getDouble(key + ".z")));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            ConfigurationSection sits = y.getConfigurationSection("sits");
            if (sits != null) {
                for (String key : sits.getKeys(false)) {
                    try {
                        UUID sitId = UUID.fromString(key);
                        UUID ownerId = UUID.fromString(String.valueOf(sits.get(key + ".owner")));
                        sitOwner.put(sitId, ownerId);
                        String run = sits.getString(key + ".run");
                        if (run != null) sitRunType.put(sitId, run);
                        String worldName = sits.getString(key + ".world");
                        World w = worldName == null ? null : Bukkit.getWorld(worldName);
                        if (w != null) {
                            sitLoc.put(sitId, new Location(w,
                                    sits.getDouble(key + ".x"),
                                    sits.getDouble(key + ".y"),
                                    sits.getDouble(key + ".z")));
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            getLogger().info("PetGuard: загружен реестр питомцев (" + petOwner.size()
                    + " идущих, " + sitOwner.size() + " сидящих).");
        } catch (Throwable t) {
            getLogger().warning("PetGuard: не удалось прочитать data.yml: " + t.getMessage());
        }
    }

    private void saveData() {
        if (dataFile == null) return;
        try {
            if (!getDataFolder().exists()) {
                getDataFolder().mkdirs();
            }
            YamlConfiguration y = new YamlConfiguration();
            for (Map.Entry<UUID, UUID> en : petOwner.entrySet()) {
                String base = "pets." + en.getKey();
                y.set(base + ".owner", en.getValue().toString());
                Location l = petLoc.get(en.getKey());
                if (l != null && l.getWorld() != null) {
                    y.set(base + ".world", l.getWorld().getName());
                    y.set(base + ".x", l.getX());
                    y.set(base + ".y", l.getY());
                    y.set(base + ".z", l.getZ());
                }
            }
            for (Map.Entry<UUID, UUID> en : sitOwner.entrySet()) {
                String base = "sits." + en.getKey();
                y.set(base + ".owner", en.getValue().toString());
                String run = sitRunType.get(en.getKey());
                if (run != null) y.set(base + ".run", run);
                Location l = sitLoc.get(en.getKey());
                if (l != null && l.getWorld() != null) {
                    y.set(base + ".world", l.getWorld().getName());
                    y.set(base + ".x", l.getX());
                    y.set(base + ".y", l.getY());
                    y.set(base + ".z", l.getZ());
                }
            }
            y.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("PetGuard: не удалось сохранить data.yml: " + ex.getMessage());
        } catch (Throwable t) {
            getLogger().warning("PetGuard: ошибка сохранения реестра: " + t.getMessage());
        }
    }

    // ======================= команда =======================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("petguard")) return false;
        if (!sender.hasPermission("petguard.admin")) {
            sender.sendMessage(ChatColor.RED + "[PetGuard] Нет прав.");
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(ChatColor.YELLOW + "/petguard <give|status|recall|save|purge|reload>");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("give")) {
            if (args.length < 3) {
                sender.sendMessage(ChatColor.YELLOW + "/petguard give <игрок> <тип>");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null || !target.isOnline()) {
                sender.sendMessage(ChatColor.RED + "[PetGuard] Игрок не найден: " + args[1]);
                return false;
            }
            String type = args[2].toLowerCase(Locale.ROOT);
            if (givePet(target, type)) {
                sender.sendMessage(ChatColor.GREEN + "[PetGuard] Питомец " + type
                        + " выдан игроку " + target.getName() + ".");
                return true;
            }
            sender.sendMessage(ChatColor.RED + "[PetGuard] Не удалось выдать питомца " + type + ".");
            return false;
        }
        if (sub.equals("status")) {
            sender.sendMessage(ChatColor.GOLD + "[PetGuard] отслеживается питомцев: " + petOwner.size());
            sender.sendMessage(ChatColor.GOLD + "[PetGuard] иммунитет=" + immunity
                    + ", зона следования=" + followDistance
                    + ", телепорт=" + teleportDistance
                    + ", покеболы отключены=" + blockPokeballs
                    + ", void-y=" + voidY
                    + ", период=" + checkPeriodTicks + " тиков"
                    + ", recover-unloaded=" + recoverUnloaded);
            return true;
        }
        if (sub.equals("recall")) {
            if (!(sender instanceof Player)) {
                sender.sendMessage("[PetGuard] Команда доступна только игроку.");
                return true;
            }
            Player p = (Player) sender;
            recall(p, collectOwnedPets(p));
            sender.sendMessage(ChatColor.GREEN + "[PetGuard] Питомцы возвращены к вам.");
            return true;
        }
        if (sub.equals("save")) {
            saveData();
            sender.sendMessage(ChatColor.GREEN + "[PetGuard] Реестр сохранён (" + petOwner.size() + ").");
            return true;
        }
        if (sub.equals("purge")) {
            int n = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (purgePokeballs(p)) n++;
            }
            sender.sendMessage(ChatColor.GREEN + "[PetGuard] Покеболы изъяты у " + n + " игрок(ов).");
            return true;
        }
        if (sub.equals("reload")) {
            loadSettings();
            sender.sendMessage(ChatColor.GREEN + "[PetGuard] Настройки перезагружены.");
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "/petguard <give|status|recall|save|purge|reload>");
        return true;
    }
}
