package com.gtladd.gtladditions.mixin.gtlcore.integration.monitor;

import org.gtlcore.gtlcore.integration.monitor.MachineMonitorEntries;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import com.gtladd.gtladditions.config.ConfigHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = MachineMonitorEntries.class, remap = false)
public class MachineMonitorEntriesMixin {

    @Unique
    private static final String[] gtladditions$OUTPUT_TAGS = {
            "OutputItems", "OutputFluids", "ChancedOutputItems", "ChancedOutputFluids"
    };

    @Unique
    private static final String gtladditions$OUTPUT_FOLDED = "gtladditions_output_folded";

    @Inject(
            method = "writeJadeOutputs(Lnet/minecraft/nbt/CompoundTag;Ljava/util/List;)V",
            at = @At("TAIL"),
            remap = false)
    private static void gtladditions$truncateOutputs(CompoundTag data, List<?> recipes, CallbackInfo ci) {
        if (!ConfigHolder.INSTANCE.truncateJadeOutputs) return;
        int remaining = ConfigHolder.INSTANCE.jadeOutputLimit;
        int folded = 0;
        for (String key : gtladditions$OUTPUT_TAGS) {
            if (!data.contains(key, Tag.TAG_LIST)) continue;
            ListTag list = data.getList(key, Tag.TAG_COMPOUND);
            int keep = Math.min(remaining, list.size());
            if (keep < list.size()) {
                folded += list.size() - keep;
                if (keep == 0) {
                    data.remove(key);
                } else {
                    ListTag truncated = new ListTag();
                    for (int i = 0; i < keep; i++) truncated.add(list.getCompound(i).copy());
                    data.put(key, truncated);
                }
            }
            remaining -= keep;
        }
        if (folded > 0) data.putInt(gtladditions$OUTPUT_FOLDED, folded);
    }
}
