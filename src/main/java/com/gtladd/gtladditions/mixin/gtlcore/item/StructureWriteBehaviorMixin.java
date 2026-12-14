package com.gtladd.gtladditions.mixin.gtlcore.item;

import org.gtlcore.gtlcore.GTLCore;
import org.gtlcore.gtlcore.api.pattern.DebugBlockPattern;
import org.gtlcore.gtlcore.common.item.StructureWriteBehavior;
import org.gtlcore.gtlcore.utils.DirectionalBlockStates;
import org.gtlcore.gtlcore.utils.Registries;

import com.gregtechceu.gtceu.api.pattern.util.RelativeDirection;
import com.gregtechceu.gtceu.common.block.LampBlock;

import com.lowdragmc.lowdraglib.gui.factory.HeldItemUIFactory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;

import com.google.common.base.Joiner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.TreeMap;

@Mixin(StructureWriteBehavior.class)
public abstract class StructureWriteBehaviorMixin {

    /**
     * core 只导 Java 形式的结构，这里补 add 的 Kotlin 形式：
     * 常量是 {@code object} 里的 {@code @JvmField val}，机器侧是 {@code .pattern { }} 且用 {@code it.get()}，
     * 方块写成 {@code blocks("id".getBlock)}（{@code String.getBlock} 扩展）。
     */
    @Inject(method = "exportLog", at = @At("TAIL"), remap = false)
    private void gtladditions$exportKotlin(HeldItemUIFactory.HeldItemHolder holder, CallbackInfo ci) {
        if (!(holder.getPlayer() instanceof ServerPlayer)) return;
        ItemStack stack = holder.getHeld();
        Level level = holder.getPlayer().level();
        DebugBlockPattern blockPattern = StructureWriteBehavior.capture(stack, level);
        if (blockPattern == null) return;
        BlockPos[] bounds = StructureWriteBehavior.getPos(stack);
        char controllerSymbol = bounds == null ? 0 :
                StructureWriteBehavior.findControllerSymbol(level, bounds, blockPattern);
        RelativeDirection[] dirs = DebugBlockPattern.getDir(StructureWriteBehavior.getDir(stack));
        String startDirs = "FactoryBlockPattern.start(RelativeDirection.%s, RelativeDirection.%s, RelativeDirection.%s)"
                .formatted(dirs[0].name(), dirs[1].name(), dirs[2].name());

        StringBuilder report = new StringBuilder();
        report.append("===== [ADD] 结构常量：=====\n");
        report.append("    @JvmField\n");
        report.append("    val EXPORTED_STRUCTURE: FactoryBlockPattern =\n");
        report.append("        ").append(startDirs).append("\n");
        for (String[] aisle : blockPattern.pattern) {
            report.append("            .aisle(\"").append(Joiner.on("\", \"").join(aisle)).append("\")\n");
        }
        report.append("===== [ADD] .where 链： =====\n");
        TreeMap<Character, BlockState> symbols = new TreeMap<>();
        blockPattern.stateLegend.forEach((state, symbol) -> symbols.put(symbol, state));
        for (Map.Entry<Character, BlockState> entry : symbols.entrySet()) {
            char symbol = entry.getKey();
            if (symbol == ' ') continue;
            report.append("                    .where(\"").append(symbol).append("\", ");
            BlockState state = entry.getValue();
            Block block = state.getBlock();
            if (symbol == controllerSymbol) {
                report.append("controller(blocks(it.get())))\n");
            } else if (block instanceof StairBlock) {
                report.append("StairsPatternHelper.predicate(\"")
                        .append(Registries.getBlockId(block))
                        .append("\".getBlock, RelativeDirection.")
                        .append(DirectionalBlockStates.toRelative(
                                state.getValue(BlockStateProperties.HORIZONTAL_FACING), Direction.NORTH)
                                .name())
                        .append(", ")
                        .append(state.getValue(BlockStateProperties.HALF) == Half.TOP)
                        .append("))\n");
            } else if (block instanceof TrapDoorBlock) {
                report.append("TrapdoorPatternHelper.predicate(\"")
                        .append(Registries.getBlockId(block))
                        .append("\".getBlock, RelativeDirection.")
                        .append(DirectionalBlockStates.toRelative(
                                state.getValue(BlockStateProperties.HORIZONTAL_FACING), Direction.NORTH)
                                .name())
                        .append(", ")
                        .append(state.getValue(BlockStateProperties.HALF) == Half.TOP)
                        .append(", ")
                        .append(state.getValue(BlockStateProperties.OPEN))
                        .append("))\n");
            } else if (block instanceof SlabBlock) {
                report.append("SlabPatternHelper.predicate(\"")
                        .append(Registries.getBlockId(block))
                        .append("\".getBlock, SlabType.")
                        .append(state.getValue(SlabBlock.TYPE).name())
                        .append(")\n");
            } else if (block instanceof LampBlock lamp) {
                report.append("LampPatternHelper.predicate(DyeColor.")
                        .append(lamp.color.name())
                        .append(", ")
                        .append(!lamp.bordered)
                        .append(", ")
                        .append(state.getValue(LampBlock.LIGHT))
                        .append(", ")
                        .append(state.getValue(LampBlock.INVERTED))
                        .append(", ")
                        .append(state.getValue(LampBlock.BLOOM))
                        .append("))\n");
            } else {
                report.append("blocks(\"").append(Registries.getBlockId(block)).append("\".getBlock))\n");
            }
        }
        report.append("                    .build()\n");
        if (controllerSymbol == 0) {
            report.append("!! 选区内没找到控制器（IMultiController），控制器那片要手动改成 controller(blocks(it.get()))\n");
        }
        GTLCore.LOGGER.info(report.toString());
    }
}
