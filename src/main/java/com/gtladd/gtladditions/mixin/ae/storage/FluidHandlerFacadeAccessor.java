package com.gtladd.gtladditions.mixin.ae.storage;

import net.minecraftforge.fluids.capability.IFluidHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.me.storage.ExternalStorageFacade$FluidHandlerFacade")
public interface FluidHandlerFacadeAccessor {

    @Accessor(value = "handler", remap = false)
    IFluidHandler getHandler();
}
