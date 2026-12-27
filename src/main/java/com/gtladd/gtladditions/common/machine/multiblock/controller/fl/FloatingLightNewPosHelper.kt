package com.gtladd.gtladditions.common.machine.multiblock.controller.fl

import org.gtlcore.gtlcore.utils.datastructure.ModuleRenderInfo

import com.gregtechceu.gtceu.api.machine.MultiblockMachineDefinition

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Rotation
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

object FloatingLightNewPosHelper {
    // 新浮光号（FuguangSleek48）的 48 个挂点，来自 Fuguang48_Fixed.zip 的 Fuguang48_relative.csv / .json。
    // 坐标以主机中心为零，参考帧为主机 front=WEST、up=NORTH：舰首向西(-X)，+Y 向上，+Z 向南。
    // 对应当前结构（主机 aisle108/row42/col66，pattern 轴 RIGHT/UP/FRONT）时：aisle=108-x，row=42+y，col=66-z。
    // 侧面 32 个：x=-74..-4，y=-21/-17，z=±16，face=±Z，extension=±Y；
    // 腹部 16 个：x 成对，y=-31，z=±7，face=DOWN，extension=±X。
    // 其余朝向按结构绕 Y 轴旋转得到。face 是模块正面（朝外），extension 是模块本体延伸的方向（模块局部 +Y 轴）。
    private data class NewVesselSlot(
        val offset: BlockPos,
        val face: Direction,
        val extension: Direction
    )

    private fun newVesselSlot(x: Int, y: Int, z: Int, face: Direction, extension: Direction): NewVesselSlot = NewVesselSlot(BlockPos(x, y, z), face, extension)

    // 顺序沿用 Fuguang48_relative.csv：侧面 8 列 × (z±16 的上下各一个) → 32 个；腹部 4 组 × (z±7 各两个) → 16 个。
    private val SLOTS: List<NewVesselSlot> = buildList {
        listOf(-74, -64, -54, -44, -34, -24, -14, -4).forEach { x ->
            listOf(-16, 16).forEach { z ->
                val face = if (z < 0) Direction.NORTH else Direction.SOUTH
                add(newVesselSlot(x, -21, z, face, Direction.DOWN))
                add(newVesselSlot(x, -17, z, face, Direction.UP))
            }
        }
        listOf(-71 to -67, -51 to -47, -31 to -27, -11 to -7).forEach { (westX, eastX) ->
            listOf(-7, 7).forEach { z ->
                add(newVesselSlot(westX, -31, z, Direction.DOWN, Direction.WEST))
                add(newVesselSlot(eastX, -31, z, Direction.DOWN, Direction.EAST))
            }
        }
    }

    val SLOT_COUNT: Int = SLOTS.size

    // 新挂点以 WEST 为参考帧；WEST→EAST 旋转 180°，WEST→SOUTH 逆时针 90°，WEST→NORTH 顺时针 90°。
    private val offsetsByDirection: Map<Direction, List<BlockPos>> = mapOf(
        Direction.EAST to SLOTS.map { it.offset.rotate(Rotation.CLOCKWISE_180) },
        Direction.SOUTH to SLOTS.map { it.offset.rotate(Rotation.COUNTERCLOCKWISE_90) },
        Direction.WEST to SLOTS.map { it.offset },
        Direction.NORTH to SLOTS.map { it.offset.rotate(Rotation.CLOCKWISE_90) }
    )

    private val ALL_OFFSETS: List<BlockPos> = offsetsByDirection.values.flatten().distinct()

    fun calculateModulePositions(hostPos: BlockPos, hostFacing: Direction): Array<BlockPos> {
        return offsetsByDirection.getValue(hostFacing).map { hostPos.offset(it) }.toTypedArray()
    }

    // 模块不知道宿主是哪台、朝哪边，反向查表把新挂点的四个朝向全试一遍。
    // 旧浮光号的候选由 FloatingLightModule 另外合并，别把旧偏移混到这里。
    fun calculatePossibleHostPositions(modulePos: BlockPos): Array<BlockPos> {
        return ALL_OFFSETS.map { modulePos.offset(-it.x, -it.y, -it.z) }.toTypedArray()
    }

    // preview only：face 直接作为模块正面；extension 是模块本体延伸方向（模块局部 +Y）：
    //   ±Y：UP 直接朝上，DOWN 用 flipped 表示（core 的 DOWN 朝向要靠滚 180° 才能表达）；
    //   ±X：腹部模块 face=DOWN，moduleUp 直接取 extension、不翻转。
    // 参考态(WEST)下按模块结构 60 个实心格校验过：要么是船体空气，要么是已有同种外壳（侧面模块嵌在船体里）；
    // 相邻模块可以共享同样的外壳格（固定表中成对模块的公共格要求一致）。
    private fun moduleUpAndFlipped(slot: NewVesselSlot): Pair<Direction, Boolean> = when (slot.extension) {
        Direction.UP -> Direction.UP to false
        Direction.DOWN -> Direction.UP to true
        Direction.EAST, Direction.WEST -> slot.extension to false
        else -> error("Unexpected new vessel module extension: ${slot.extension}")
    }

    // 预览沿用旧机只展示模块 1..4 的做法：按朝向分组轮流取四个定义（模块 5 从未参与旧预览）。
    private fun definitionIndex(slot: NewVesselSlot): Int = (if (slot.face == Direction.SOUTH) 2 else 0) +
        (if (slot.extension == Direction.UP || slot.extension == Direction.WEST) 0 else 1)

    // 新机预览的参考状态取真机可出现的 (front=WEST, up=NORTH)；旧机是 (UP, NORTH)，两套别混用。
    // 已知限制：core 现有 ModuleRenderInfo 的变换无法让横向 extension 在主机四个朝向下都保持一致，
    // 这只影响客户端预览朝向；挂点扫描/连接不依赖模块朝向。
    @OnlyIn(Dist.CLIENT)
    fun renderSlots(definitionAt: (Int) -> MultiblockMachineDefinition): List<ModuleRenderInfo> {
        return SLOTS.map { slot ->
            val (moduleUp, flipped) = moduleUpAndFlipped(slot)
            ModuleRenderInfo(
                slot.offset,
                Direction.WEST,
                Direction.NORTH,
                slot.face,
                moduleUp,
                definitionAt(definitionIndex(slot)),
                flipped
            )
        }
    }
}
