package com.gtladd.gtladditions.mixin.gtceu.common.machine.part;

import org.gtlcore.gtlcore.api.machine.trait.MEPart.IModifiableSyncOffset;

import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity;
import com.gregtechceu.gtceu.integration.ae2.machine.MEInputHatchPartMachine;
import com.gregtechceu.gtceu.integration.ae2.machine.MEStockingHatchPartMachine;

import com.gtladd.gtladditions.api.ae2.MEStockSyncCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = MEStockingHatchPartMachine.class, priority = 2000)
public abstract class MEStockingHatchPartMachineMixin extends MEInputHatchPartMachine implements IModifiableSyncOffset {

    @Shadow(remap = false)
    private boolean autoPull;

    @Shadow(remap = false)
    protected abstract void refreshList();

    /** Position never changes for a placed part, so the phase is computed once. */
    @Unique
    private boolean gtladd$syncPhaseReady;

    @Unique
    private long gtladd$syncPhaseCache;

    @Unique
    private long gtladd$syncPhase() {
        if (!gtladd$syncPhaseReady) {
            gtladd$syncPhaseCache = Integer.toUnsignedLong(this.getPos().hashCode());
            gtladd$syncPhaseReady = true;
        }
        return gtladd$syncPhaseCache;
    }

    public MEStockingHatchPartMachineMixin(IMachineBlockEntity holder, Object... args) {
        super(holder, args);
    }

    /**
     * @author .
     * @reason .
     */
    @Overwrite(remap = false)
    public void autoIO() {
        if (!this.isWorkingEnabled()) return;
        long interval = this.getOffset() == 0 ? 100L : this.getOffset();
        long phase = this.gtladd$syncPhase();
        if ((this.getOffsetTimer() + phase) % interval != 0L) return;
        if (this.autoPull) this.refreshList();
        else if (this.updateMEStatus()) {
            this.syncME();
            this.updateTankSubscription();
        }
    }

    /**
     * @author .
     * @reason .
     */
    @Overwrite(remap = false)
    protected void syncME() {
        var grid = this.getMainNode().getGrid();
        if (grid != null) {
            MEStockSyncCache.syncStock(grid.getStorageService(), this.aeFluidHandler.getInventory());
        }
    }
}
