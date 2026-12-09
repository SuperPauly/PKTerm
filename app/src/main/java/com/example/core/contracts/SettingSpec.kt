package com.example.core.contracts

/**
 * Pure declarative specifications for application settings.
 *
 * Each spec defines a stable [SettingKey], grouping metadata, and a validated default value
 * without coupling to Android SharedPreferences, DataStore, or Compose UI.
 */
sealed interface SettingSpec<T> {
    val key: SettingKey
    val title: String
    val description: String
    val group: String
    val defaultValue: T

    fun isValid(value: T): Boolean

    fun coerceOrDefault(value: T): T = if (isValid(value)) value else defaultValue

    data class Toggle(
        override val key: SettingKey,
        override val title: String,
        override val description: String = "",
        override val group: String = DEFAULT_GROUP,
        override val defaultValue: Boolean,
    ) : SettingSpec<Boolean> {
        init {
            require(title.isNotBlank()) { "SettingSpec.Toggle title must not be blank" }
            require(group.isNotBlank()) { "SettingSpec.Toggle group must not be blank" }
        }

        override fun isValid(value: Boolean): Boolean = true
    }

    data class ChoiceOption<T>(
        val value: T,
        val label: String,
        val description: String = "",
    ) {
        init {
            require(label.isNotBlank()) { "ChoiceOption label must not be blank" }
        }
    }

    /** Options use distinct persisted values. Enums are stored by name. */
    data class Choice<T>(
        override val key: SettingKey,
        override val title: String,
        override val description: String = "",
        override val group: String = DEFAULT_GROUP,
        val options: List<ChoiceOption<T>>,
        override val defaultValue: T,
    ) : SettingSpec<T> {
        init {
            require(title.isNotBlank()) { "SettingSpec.Choice title must not be blank" }
            require(group.isNotBlank()) { "SettingSpec.Choice group must not be blank" }
            require(options.isNotEmpty()) { "SettingSpec.Choice options must not be empty" }
            val uniqueValues = options.map { it.value }.toSet()
            require(uniqueValues.size == options.size) {
                "SettingSpec.Choice options must not contain duplicate values"
            }
            require(defaultValue in uniqueValues) {
                "SettingSpec.Choice defaultValue ($defaultValue) must be present in options"
            }
            require(options.map { settingStorageValue(it.value) }.toSet().size == options.size) {
                "SettingSpec.Choice options must have distinct persisted values"
            }
        }

        override fun isValid(value: T): Boolean = options.any { it.value == value }
    }

    data class IntSlider(
        override val key: SettingKey,
        override val title: String,
        override val description: String = "",
        override val group: String = DEFAULT_GROUP,
        val min: Int,
        val max: Int,
        val step: Int = 1,
        val unit: String = "",
        override val defaultValue: Int,
    ) : SettingSpec<Int> {
        init {
            require(title.isNotBlank()) { "SettingSpec.IntSlider title must not be blank" }
            require(group.isNotBlank()) { "SettingSpec.IntSlider group must not be blank" }
            require(min <= max) { "SettingSpec.IntSlider min ($min) must be <= max ($max)" }
            require(step > 0) { "SettingSpec.IntSlider step ($step) must be > 0" }
            require(defaultValue in min..max) {
                "SettingSpec.IntSlider defaultValue ($defaultValue) must be within $min..$max"
            }
            require((defaultValue - min) % step == 0) {
                "SettingSpec.IntSlider defaultValue ($defaultValue) must align with min ($min) and step ($step)"
            }
        }

        override fun isValid(value: Int): Boolean =
            value in min..max && (value - min) % step == 0

        fun snap(value: Int): Int {
            val clamped = value.coerceIn(min, max)
            val stepsFromMin = (clamped - min) / step
            val snapped = min + (stepsFromMin * step)
            return snapped.coerceIn(min, max)
        }
    }

    companion object {
        const val DEFAULT_GROUP: String = "General"
    }
}

internal fun settingStorageValue(value: Any?): Any = when (value) {
    is Enum<*> -> value.name
    is Boolean, is Int, is Long, is Float, is String -> value
    else -> throw IllegalArgumentException("Settings support Boolean, Int, Long, Float, String, and enum values")
}
