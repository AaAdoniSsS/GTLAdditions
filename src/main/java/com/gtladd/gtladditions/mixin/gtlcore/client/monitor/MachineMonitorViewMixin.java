package com.gtladd.gtladditions.mixin.gtlcore.client.monitor;

import org.gtlcore.gtlcore.client.monitor.MachineMonitorClient;
import org.gtlcore.gtlcore.client.monitor.MachineMonitorView;

import com.gtladd.gtladditions.client.monitor.ConcurrentMonitorView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = MachineMonitorView.class, remap = false)
public abstract class MachineMonitorViewMixin {

    @Inject(method = "draw(Lorg/gtlcore/gtlcore/client/monitor/MachineMonitorView$Canvas;Lorg/gtlcore/gtlcore/client/monitor/MachineMonitorClient$Display;II)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false)
    private static void gtladditions$concurrent(MachineMonitorView.Canvas canvas, MachineMonitorClient.Display display,
                                                int inputStart, int outputStart, CallbackInfo ci) {
        if (!display.state.getBoolean("Concurrent")) {
            return;
        }
        ConcurrentMonitorView.draw(canvas, display.state);
        ci.cancel();
    }
}
