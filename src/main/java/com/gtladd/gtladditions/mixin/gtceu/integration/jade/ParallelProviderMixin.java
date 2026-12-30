package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.integration.jade.provider.ParallelProvider;

import net.minecraft.nbt.CompoundTag;

import com.gtladd.gtladditions.common.machine.multiblock.controller.OreProcessorMachine;
import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorter;
import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorterNew;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import snownee.jade.api.BlockAccessor;

@Mixin(value = ParallelProvider.class, remap = false)
public class ParallelProviderMixin {

    // 核心只给 MultipleRecipesLogic 写每线程上限；这两个机器用自己的 RecipeLogic，需要按同一键补齐。
    @Inject(method = "appendServerData(Lnet/minecraft/nbt/CompoundTag;Lsnownee/jade/api/BlockAccessor;)V",
            at = @At("TAIL"),
            remap = false)
    private void gtladditions$appendPerThreadParallel(CompoundTag data, BlockAccessor accessor, CallbackInfo ci) {
        if (!(accessor.getBlockEntity() instanceof MetaMachineBlockEntity blockEntity)) return;
        var machine = blockEntity.getMetaMachine();
        if (machine instanceof OreProcessorMachine oreProcessor) {
            if (oreProcessor.getThreads() <= 0) return;
            data.putLong("gtlcore:per_thread_parallel", oreProcessor.getMaxParallel());
        } else if (machine instanceof TimeSpaceDistorter timeSpaceDistorter) {
            if (timeSpaceDistorter.getThreads() <= 0) return;
            data.putLong("gtlcore:per_thread_parallel", timeSpaceDistorter.getMaxParallel());
        } else if (machine instanceof TimeSpaceDistorterNew timeSpaceDistorterNew) {
            if (timeSpaceDistorterNew.getThreads() <= 0) return;
            data.putLong("gtlcore:per_thread_parallel", timeSpaceDistorterNew.getMaxParallel());
        }
    }
}
