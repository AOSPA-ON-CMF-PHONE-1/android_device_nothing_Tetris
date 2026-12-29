/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.smart

import org.lineageos.settings.tetris.prefs.ScheduledProfile

/** Pure schedule window evaluator (handles midnight-crossing windows like 23:00–07:00). */
object ProfileScheduleEvaluator {

    fun isMinuteInWindow(
        minuteOfDay: Int,
        startHour: Int,
        startMinute: Int,
        endHour: Int,
        endMinute: Int,
    ): Boolean {
        val start = startHour * 60 + startMinute
        val end = endHour * 60 + endMinute
        return if (start == end) {
            false
        } else if (start < end) {
            minuteOfDay in start until end
        } else {
            minuteOfDay >= start || minuteOfDay < end
        }
    }

    fun findActiveSchedule(
        schedules: List<ScheduledProfile>,
        hourOfDay: Int,
        minute: Int,
    ): ScheduledProfile? {
        val currentMinute = hourOfDay * 60 + minute
        return schedules.firstOrNull { s ->
            s.enabled && isMinuteInWindow(currentMinute, s.startHour, s.startMinute, s.endHour, s.endMinute)
        }
    }
}
