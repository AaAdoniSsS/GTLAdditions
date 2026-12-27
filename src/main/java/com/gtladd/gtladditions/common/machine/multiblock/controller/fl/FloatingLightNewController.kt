package com.gtladd.gtladditions.common.machine.multiblock.controller.fl

import org.gtlcore.gtlcore.api.machine.IGTLRenderDisabled
import org.gtlcore.gtlcore.utils.datastructure.ModuleRenderInfo

import com.gregtechceu.gtceu.api.gui.fancy.ConfiguratorPanel
import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity

import net.minecraft.core.BlockPos
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.api.distmarker.OnlyIn

import com.gtladd.gtladditions.client.render.machine.MuzzleMesh
import com.gtladd.gtladditions.common.block.FuguangMuzzleAnchorBlockEntity
import com.gtladd.gtladditions.common.machine.multiblock.MultiBlockMachine
import com.gtladd.gtladditions.common.register.GTLAddBlocks

// 新浮光号单独一个控制器类，后续新机专属的渲染/行为放这里，免得影响旧机的兼容逻辑。
class FloatingLightNewController(holder: IMachineBlockEntity) : FloatingLightController(holder) {
    override fun attachConfigurators(configuratorPanel: ConfiguratorPanel) {
        super.attachConfigurators(configuratorPanel)
        // MetaMachine 由 core 的 mixin 统一实现 IGTLRenderDisabled，渲染开关的状态和同步沿用 core。
        IGTLRenderDisabled.attachConfigurator(configuratorPanel, (this as Any) as IGTLRenderDisabled)
    }

    override fun onStructureFormed() {
        super.onStructureFormed()
        if (!isRemote) placeMuzzleAnchor()
    }

    // 当前结构固定 2 段(139 格)；锚点放在炮口光球球心所在格，供 FuguangRenderer 以炮口为基准渲染。
    // 该格在 pattern 中是空格(any)，放下锚点不会影响结构匹配；如果被别的方块占了就不覆盖，等重新成型时再试。
    private fun placeMuzzleAnchor() {
        val world = level ?: return
        val anchorPos = muzzleAnchorPos() ?: return
        val anchorBlock = GTLAddBlocks.FUGUANG_MUZZLE_ANCHOR.get()
        val current = world.getBlockState(anchorPos)
        if (current.block !== anchorBlock) {
            if (!current.isAir) return
            world.setBlock(anchorPos, anchorBlock.defaultBlockState(), 3)
        }
        (world.getBlockEntity(anchorPos) as? FuguangMuzzleAnchorBlockEntity)?.setHostPos(pos)
    }

    // 锚点方块实体用它校验自己是否已经被主机换向/旧结构抛下。
    fun muzzleAnchorPos(): BlockPos? {
        val dir = frontFacing
        if (dir.axis.isVertical) return null
        val forward = MuzzleMesh.forward(2)
        return pos.offset(dir.stepX * forward, -MuzzleMesh.DOWN, dir.stepZ * forward)
    }

    override fun getModuleScanPositions(): Array<out BlockPos> = FloatingLightNewPosHelper.calculateModulePositions(pos, frontFacing)

    override fun getMaxModuleCount() = FloatingLightNewPosHelper.SLOT_COUNT

    @OnlyIn(Dist.CLIENT)
    override fun getModulesForRendering(): List<ModuleRenderInfo> = FloatingLightNewPosHelper.renderSlots { index ->
        when (index) {
            0 -> MultiBlockMachine.FLOATING_LIGHT_DEEP_SPACE_INDUSTRIAL_VESSEL_MODULE_1
            1 -> MultiBlockMachine.FLOATING_LIGHT_DEEP_SPACE_INDUSTRIAL_VESSEL_MODULE_2
            2 -> MultiBlockMachine.FLOATING_LIGHT_DEEP_SPACE_INDUSTRIAL_VESSEL_MODULE_3
            else -> MultiBlockMachine.FLOATING_LIGHT_DEEP_SPACE_INDUSTRIAL_VESSEL_MODULE_4
        }
    }
}
