package com.gtladd.gtladditions.api.machine.feature

import com.gtladd.gtladditions.config.GTLAddMachineMode

interface IGTLAddMachine : IRecipeSearchProvider {
    var limitedDuration: Int
        get() = 5
        set(duration) {}

    var addMode: GTLAddMachineMode
        get() = GTLAddMachineMode.EQUALLY_DIVIDED_MODE
        set(mode) {}

    fun useModes(): Boolean {
        return true
    }
}
