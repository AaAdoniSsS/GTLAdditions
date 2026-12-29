package com.gtladd.gtladditions.mixin.gtceu.common.machine.part;

import com.gregtechceu.gtceu.api.machine.feature.multiblock.IMultiPart;
import com.gregtechceu.gtceu.common.machine.multiblock.part.ItemBusPartMachine;

import com.gtladd.gtladditions.api.machine.feature.IRecipeSearchProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemBusPartMachine.class)
public abstract class ItemBusPartMachineMixin {

    @Inject(method = "setDistinct", at = @At("RETURN"), remap = false)
    private void onDistinctChanged(boolean isDistinct, CallbackInfo ci) {
        for (var controller : ((IMultiPart) this).getControllers()) {
            if (controller instanceof IRecipeSearchProvider provider) {
                var ctx = provider.getSearchContext();
                if (ctx != null) ctx.onRecipeTopologyChanged();
            }
        }
    }
}
