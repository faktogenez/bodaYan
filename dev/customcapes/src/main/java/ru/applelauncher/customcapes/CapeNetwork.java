package ru.applelauncher.customcapes;

import net.minecraft.network.PacketBuffer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.network.NetworkDirection;
import net.minecraftforge.fml.network.NetworkRegistry;
import net.minecraftforge.fml.network.simple.SimpleChannel;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/** Канал обмена: сервер → клиент — карта «UUID игрока → id плаща». */
public final class CapeNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CapeMod.MODID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private CapeNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, SyncCapesPacket.class,
                SyncCapesPacket::encode, SyncCapesPacket::decode, SyncCapesPacket::handle);
    }

    /** Полная карта плащей. Отправляется при входе и после покупки. */
    public static final class SyncCapesPacket {
        public final Map<UUID, String> capes;

        public SyncCapesPacket(Map<UUID, String> capes) {
            this.capes = capes;
        }

        public static void encode(SyncCapesPacket msg, PacketBuffer buf) {
            buf.writeVarInt(msg.capes.size());
            for (Map.Entry<UUID, String> e : msg.capes.entrySet()) {
                buf.writeUniqueId(e.getKey());
                buf.writeString(e.getValue(), 64);
            }
        }

        public static SyncCapesPacket decode(PacketBuffer buf) {
            int n = buf.readVarInt();
            Map<UUID, String> map = new HashMap<>();
            for (int i = 0; i < n; i++) {
                map.put(buf.readUniqueId(), buf.readString(64));
            }
            return new SyncCapesPacket(map);
        }

        public static void handle(SyncCapesPacket msg, Supplier<net.minecraftforge.fml.network.NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> ClientCapes.replaceAll(msg.capes));
            ctx.get().setPacketHandled(true);
        }
    }
}
