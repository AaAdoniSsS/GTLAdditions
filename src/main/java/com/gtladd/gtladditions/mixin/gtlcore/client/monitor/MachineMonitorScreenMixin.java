package com.gtladd.gtladditions.mixin.gtlcore.client.monitor;

import org.gtlcore.gtlcore.client.monitor.MachineMonitorClient;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.client.gui.ConcurrentMonitorScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MachineMonitorClient.class, remap = false)
public abstract class MachineMonitorScreenMixin {

    @Inject(method = "receive", at = @At("TAIL"), remap = false)
    private static void gtladditions$concurrentScreen(ResourceLocation dimension, CompoundTag message, boolean open, CallbackInfo ci) {
        if (!open || message.getBoolean("Remove")) {
            return;
        }
        var master = BlockPos.of(message.getLong("Master"));
        var display = MachineMonitorClient.display(master);
        if (display == null || !display.state.getBoolean("Concurrent")) {
            return;
        }
        Minecraft.getInstance().setScreen(new ConcurrentMonitorScreen(master));
    }
}
