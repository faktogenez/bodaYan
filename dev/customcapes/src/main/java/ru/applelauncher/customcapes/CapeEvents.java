package ru.applelauncher.customcapes;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.network.PacketDistributor;
import net.minecraftforge.fml.event.server.FMLServerStartingEvent;

/** Серверные события: загрузка данных, команды и синхронизация при входе. */
public class CapeEvents {

    @SubscribeEvent
    public void onServerStarting(FMLServerStartingEvent event) {
        CapeStore.load();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        CapeCommand.register(event.getDispatcher());
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getPlayer() instanceof ServerPlayerEntity) {
            broadcastAll();
        }
    }

    /** Отправляет всем игрокам полную карту плащей. */
    public static void broadcastAll() {
        CapeNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(),
                new CapeNetwork.SyncCapesPacket(CapeStore.snapshot()));
    }
}
