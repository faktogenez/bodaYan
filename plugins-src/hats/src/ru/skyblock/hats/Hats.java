package ru.skyblock.hats;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hats — серверный гардероб косметических 3D-шляп.
 *
 * Шляпа — это {@link Material#PAPER} с CustomModelData (7101..7104), надетый в слот
 * шлема. Ресурспак (папка customnpcs, монтируется CustomNPCs как ресурспак)
 * переопределяет assets/minecraft/models/item/paper.json и подставляет модель
 * hats:hat/&lt;id&gt;. Клиентские моды не нужны — шляпы видно всем.
 *
 * Только визуал: плагин не выдаёт статов, не спавнит сущностей, не трогает бой.
 */
public final class Hats extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String GUI_TITLE = "\u00A78\u00A7lГардероб шляп";
    private static final int CMD_BASE = 7100; // crown=7101 .. halo=7104
    private static final String DATA_FILE = "data.yml";

    /** Описание одной шляпы: игровой id, CustomModelData, отображаемое имя, лор. */
    private static final class Hat {
        final String id;
        final int cmd;
        final String name;
        final List<String> lore;

        Hat(String id, int cmd, String name, String... lore) {
            this.id = id;
            this.cmd = cmd;
            this.name = name;
            this.lore = Arrays.asList(lore);
        }
    }

    private static final List<Hat> HATS = Arrays.asList(
        new Hat("crown", CMD_BASE + 1, "\u00A7e\u00A7lЗолотая корона",
            "\u00A77Символ власти и достатка.", "\u00A78Косметика — только визуал."),
        new Hat("top_hat", CMD_BASE + 2, "\u00A78\u00A7lЦилиндр",
            "\u00A77Классика джентльмена.", "\u00A78Косметика — только визуал."),
        new Hat("pirate_hat", CMD_BASE + 3, "\u00A74\u00A7lПиратская шляпа",
            "\u00A77Йо-хо-хо и бутылка рома!", "\u00A78Косметика — только визуал."),
        new Hat("halo", CMD_BASE + 4, "\u00A7e\u00A7lНимб",
            "\u00A77Святость и сияние.", "\u00A78Косметика — только визуал.")
    );

    private final Map<UUID, String> equipped = new HashMap<UUID, String>();
    private NamespacedKey hatKey;
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        this.hatKey = new NamespacedKey(this, "hat");
        loadData();
        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("hats") != null) {
            getCommand("hats").setExecutor(this);
            getCommand("hats").setTabCompleter(this);
        }
        getLogger().info("Hats включён: " + HATS.size() + " шляпы, надето у " + equipped.size() + " игроков.");
    }

    @Override
    public void onDisable() {
        saveData();
    }

    // --- предметы и определение шляпы ---------------------------------------

    private ItemStack hatItem(Hat hat) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(hat.name);
            meta.setLore(hat.lore);
            meta.setCustomModelData(Integer.valueOf(hat.cmd));
            meta.getPersistentDataContainer().set(hatKey, PersistentDataType.STRING, hat.id);
            it.setItemMeta(meta);
        }
        return it;
    }

    /** Возвращает шляпу, если предмет является нашим косметическим папером. */
    private Hat hatOf(ItemStack it) {
        if (it == null || it.getType() != Material.PAPER) {
            return null;
        }
        ItemMeta meta = it.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) {
            return null;
        }
        int cmd = meta.getCustomModelData();
        for (Hat h : HATS) {
            if (h.cmd == cmd) {
                return h;
            }
        }
        return null;
    }

    private Hat byId(String id) {
        if (id == null) {
            return null;
        }
        for (Hat h : HATS) {
            if (h.id.equalsIgnoreCase(id)) {
                return h;
            }
        }
        return null;
    }

    // --- надевание / снятие --------------------------------------------------

    private void equip(Player p, Hat hat) {
        ItemStack current = p.getInventory().getHelmet();
        if (current != null && current.getType() != Material.AIR && hatOf(current) == null) {
            // Освобождаем слот шлема: реальный шлем возвращаем в инвентарь (или под ноги).
            p.getInventory().setHelmet(null);
            Map<Integer, ItemStack> left = p.getInventory().addItem(current);
            for (ItemStack drop : left.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), drop);
            }
        }
        p.getInventory().setHelmet(hatItem(hat));
        equipped.put(p.getUniqueId(), hat.id);
        saveData();
    }

    private void unequip(Player p) {
        ItemStack current = p.getInventory().getHelmet();
        if (hatOf(current) != null) {
            p.getInventory().setHelmet(null);
        }
        equipped.remove(p.getUniqueId());
        saveData();
    }

    private void reapply(Player p) {
        final String id = equipped.get(p.getUniqueId());
        if (id == null) {
            return;
        }
        final Hat hat = byId(id);
        if (hat == null) {
            return;
        }
        Bukkit.getScheduler().runTask(this, new Runnable() {
            @Override
            public void run() {
                if (!p.isOnline()) {
                    return;
                }
                if (hatOf(p.getInventory().getHelmet()) == null) {
                    p.getInventory().setHelmet(hatItem(hat));
                }
            }
        });
    }

    // --- гардероб (GUI) ------------------------------------------------------

    private void openWardrobe(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, GUI_TITLE);
        int[] slots = {10, 12, 14, 16};
        for (int i = 0; i < HATS.size() && i < slots.length; i++) {
            inv.setItem(slots[i], hatItem(HATS.get(i)));
        }
        ItemStack remove = new ItemStack(Material.BARRIER);
        ItemMeta rm = remove.getItemMeta();
        if (rm != null) {
            rm.setDisplayName("\u00A7c\u00A7lСнять шляпу");
            rm.setLore(Collections.singletonList("\u00A77Убрать текущий головной убор."));
            remove.setItemMeta(rm);
        }
        inv.setItem(22, remove);
        p.openInventory(inv);
    }

    @EventHandler
    public void onWardrobeClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player)) {
            return;
        }
        if (!GUI_TITLE.equals(e.getView().getTitle())) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() == null || e.getClickedInventory().equals(e.getWhoClicked().getInventory())) {
            return;
        }
        Player p = (Player) e.getWhoClicked();
        ItemStack it = e.getCurrentItem();
        if (it == null) {
            return;
        }
        if (it.getType() == Material.BARRIER) {
            unequip(p);
            p.sendMessage("\u00A77Шляпа снята.");
        } else {
            Hat hat = hatOf(it);
            if (hat != null) {
                equip(p, hat);
                p.sendMessage("\u00A77Надето: " + hat.name);
            }
        }
        p.closeInventory();
    }

    // --- защита надетой шляпы -----------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent e) {
        if (GUI_TITLE.equals(e.getView().getTitle())) {
            return; // обрабатывается выше
        }
        if (hatOf(e.getCurrentItem()) != null) {
            e.setCancelled(true);
            return;
        }
        if (e.getSlot() == 5 && hatOf(e.getWhoClicked().getInventory().getHelmet()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent e) {
        if (hatOf(e.getOldCursor()) != null) {
            e.setCancelled(true);
            return;
        }
        if (e.getRawSlots().contains(Integer.valueOf(5))
                && hatOf(e.getWhoClicked().getInventory().getHelmet()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (hatOf(e.getItemDrop().getItemStack()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        reapply(e.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        reapply(e.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(it -> hatOf(it) != null);
    }

    // --- команды -------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player)) {
                sender.sendMessage("\u00A7cТолько для игроков.");
                return true;
            }
            openWardrobe((Player) sender);
            return true;
        }
        String sub = args[0].toLowerCase();
        if (sub.equals("list")) {
            sender.sendMessage("\u00A7eШляпы: \u00A77" + ids());
            return true;
        }
        if (sub.equals("remove")) {
            if (args.length >= 2 && sender.hasPermission("hats.admin")) {
                Player t = Bukkit.getPlayerExact(args[1]);
                if (t != null) {
                    unequip(t);
                    sender.sendMessage("\u00A77Снято у " + t.getName());
                }
            } else if (sender instanceof Player) {
                unequip((Player) sender);
                sender.sendMessage("\u00A77Шляпа снята.");
            }
            return true;
        }
        if (sub.equals("give")) {
            if (!sender.hasPermission("hats.admin")) {
                sender.sendMessage("\u00A7cНет прав.");
                return true;
            }
            if (args.length < 3) {
                sender.sendMessage("\u00A7cИспользование: /hats give <игрок> <" + ids() + ">");
                return true;
            }
            Player t = Bukkit.getPlayerExact(args[1]);
            Hat hat = byId(args[2]);
            if (t == null || hat == null) {
                sender.sendMessage("\u00A7cИгрок или шляпа не найдены.");
                return true;
            }
            equip(t, hat);
            sender.sendMessage("\u00A77Выдано " + hat.name + " \u00A77игроку " + t.getName());
            return true;
        }
        if (sub.equals("reload")) {
            if (!sender.hasPermission("hats.admin")) {
                sender.sendMessage("\u00A7cНет прав.");
                return true;
            }
            loadData();
            sender.sendMessage("\u00A77Hats перезагружен.");
            return true;
        }
        sender.sendMessage("\u00A77/hats \u00A78| list | remove | give <игрок> <id> | reload");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(Arrays.asList("list", "remove", "reload", "give"), args[0]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            List<String> names = new ArrayList<String>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            return filter(names, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            List<String> ids = new ArrayList<String>();
            for (Hat h : HATS) {
                ids.add(h.id);
            }
            return filter(ids, args[2]);
        }
        return Collections.emptyList();
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase();
        List<String> out = new ArrayList<String>();
        for (String o : options) {
            if (o.toLowerCase().startsWith(p)) {
                out.add(o);
            }
        }
        return out;
    }

    private String ids() {
        StringBuilder sb = new StringBuilder();
        for (Hat h : HATS) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(h.id);
        }
        return sb.toString();
    }

    // --- хранение ------------------------------------------------------------

    private void loadData() {
        if (dataFile == null) {
            dataFile = new File(getDataFolder(), DATA_FILE);
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        equipped.clear();
        if (data.isConfigurationSection("players")) {
            for (String key : data.getConfigurationSection("players").getKeys(false)) {
                try {
                    equipped.put(UUID.fromString(key), data.getString("players." + key));
                } catch (IllegalArgumentException ignored) {
                    // некорректный uuid — пропускаем
                }
            }
        }
    }

    private void saveData() {
        if (data == null) {
            return;
        }
        data.set("players", null);
        for (Map.Entry<UUID, String> en : equipped.entrySet()) {
            data.set("players." + en.getKey().toString(), en.getValue());
        }
        try {
            if (!getDataFolder().exists()) {
                getDataFolder().mkdirs();
            }
            data.save(dataFile);
        } catch (Exception ex) {
            getLogger().warning("Не удалось сохранить " + DATA_FILE + ": " + ex.getMessage());
        }
    }
}
