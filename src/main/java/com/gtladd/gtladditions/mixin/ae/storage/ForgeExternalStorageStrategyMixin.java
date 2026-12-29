package com.gtladd.gtladditions.mixin.ae.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.capabilities.Capability;

import appeng.api.storage.MEStorage;
import appeng.parts.automation.ForgeExternalStorageStrategy;
import appeng.parts.automation.HandlerStrategy;
import com.gtladd.gtladditions.api.ae2.ITargetedExternalStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ForgeExternalStorageStrategy.class)
public abstract class ForgeExternalStorageStrategyMixin {

    @Unique
    private ResourceKey<Level> dimension;
    @Unique
    private BlockPos targetPos;

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void gtladditions$captureTarget(Capability<?> capability, HandlerStrategy<?, ?> conversion,
                                            ServerLevel level, BlockPos fromPos, Direction fromSide,
                                            CallbackInfo ci) {
        this.dimension = level.dimension();
        this.targetPos = fromPos.immutable();
    }

    @Inject(method = "createWrapper", at = @At("TAIL"), remap = false)
    private void gtladditions$attachTarget(boolean extractableOnly, Runnable injectOrExtractCallback,
                                           CallbackInfoReturnable<MEStorage> cir) {
        if (cir.getReturnValue() instanceof ITargetedExternalStorage facade) {
            facade.setTarget(this.dimension, this.targetPos);
        }
    }
}
