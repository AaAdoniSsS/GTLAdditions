package com.gtladd.gtladditions.mixin.gtlcore.integration.jade;

import org.gtlcore.gtlcore.integration.jade.provider.BatchProcessingProvider;

import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;

import net.minecraft.nbt.CompoundTag;

import com.gtladd.gtladditions.engine.MultiModeRecipeLogic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BatchProcessingProvider.class)
public class BatchProcessingProviderMixin {

    @Inject(
            method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/machine/feature/IRecipeLogicMachine;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false)
    private void gtladditions$skipConcurrentBatchSize(CompoundTag data, IRecipeLogicMachine capability, CallbackInfo ci) {
        if (capability.getRecipeLogic() instanceof MultiModeRecipeLogic logic && logic.usesThreadEngine()) {
            ci.cancel();
        }
    }
}
