package com.gtladd.gtladditions.utils

import org.gtlcore.gtlcore.api.machine.multiblock.IModularMachineHost
import org.gtlcore.gtlcore.api.machine.multiblock.IModularMachineModule

import com.gregtechceu.gtceu.api.machine.IMachineBlockEntity
import com.gregtechceu.gtceu.api.machine.MetaMachine
import com.gregtechceu.gtceu.api.machine.TickableSubscription

import java.util.WeakHashMap

object ModuleConnectionTicker {

    private const val INTERVAL_TICKS = 20

    private val subscriptions = WeakHashMap<MetaMachine, TickableSubscription>()

    fun <H : IModularMachineHost<H>, M : IModularMachineModule<H, M>> attach(machine: MetaMachine, module: M) {
        if (subscriptions.containsKey(machine)) return
        subscriptions[machine] = machine.subscribeServerTick {
            if (machine.offsetTimer % INTERVAL_TICKS != 0L) return@subscribeServerTick
            if (!module.isFormed) {
                stop(machine)
                return@subscribeServerTick
            }
            if (isHostStillPresent(module)) return@subscribeServerTick
            val invalidHost = module.getHost()
            val lastHostPos = module.getHostPosition()
            if (invalidHost != null) {
                module.removeFromHost(invalidHost)
                // 保留最后主机坐标作为重连首选，但旧内存引用必须先摘掉。
                module.setHostPosition(lastHostPos)
            }
            module.findAndConnectToHost()
        }
    }

    private fun <H : IModularMachineHost<H>, M : IModularMachineModule<H, M>> isHostStillPresent(module: M): Boolean {
        val host = module.getHost() ?: return false
        val hostPos = module.getHostPosition() ?: return false
        val level = module.level ?: return false
        val machine = (level.getBlockEntity(hostPos) as? IMachineBlockEntity)?.getMetaMachine() ?: return false
        return machine === host &&
            host.level === level &&
            host.pos == hostPos &&
            host.isFormed &&
            host.getModuleSet().contains(module)
    }

    fun stop(machine: MetaMachine) {
        subscriptions.remove(machine)?.unsubscribe()
    }
}
