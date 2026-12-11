package moe.https.syncthing.ui.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AutoStartTest {
    @Test
    fun normalizedSanitizesWifiBatteryScheduleAndIntermittentBounds() {
        val normalized = AutoStartCondition(
            network = NetworkRunCondition(
                wifiNames = setOf("  HomeWiFi ", "", "   ", "HomeWiFi", "Office"),
            ),
            battery = BatteryRunCondition(
                minimumPercent = 120,
                maximumPercent = -10,
            ),
            scheduleEnabled = true,
            schedules = listOf(
                ExecuteSchedule(id = 1L, type = ExecuteScheduleType.INTERVAL),
                ExecuteSchedule(
                    id = 2L,
                    type = ExecuteScheduleType.TIME_RANGE,
                    startMinuteOfDay = -5,
                    endMinuteOfDay = 2000,
                    weekDays = setOf(0, 1, 7, 8),
                ),
                ExecuteSchedule(id = 2L, type = ExecuteScheduleType.TIME_RANGE),
            ),
            intermittent = IntermittentRunCondition(
                enabled = true,
                runMinutes = 0,
                pauseMinutes = -3,
            ),
            startCronTriggers = listOf(
                CronTrigger(id = 1L, expression = " 0 8 * * * "),
                CronTrigger(id = 1L, expression = "0 9 * * *"),
            ),
        ).normalized()

        assertEquals(setOf("HomeWiFi", "Office"), normalized.network.wifiNames)
        assertEquals(0, normalized.battery.minimumPercent)
        assertEquals(100, normalized.battery.maximumPercent)
        assertTrue(normalized.scheduleEnabled)
        assertEquals(1, normalized.schedules.size)
        assertEquals(0, normalized.schedules.single().startMinuteOfDay)
        assertEquals(1439, normalized.schedules.single().endMinuteOfDay)
        assertEquals(setOf(1, 7), normalized.schedules.single().weekDays)
        assertEquals(1, normalized.intermittent.runMinutes)
        assertEquals(1, normalized.intermittent.pauseMinutes)
        assertEquals(listOf(CronTrigger(id = 1L, expression = "0 8 * * *")), normalized.startCronTriggers)
    }

    @Test
    fun cronExpressionParsesAndMatchesStandardSyntax() {
        val expr = assertNotNull(CronExpression.parse("*/15 8-10 15 * 7"))
        // Matches Sunday (dayOfWeek = 0 or 7) via OR semantics with dayOfMonth.
        assertTrue(expr.matches(minute = 30, hour = 9, dayOfMonth = 2, month = 6, dayOfWeek = 0))
        assertTrue(expr.matches(minute = 0, hour = 8, dayOfMonth = 15, month = 1, dayOfWeek = 3))
        assertFalse(expr.matches(minute = 10, hour = 9, dayOfMonth = 15, month = 1, dayOfWeek = 0))
        assertFalse(expr.matches(minute = 15, hour = 11, dayOfMonth = 15, month = 1, dayOfWeek = 0))
    }

    @Test
    fun cronExpressionRejectsInvalidSyntax() {
        assertNull(CronExpression.parse("* * * *"))
        assertNull(CronExpression.parse("60 * * * *"))
        assertNull(CronExpression.parse("*/0 * * * *"))
        assertNull(CronExpression.parse("0 10-8 * * *"))
        assertFalse(isValidCronExpression("invalid"))
    }
}
