package com.gtladd.gtladditions.mixin.gtceu.integration.jade;

import org.gtlcore.gtlcore.common.machine.trait.MultipleRecipesLogic;

import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.machine.feature.IRecipeLogicMachine;
import com.gregtechceu.gtceu.integration.jade.provider.MachineModeProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import com.gtladd.gtladditions.api.machine.MultipleRecipesMachine;
import com.gtladd.gtladditions.api.machine.feature.IGTLAddMachine;
import com.gtladd.gtladditions.api.machine.feature.IMultipleRecipeTypeMachine;
import com.gtladd.gtladditions.api.machine.logic.BatchMultipleRecipesLogic;
import com.gtladd.gtladditions.api.recipe.MultiGTRecipeType;
import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorter;
import com.gtladd.gtladditions.common.machine.multiblock.controller.TimeSpaceDistorterNew;
import com.gtladd.gtladditions.config.GTLAddMachineMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.ui.BoxStyle;

import java.util.Arrays;
import java.util.List;

@Mixin(MachineModeProvider.class)
public class MachineModeProviderMixin {

    /**
     * @author .
     * @reason .
     */
    @Overwrite(remap = false)
    @SuppressWarnings("all")
    public void appendTooltip(ITooltip iTooltip, BlockAccessor blockAccessor, IPluginConfig iPluginConfig) {
        CompoundTag serverData = blockAccessor.getServerData();
        if (serverData.contains("RecipeTypes") && serverData.contains("CurrentRecipeType")) {
            int currentRecipeTypeIndex = serverData.getInt("CurrentRecipeType");
            var recipeTypesTagList = serverData.getList("RecipeTypes", StringTag.TAG_STRING);
            if (blockAccessor.showDetails()) {
                iTooltip.add(Component.translatable("gtceu.top.machine_mode"));
                for (int i = 0; i < recipeTypesTagList.size(); i++) {
                    MutableComponent text;
                    if (currentRecipeTypeIndex == i) {
                        text = Component.literal(" > ").withStyle(ChatFormatting.BLUE);
                    } else text = Component.literal("   ");
                    var tag = recipeTypesTagList.getString(i);
                    if (!tag.contains("&")) {
                        var recipeType = ResourceLocation.tryParse(tag);
                        text.append(Component.translatable("%s.%s".formatted(recipeType.getNamespace(), recipeType.getPath())));
                    } else {
                        var split = tag.split("&");
                        for (int index = 0; index < split.length; index++) {
                            var recipeType = ResourceLocation.tryParse(split[index]);
                            text.append(
                                    Component.translatable("%s.%s".formatted(recipeType.getNamespace(), recipeType.getPath())));
                            if (index + 1 < split.length) text.append(", ");
                        }
                    }
                    iTooltip.add(text);
                }
            } else {
                var tag = recipeTypesTagList.getString(currentRecipeTypeIndex);
                var component = Component.translatable("gtceu.top.machine_mode");
                if (!tag.contains("&")) {
                    var recipeType = ResourceLocation.tryParse(tag);
                    iTooltip.add(component.append(
                            Component.translatable("%s.%s".formatted(recipeType.getNamespace(), recipeType.getPath()))));
                } else {
                    var split = tag.split("&");
                    for (int i = 0; i < split.length; i++) {
                        var recipeType = ResourceLocation.tryParse(split[i]);
                        component.append(
                                Component.translatable("%s.%s".formatted(recipeType.getNamespace(), recipeType.getPath())));
                        if (i + 1 < split.length) component.append(", ");
                    }
                    iTooltip.add(component);
                }
            }
        }
        if (serverData.contains("gtladditions_mode")) {
            iTooltip.add(Component.translatable("gtceu.machine.multiple_recipe.gui.2").append(": ")
                    .append(Component.translatable(serverData.getString("gtladditions_mode"))));
        }
        if (serverData.contains("gtladditions_threads")) {
            iTooltip.add(Component.translatable("gtladditions.jade.threads",
                    serverData.getInt("gtladditions_threads")).withStyle(ChatFormatting.AQUA));
        }
        if (serverData.contains("gtladditions_batch_total")) {
            iTooltip.add(Component.translatable("gtladditions.monitor.summary",
                    serverData.getInt("gtladditions_batch_total")).withStyle(ChatFormatting.GOLD));
        }
        if (serverData.contains("gtladditions_batches")) {
            var batches = serverData.getList("gtladditions_batches", CompoundTag.TAG_COMPOUND);
            var helper = iTooltip.getElementHelper();
            for (int i = 0; i < batches.size(); i++) {
                var one = batches.getCompound(i);
                int duration = Math.max(1, one.getInt("d"));
                int progress = Math.max(0, Math.min(duration, one.getInt("p")));
                var bar = duration > 20 ? Component.translatable("gtceu.jade.progress_sec",
                        Math.round(progress / 20f), Math.round(duration / 20f)) : Component.translatable("gtceu.jade.progress_tick", progress, duration);
                var text = Component.literal("#" + (i + 1) + "  ").append(bar);
                iTooltip.add(helper.progress((float) progress / duration, text,
                        helper.progressStyle().color(0xFF4CBB17).textColor(-1),
                        Util.make(BoxStyle.DEFAULT, box -> box.borderColor = -11184811),
                        true));
            }
            int total = serverData.getInt("gtladditions_batch_total");
            if (total > batches.size()) {
                iTooltip.add(Component.translatable("gtladditions.jade.batches_folded", total - batches.size())
                        .withStyle(ChatFormatting.GRAY));
            }
        }
    }

    /**
     * @author .
     * @reason .
     */
    @Overwrite(remap = false)
    public void appendServerData(CompoundTag compoundTag, BlockAccessor blockAccessor) {
        if (blockAccessor.getBlockEntity() instanceof MetaMachineBlockEntity blockEntity) {
            if (blockEntity.getMetaMachine() instanceof IMultipleRecipeTypeMachine machine) {
                var recipeTypes = machine.getMultiRecipeTypes();
                if (recipeTypes.length > 1) {
                    var recipeTypesTagList = new ListTag();
                    for (var type : recipeTypes) {
                        if (type instanceof MultiGTRecipeType mul) {
                            recipeTypesTagList.add(StringTag.valueOf(String.join("&",
                                    Arrays.stream(mul.getTypeList()).map(t -> t.registryName.toString()).toList())));
                        } else recipeTypesTagList.add(StringTag.valueOf(type.registryName.toString()));
                    }
                    compoundTag.put("RecipeTypes", recipeTypesTagList);
                    compoundTag.putInt("CurrentRecipeType", machine.getActiveRecipeType());
                }
            } else {
                var recipeTypes = blockEntity.getMetaMachine().getDefinition().getRecipeTypes();
                if (recipeTypes != null && recipeTypes.length > 1) {
                    if (blockEntity.getMetaMachine() instanceof IRecipeLogicMachine recipeLogicMachine) {
                        var recipeTypesTagList = new ListTag();
                        for (var recipeType : recipeTypes)
                            recipeTypesTagList.add(StringTag.valueOf(recipeType.registryName.toString()));
                        compoundTag.put("RecipeTypes", recipeTypesTagList);
                        compoundTag.putInt("CurrentRecipeType", recipeLogicMachine.getActiveRecipeType());
                    }
                }
            }
            if (blockEntity.getMetaMachine() instanceof IGTLAddMachine addMachine) {
                if (addMachine.useModes()) {
                    GTLAddMachineMode mode = addMachine.getAddMode();
                    compoundTag.putString("gtladditions_mode",
                            mode == GTLAddMachineMode.EQUALLY_DIVIDED_MODE ? "gtceu.machine.multiple_recipe.gui.0" :
                                    mode == GTLAddMachineMode.EXTREME_MODE ? "gtceu.machine.multiple_recipe.gui.1" :
                                            "gtceu.machine.multiple_recipe.gui.3");
                }
            }
            if (blockEntity.getMetaMachine() instanceof MultipleRecipesMachine gtladdMachine) {
                var logic = gtladdMachine.getRecipeLogic();
                boolean concurrent = gtladdMachine.getAddMode() == GTLAddMachineMode.CONCURRENT_MODE ||
                        logic instanceof BatchMultipleRecipesLogic batch && batch.getBatchEngineActive();
                int threads = concurrent ? gtladdMachine.getThread() / 2 : gtladdMachine.getThread();
                if (threads > 0) compoundTag.putInt("gtladditions_threads", threads);
            } else if (blockEntity.getMetaMachine() instanceof IRecipeLogicMachine logicMachine &&
                    logicMachine.getRecipeLogic() instanceof MultipleRecipesLogic) {
                        compoundTag.putInt("gtladditions_threads", 64);
                    } else
                if (blockEntity.getMetaMachine() instanceof TimeSpaceDistorter timeSpaceDistorter) {
                    int threads = timeSpaceDistorter.getThreads();
                    if (threads > 0) compoundTag.putInt("gtladditions_threads", threads);
                } else if (blockEntity.getMetaMachine() instanceof TimeSpaceDistorterNew timeSpaceDistorterNew) {
                    int threads = timeSpaceDistorterNew.getThreads();
                    if (threads > 0) compoundTag.putInt("gtladditions_threads", threads);
                }
            if (blockEntity.getMetaMachine() instanceof IRecipeLogicMachine logicMachine) {
                var recipeLogic = logicMachine.getRecipeLogic();
                List<BatchMultipleRecipesLogic.BatchView> batches = null;
                int total = 0;
                if (recipeLogic instanceof BatchMultipleRecipesLogic batch) {
                    total = batch.runningBatches();
                    if (total > 0) batches = batch.snapshotBatches();
                }
                if (total > 0) {
                    int limit = Math.min(5, total);
                    var list = new ListTag();
                    for (int i = 0; i < limit; i++) {
                        var one = new CompoundTag();
                        var view = batches.get(i);
                        one.putInt("p", view.getProgress());
                        one.putInt("d", view.getDuration());
                        list.add(one);
                    }
                    compoundTag.put("gtladditions_batches", list);
                    compoundTag.putInt("gtladditions_batch_total", total);
                }
            }
        }
    }
}
