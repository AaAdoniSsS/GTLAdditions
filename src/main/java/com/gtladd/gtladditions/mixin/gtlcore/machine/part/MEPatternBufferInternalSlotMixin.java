package com.gtladd.gtladditions.mixin.gtlcore.machine.part;

import com.gtladd.gtladditions.api.recipe.ledger.PatternSlotRevision;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "org.gtlcore.gtlcore.common.machine.multiblock.part.ae.MEPatternBufferPartMachineBase$InternalSlot", remap = false)
public abstract class MEPatternBufferInternalSlotMixin implements PatternSlotRevision {

    @Shadow
    protected Runnable onContentsChanged;

    @Unique
    private volatile long slotRevision;

    @Override
    public long getSlotRevision() {
        return slotRevision;
    }

    @Inject(method = "setOnContentsChanged", at = @At("HEAD"), cancellable = true, remap = false)
    private void gtladditions$wrapContentsChanged(Runnable onContentsChanged, CallbackInfo ci) {
        this.onContentsChanged = () -> {
            slotRevision++;
            if (onContentsChanged != null) onContentsChanged.run();
        };
        ci.cancel();
    }
}
