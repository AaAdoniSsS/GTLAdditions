package com.gtladd.gtladditions.mixin.gtlcore.integration.monitor;

import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries;

import com.gregtechceu.gtceu.api.capability.recipe.IRecipeHandler;
import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.recipe.GTRecipe;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic;
import com.gtladd.gtladditions.utils.GTRecipeUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(targets = "org.gtlcore.gtlcore.integration.monitor.MachineMonitorData", remap = false)
public abstract class MachineMonitorDataMixin {

    private static final int MAX_ROWS = 8;

    @Inject(method = "sample", at = @At("RETURN"), cancellable = true, remap = false)
    private void gtladditions$concurrentRows(ServerLevel level, CompoundTag binding, CallbackInfoReturnable<CompoundTag> cir) {
        CompoundTag state = cir.getReturnValue();
        if (!sampled(state) || binding.isEmpty()) {
            return;
        }
        ResourceLocation dimensionId = ResourceLocation.tryParse(binding.getString("Dimension"));
        if (dimensionId == null || !binding.contains("Position")) {
            return;
        }
        BlockPos pos = BlockPos.of(binding.getLong("Position"));
        ServerLevel targetLevel = level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dimensionId));
        if (targetLevel == null || !targetLevel.isLoaded(pos)) {
            return;
        }
        if (!(MetaMachine.getMachine(targetLevel, pos) instanceof IRecipeLogicMachine machine)) {
            return;
        }
        List<IRecipeHandler<?>> handlers = machine instanceof IMultiController controller ? MachineMonitorEntries.inputHandlers(controller) : List.of();
        int skip = Math.max(0, binding.getInt("ConcurrentPage")) * MAX_ROWS;
        ListTag rows = new ListTag();
        var logic = machine.getRecipeLogic();
        int total;
        if (logic instanceof BatchMultipleRecipesLogic batch && batch.getBatchEngineActive()) {
            int index = 0;
            for (var view : batch.snapshotBatches()) {
                if (index++ < skip) continue;
                if (rows.size() >= MAX_ROWS) break;
                rows.add(row(view, handlers));
            }
            total = batch.runningBatches();
        } else {
            return;
        }
        state.putBoolean("Concurrent", true);
        state.put("rows", rows);
        state.putInt("total", total);
        cir.setReturnValue(state);
    }

    private static boolean sampled(CompoundTag state) {
        String status = state.getString("Status");
        return "working".equals(status) || "idle".equals(status) || "waiting".equals(status) || "paused".equals(status);
    }

    private static CompoundTag row(BatchMultipleRecipesLogic.BatchView view, List<IRecipeHandler<?>> handlers) {
        CompoundTag row = new CompoundTag();
        row.putInt("p", view.getProgress());
        row.putInt("d", Math.max(1, view.getDuration()));
        row.putInt("n", Math.max(1, view.getParallels()));
        row.putInt("i", view.getId());
        row.putBoolean("waiting", false);
        GTRecipe recipe = view.getRecipe();
        ListTag inputs = MachineMonitorEntries.inputs(recipe);
        MachineMonitorEntries.applyActualItems(handlers, inputs);
        row.put("Inputs", inputs);
        row.put("Outputs", MachineMonitorEntries.outputs(recipe));
        row.putLong("eut", GTRecipeUtils.INSTANCE.getGetEU(recipe));
        return row;
    }
}
