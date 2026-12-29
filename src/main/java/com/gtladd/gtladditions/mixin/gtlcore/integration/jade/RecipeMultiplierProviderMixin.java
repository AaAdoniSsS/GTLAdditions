package com.gtladd.gtladditions.mixin.gtlcore.integration.jade;

import org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic;
import org.gtlcore.gtlcore.integration.jade.provider.RecipeMultiplierProvider;

import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMaintenanceMachine;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiController;
import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;

import net.minecraft.nbt.CompoundTag;

import com.gtladd.gtladditions.api.machine.feature.IGTLAddMachine;
import com.gtladd.gtladditions.config.GTLAddMachineMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RecipeMultiplierProvider.class)
public abstract class RecipeMultiplierProviderMixin {

    @Redirect(
              method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/machine/feature/IRecipeLogicMachine;)V",
              at = @At(
                       value = "INVOKE",
                       target = "Lcom/gregtechceu/gtceu/api/machine/feature/multiblock/IMaintenanceMachine;getDurationMultiplier()F"),
              require = 1,
              remap = false)
    private float gtladditions$ignoreMaintenanceMultiplierInExtremeMode(
                                                                        IMaintenanceMachine maintenanceMachine,
                                                                        CompoundTag data,
                                                                        IRecipeLogicMachine capability) {
        if (capability instanceof IGTLAddMachine machine && machine.getAddMode() == GTLAddMachineMode.EXTREME_MODE) {
            return 1.0F;
        }
        return maintenanceMachine.getDurationMultiplier();
    }

    @Inject(
            method = "write(Lnet/minecraft/nbt/CompoundTag;Lcom/gregtechceu/gtceu/api/machine/feature/IRecipeLogicMachine;)V",
            at = @At("TAIL"),
            remap = false)
    private void gtladditions$applyMaintenanceMultiplier(CompoundTag data, IRecipeLogicMachine capability, CallbackInfo ci) {
        if (!(capability instanceof IGTLAddMachine addMachine) || addMachine.getAddMode() == GTLAddMachineMode.EXTREME_MODE || !(capability.getRecipeLogic() instanceof MultipleRecipesLogic logic) || !(capability.self() instanceof IMultiController controller)) {
            return;
        }
        for (IMultiPart part : controller.getParts()) {
            if (part instanceof IMaintenanceMachine maintenance) {
                data.putDouble("duration_multiplier",
                        logic.getReductionDuration() * maintenance.getDurationMultiplier());
                return;
            }
        }
    }
}
