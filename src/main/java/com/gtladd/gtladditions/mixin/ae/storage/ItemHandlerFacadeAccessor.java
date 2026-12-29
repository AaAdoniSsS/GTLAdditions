package com.gtladd.gtladditions.mixin.ae.storage;

import net.minecraftforge.items.IItemHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade")
public interface ItemHandlerFacadeAccessor {

    @Accessor(value = "handler", remap = false)
    IItemHandler getHandler();
}
