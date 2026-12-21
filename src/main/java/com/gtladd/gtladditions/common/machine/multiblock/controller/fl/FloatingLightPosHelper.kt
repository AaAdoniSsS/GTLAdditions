package com.gtladd.gtladditions.common.machine.multiblock.controller.fl

import org.gtlcore.gtlcore.utils.datastructure.ModuleRenderInfo

import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Rotation
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

object FloatingLightPosHelper {
    // 挂点只有 X 这一维会变：加一层就改 SLOT_LAYERS。2 高度 × 2 侧是结构固定的四个角。
    // 挂点在 pattern 里是 any()，结构本身不表达"这里能装模块"，所以这些数只能写死。
    private const val SLOT_X_BASE = 28
    private const val SLOT_X_STEP = 6
    private const val SLOT_LAYERS = 8

    // 一个固定角：相对控制器的 (z, y)，加上它在预览里的朝向和模块定义下标。
    // 顺序即渲染顺序，别重排——相邻挂点只差 4~6 格，预览时后写的会盖掉先写的。
    // 下面两排（y=-12）实机是"主机放地上、对着正面用扳手右键两下"的状态：upwardsFacing 取反、
    // 结构绕正面轴滚 180°。这个状态存不进朝向（UPWARDS_FACING_PROPERTY 只有水平四向），
    // 所以单独用 flipped 表示，由 ModuleRenderInfo 在预览里做滚转。
    private data class Corner(
        val z: Int,
        val y: Int,
        val front: Direction,
        val up: Direction,
        val definition: Int,
        val flipped: Boolean
    )

    private val CORNERS = listOf(
        Corner(14, -8, Direction.WEST, Direction.UP, 0, false),
        Corner(14, -12, Direction.WEST, Direction.UP, 1, true),
        Corner(-14, -8, Direction.EAST, Direction.UP, 2, false),
        Corner(-14, -12, Direction.EAST, Direction.UP, 3, true)
    )

    private val SLOTS: List<Pair<BlockPos, Corner>> = (0 until SLOT_LAYERS).flatMap { layer ->
        val x = SLOT_X_BASE + layer * SLOT_X_STEP
        CORNERS.map { BlockPos(x, it.y, it.z) to it }
    }

    val SLOT_COUNT: Int = SLOTS.size

    private val SLOT_OFFSETS: List<BlockPos> = SLOTS.map { it.first }

    // EAST 是参考朝向，其余三个借 MC 自己的水平旋转，别再手写旋转表
    private val offsetsByDirection: Map<Direction, List<BlockPos>> = mapOf(
        Direction.EAST to SLOT_OFFSETS,
        Direction.SOUTH to SLOT_OFFSETS.map { it.rotate(Rotation.CLOCKWISE_90) },
        Direction.WEST to SLOT_OFFSETS.map { it.rotate(Rotation.CLOCKWISE_180) },
        Direction.NORTH to SLOT_OFFSETS.map { it.rotate(Rotation.COUNTERCLOCKWISE_90) }
    )

    private val ALL_OFFSETS: List<BlockPos> = offsetsByDirection.values.flatten()

    fun calculateModulePositions(hostPos: BlockPos, hostFacing: Direction): Array<BlockPos> {
        return offsetsByDirection.getValue(hostFacing).map { hostPos.offset(it) }.toTypedArray()
    }

    // 反向查表：模块不知道宿主朝向，4 个朝向的偏移只能全试一遍
    fun calculatePossibleHostPositions(modulePos: BlockPos): Array<BlockPos> {
        return ALL_OFFSETS.map { modulePos.offset(-it.x, -it.y, -it.z) }.toTypedArray()
    }

    // 预览用：同一批挂点换到 ModuleRenderInfo 的参考状态(hostFront=UP, hostUp=NORTH)。
    // 那个参考状态不是真机朝向——nonYAxisRotation 只允许水平旋转，它只是把结构坐标系摆正。
    // 别改成 val：ModuleRenderInfo 是 @OnlyIn(CLIENT)，放进字段初始化会让服务端加载它。
    @OnlyIn(Dist.CLIENT)
    fun renderSlots(definitionAt: (Int) -> MultiblockMachineDefinition): List<ModuleRenderInfo> {
        return SLOTS.map { (slot, corner) ->
            ModuleRenderInfo(
                BlockPos(-slot.z, slot.x, -slot.y),
                Direction.UP,
                Direction.NORTH,
                corner.front,
                corner.up,
                definitionAt(corner.definition),
                corner.flipped
            )
        }
    }
}
