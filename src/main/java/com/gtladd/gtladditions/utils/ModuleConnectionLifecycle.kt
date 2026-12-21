package com.gtladd.gtladditions.utils

import org.gtlcore.gtlcore.api.machine.multiblock.IModularMachineHost
import org.gtlcore.gtlcore.api.machine.multiblock.IModularMachineModule

import com.gregtechceu.gtceu.api.machine.MetaMachine

internal object ModuleConnectionLifecycle {

    fun <H : IModularMachineHost<H>, M> connect(module: M)
        where M : IModularMachineModule<H, M>, M : MetaMachine {
        if (!module.findAndConnectToHost()) module.removeFromHost(module.host)
        ModuleConnectionTicker.attach(module, module)
    }

    fun <H : IModularMachineHost<H>, M> disconnect(module: M)
        where M : IModularMachineModule<H, M>, M : MetaMachine {
        module.removeFromHost(module.host)
        ModuleConnectionTicker.stop(module)
    }
}
