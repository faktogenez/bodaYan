package ru.applelauncher.customcapes;

import net.minecraft.util.ResourceLocation;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Клиентская карта: UUID игрока → текстура плаща.
 * Заполняется пакетом SyncCapesPacket, читается миксином при отрисовке.
 * Текстуры: assets/customcapes/textures/cape/<capeId>.png (формат 64×32).
 */
public final class ClientCapes {
    private static volatile Map<UUID, ResourceLocation> ACTIVE = Collections.emptyMap();

    private ClientCapes() {}

    public static void replaceAll(Map<UUID, String> capes) {
        Map<UUID, ResourceLocation> next = new HashMap<>();
        for (Map.Entry<UUID, String> e : capes.entrySet()) {
            next.put(e.getKey(), new ResourceLocation(CapeMod.MODID,
                    "textures/cape/" + e.getValue() + ".png"));
        }
        ACTIVE = Collections.unmodifiableMap(next);
    }

    /** Текстура плаща игрока или null, если у него нет плаща от сервера. */
    public static ResourceLocation get(UUID player) {
        return ACTIVE.get(player);
    }
}
