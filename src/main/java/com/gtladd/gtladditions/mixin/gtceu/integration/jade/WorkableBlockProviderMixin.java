package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import com.gregtechceu.gtceu.api.capability.IWorkable;
import com.gregtechceu.gtceu.integration.jade.provider.WorkableBlockProvider;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

import com.gtladd.gtladditions.api.machine.feature.IGTLAddMachine;
import com.gtladd.gtladditions.config.GTLAddMachineMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;

@Mixin(value = WorkableBlockProvider.class, remap = false)
public class WorkableBlockProviderMixin {

    @Inject(
            method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/capability/IWorkable;)V",
            at = @At("TAIL"),
            remap = false)
    private void gtladditions$markConcurrent(CompoundTag data, IWorkable capability, CallbackInfo ci) {
        if (capability instanceof IGTLAddMachine addMachine && addMachine.getAddMode() == GTLAddMachineMode.CONCURRENT_MODE) {
            data.putBoolean("gtladditions_concurrent", true);
        }
    }

    @Inject(method = "addTooltip", at = @At("HEAD"), cancellable = true, remap = false)
    private void gtladditions$hideProgressForConcurrent(CompoundTag capData, ITooltip tooltip, Player player,
                                                        BlockAccessor block, BlockEntity blockEntity,
                                                        IPluginConfig config, CallbackInfo ci) {
        if (capData.getBoolean("gtladditions_concurrent")) {
            ci.cancel();
        }
    }
}
