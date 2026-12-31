package ru.applelauncher.customcapes;

import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Серверное хранилище: кто какой плащ сейчас носит.
 * Файл: config/customcapes-owned.txt, строка = "uuid capeId".
 * Один плащ на игрока (новая покупка заменяет предыдущий).
 */
public final class CapeStore {
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("customcapes-owned.txt");
    private static final Map<UUID, String> CAPES = new HashMap<>();

    private CapeStore() {}

    public static synchronized void load() {
        CAPES.clear();
        if (!Files.exists(FILE)) return;
        try {
            for (String line : Files.readAllLines(FILE, StandardCharsets.UTF_8)) {
                String[] p = line.trim().split("\\s+");
                if (p.length == 2) {
                    try { CAPES.put(UUID.fromString(p[0]), p[1]); } catch (IllegalArgumentException ignored) {}
                }
            }
        } catch (IOException e) {
            CapeMod.LOGGER.error("Не удалось прочитать " + FILE, e);
        }
    }

    public static synchronized void save() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<UUID, String> e : CAPES.entrySet()) {
            sb.append(e.getKey()).append(' ').append(e.getValue()).append('\n');
        }
        try {
            Files.write(FILE, sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            CapeMod.LOGGER.error("Не удалось записать " + FILE, e);
        }
    }

    public static synchronized void set(UUID player, String capeId) {
        if (capeId == null || capeId.isEmpty()) CAPES.remove(player);
        else CAPES.put(player, capeId);
        save();
    }

    public static synchronized String get(UUID player) {
        return CAPES.get(player);
    }

    public static synchronized Map<UUID, String> snapshot() {
        return Collections.unmodifiableMap(new HashMap<>(CAPES));
    }
}
