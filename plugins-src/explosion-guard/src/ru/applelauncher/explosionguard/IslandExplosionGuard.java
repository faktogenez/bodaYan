package ru.applelauncher.explosionguard;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.plugin.java.JavaPlugin;

import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.database.objects.Island;
import world.bentobox.bentobox.managers.IslandsManager;

/**
 * IslandExplosionGuard — закрывает известную дыру BentoBox: взрыв крипера
 * разрушает блоки на защищённых территориях (спавн и острова игроков).
 *
 * Причина дефекта в самом BentoBox (CreeperListener): блоки защищаются только
 * если крипер таргетит игрока И взрыв произошёл НЕ на острове этого игрока.
 * Любой другой крипер (без таргета, на спавне, на чужом привате) спокойно
 * ломает блоки — защита территории не проверяется.
 *
 * Что делает плагин: перехватывает {@link EntityExplodeEvent} на приоритете
 * HIGHEST и удаляет из списка разрушаемых блоков только те, что находятся
 * внутри защищённой территории BentoBox ({@code getProtectedIslandAt}). Блоки
 * вне защиты разрушаются как обычно — ванильная механика взрыва сохраняется.
 *
 * Событие не отменяется: звук/частицы/урон по сущностям сохраняются, блокируется
 * исключительно разрушение блоков на защищённых участках.
 */
public class IslandExplosionGuard extends JavaPlugin implements Listener {

    private boolean blockCreeperBlockDamage = true;
    private boolean alsoBlockOtherEntityExplosions = false;
    private boolean logBlocked = true;

    private long blockedExplosions;
    private long blockedBlocks;
    private long allowedExplosions;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("IslandExplosionGuard включён (block-creeper-block-damage="
                + blockCreeperBlockDamage + ", also-block-other-entity-explosions="
                + alsoBlockOtherEntityExplosions + ")");
    }

    private void loadSettings() {
        reloadConfig();
        blockCreeperBlockDamage = getConfig().getBoolean("block-creeper-block-damage", true);
        alsoBlockOtherEntityExplosions = getConfig().getBoolean("also-block-other-entity-explosions", false);
        logBlocked = getConfig().getBoolean("log-blocked", true);
    }

    // ------------------------------------------------------------------ обработка взрывов

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        EntityType type = event.getEntityType();
        boolean creeper = type == EntityType.CREEPER;
        if (creeper) {
            if (!blockCreeperBlockDamage) {
                return;
            }
        } else if (!alsoBlockOtherEntityExplosions) {
            return;
        }

        List<Block> blocks = event.blockList();
        if (blocks.isEmpty()) {
            return;
        }

        int removed = 0;
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (isProtected(block.getLocation())) {
                it.remove();
                removed++;
            }
        }

        if (removed == 0) {
            allowedExplosions++;
            return;
        }

        blockedExplosions++;
        blockedBlocks += removed;
        if (logBlocked) {
            getLogger().info("Взрыв " + type + " @ " + fmt(event.getLocation())
                    + " — заблокировано разрушение " + removed + " блоков на защищённой территории.");
        }
    }

    /** Находится ли точка на защищённом участке BentoBox (спавн или остров игрока). */
    private boolean isProtected(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return false;
        }
        IslandsManager islands = BentoBox.getInstance().getIslands();
        Optional<Island> at = islands.getProtectedIslandAt(loc);
        return at.isPresent() && !at.get().isDeleted();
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
        String sub = args.length == 0 ? "status" : args[0].toLowerCase();
        if (sub.equals("reload")) {
            loadSettings();
            sender.sendMessage("[IslandExplosionGuard] Конфигурация перезагружена.");
            return true;
        }
        if (sub.equals("status") || sub.equals("check")) {
            sender.sendMessage("[IslandExplosionGuard] block-creeper-block-damage=" + blockCreeperBlockDamage
                    + ", also-block-other-entity-explosions=" + alsoBlockOtherEntityExplosions);
            sender.sendMessage("[IslandExplosionGuard] заблокировано взрывов=" + blockedExplosions
                    + ", блоков=" + blockedBlocks + ", без защиты=" + allowedExplosions);
            return true;
        }
        sender.sendMessage("[IslandExplosionGuard] Использование: /" + label + " <status|reload>");
        return true;
    }
}
