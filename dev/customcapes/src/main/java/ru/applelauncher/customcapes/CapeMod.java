package ru.applelauncher.customcapes;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.common.MinecraftForge;

/**
 * Точка входа. Мод работает на сервере (хранение и выдача плащей)
 * и на клиенте (отрисовка плащей других игроков с модом).
 */
@Mod(CapeMod.MODID)
public class CapeMod {
    public static final String MODID = "customcapes";
    public static final org.apache.logging.log4j.Logger LOGGER = org.apache.logging.log4j.LogManager.getLogger(MODID);

    public CapeMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::setup);
        MinecraftForge.EVENT_BUS.register(new CapeEvents());
    }

    private void setup(final FMLCommonSetupEvent event) {
        event.enqueueWork(CapeNetwork::register);
    }
}
