package com.gtladd.gtladditions.api.machine

import com.gtladd.gtladditions.config.GTLAddMachineMode

interface IGTLAddMachine {
    var limitedDuration: Int
        get() = 5
        set(duration) {}

    var addMode: GTLAddMachineMode
        get() = GTLAddMachineMode.EQUALLY_DIVIDED_MODE
        set(mode) {}

    var isMultipleMode: Boolean
        get() = addMode == GTLAddMachineMode.EQUALLY_DIVIDED_MODE
        set(mode) {
            addMode = if (mode) GTLAddMachineMode.EQUALLY_DIVIDED_MODE else GTLAddMachineMode.EXTREME_MODE
        }

    fun useModes(): Boolean {
        return true
    }
}
