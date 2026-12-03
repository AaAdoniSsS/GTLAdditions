package com.gtladd.gtladditions.config

enum class GTLAddMachineMode(val isMultiple: Boolean, val isConcurrent: Boolean) {
    EQUALLY_DIVIDED_MODE(true, false),
    EXTREME_MODE(false, false),
    CONCURRENT_MODE(false, true)
}
