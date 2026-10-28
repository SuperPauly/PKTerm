package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class MacroStepType {
    SEND_TEXT,
    PRESS_KEY,
    DELAY,
    CTRL_COMBO
}

data class MacroStep(
    val type: MacroStepType,
    val payload: String = "",
    val keyCode: Int = 0,
    val delayMs: Long = 200L
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("type", type.name)
            put("payload", payload)
            put("keyCode", keyCode)
            put("delayMs", delayMs)
        }
    }

    companion object {
        fun fromJson(json: JSONObject): MacroStep {
            return MacroStep(
                type = MacroStepType.valueOf(json.optString("type", MacroStepType.SEND_TEXT.name)),
                payload = json.optString("payload", ""),
                keyCode = json.optInt("keyCode", 0),
                delayMs = json.optLong("delayMs", 200L)
            )
        }
    }
}

@Entity(tableName = "ssh_macros")
data class MacroEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val shortcutLabel: String,
    val stepsJson: String,
    val colorHex: String = "#38BDF8",
    val addedToKeybar: Boolean = true,
    val allowRemoteTrigger: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun parseSteps(): List<MacroStep> {
        val list = mutableListOf<MacroStep>()
        if (stepsJson.isBlank()) return list
        try {
            val array = JSONArray(stepsJson)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(MacroStep.fromJson(obj))
            }
        } catch (e: Exception) {
            // Fallback: single command text if simple string
            list.add(MacroStep(MacroStepType.SEND_TEXT, stepsJson))
            list.add(MacroStep(MacroStepType.PRESS_KEY, keyCode = 13)) // Enter
        }
        return list
    }

    companion object {
        fun createWithSteps(
            name: String,
            shortcutLabel: String,
            steps: List<MacroStep>,
            colorHex: String = "#38BDF8",
            addedToKeybar: Boolean = true
        ): MacroEntity {
            val array = JSONArray()
            for (step in steps) {
                array.put(step.toJson())
            }
            return MacroEntity(
                name = name,
                shortcutLabel = shortcutLabel.ifEmpty { name.take(5).uppercase() },
                stepsJson = array.toString(),
                colorHex = colorHex,
                addedToKeybar = addedToKeybar
            )
        }

        fun createSimpleCommand(
            name: String,
            command: String,
            shortcutLabel: String = "",
            colorHex: String = "#38BDF8"
        ): MacroEntity {
            val steps = listOf(
                MacroStep(MacroStepType.SEND_TEXT, command),
                MacroStep(MacroStepType.PRESS_KEY, keyCode = 13) // Enter
            )
            return createWithSteps(name, shortcutLabel, steps, colorHex)
        }
    }
}
