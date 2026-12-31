package ru.applelauncher.customcapes.mixin;

import net.minecraft.client.entity.player.AbstractClientPlayerEntity;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ru.applelauncher.customcapes.ClientCapes;

/**
 * Подменяет плащ игрока, если сервер выдал ему плащ магазина.
 * ВНИМАНИЕ: имя метода getLocationCape() и его дескриптор нужно сверить
 * с маппингами 1.16.5, которые использует сборка (официальные / MCP).
 */
@Mixin(AbstractClientPlayerEntity.class)
public abstract class AbstractClientPlayerEntityMixin {

    @Inject(method = "func_110303_q", at = @At("RETURN"), cancellable = true)
    private void customcapes$overrideCape(CallbackInfoReturnable<ResourceLocation> cir) {
        AbstractClientPlayerEntity self = (AbstractClientPlayerEntity) (Object) this;
        ResourceLocation custom = ClientCapes.get(self.getUniqueID());
        if (custom != null) {
            cir.setReturnValue(custom);
        }
    }
}
