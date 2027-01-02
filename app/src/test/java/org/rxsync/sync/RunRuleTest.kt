package org.rxsync.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Условия запуска: зарядка, порог заряда, экономия трафика. */
class RunRuleTest {

    private fun block(
        chargeOnly: Boolean = false,
        charging: Boolean = false,
        minLevel: Int = 0,
        level: Int = 50,
        dataRule: Boolean = false,
        dataSaver: Boolean = false,
        metered: Boolean = false
    ) = RunRule.block(chargeOnly, charging, minLevel, level, dataRule, dataSaver, metered)

    @Test
    fun charge_only_blocks_when_not_charging() {
        assertEquals(RunRule.Block.CHARGE, block(chargeOnly = true, charging = false))
        assertNull(block(chargeOnly = true, charging = true))
        assertNull(block(chargeOnly = false, charging = false))
    }

    @Test
    fun battery_level_checks_threshold() {
        assertEquals(RunRule.Block.BATTERY, block(minLevel = 30, level = 29))
        assertNull(block(minLevel = 30, level = 30))
        assertNull(block(minLevel = 30, level = 90))
        assertNull(block(minLevel = 0, level = 5))
        // Неизвестный уровень не блокирует запуск.
        assertNull(block(minLevel = 30, level = -1))
    }

    @Test
    fun data_saver_rule_blocks_saver_and_metered() {
        assertEquals(RunRule.Block.DATA_SAVER, block(dataRule = true, dataSaver = true))
        assertEquals(RunRule.Block.METERED, block(dataRule = true, metered = true))
        assertNull(block(dataRule = true))
        assertNull(block(dataRule = false, dataSaver = true, metered = true))
    }

    @Test
    fun charge_checked_before_battery_and_traffic() {
        assertEquals(
            RunRule.Block.CHARGE,
            block(chargeOnly = true, charging = false, minLevel = 90, level = 10, dataRule = true, dataSaver = true)
        )
        assertEquals(
            RunRule.Block.BATTERY,
            block(chargeOnly = true, charging = true, minLevel = 90, level = 10, dataRule = true, dataSaver = true)
        )
    }
}
