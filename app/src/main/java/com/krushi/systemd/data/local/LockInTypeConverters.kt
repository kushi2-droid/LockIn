package com.krushi.systemd.data.local

import androidx.room.TypeConverter
import com.krushi.systemd.data.model.RuleMode

class LockInTypeConverters {
    @TypeConverter
    fun fromRuleMode(mode: RuleMode): String = mode.name

    @TypeConverter
    fun toRuleMode(value: String): RuleMode =
        RuleMode.entries.firstOrNull { it.name == value } ?: RuleMode.BLACKLIST
}
