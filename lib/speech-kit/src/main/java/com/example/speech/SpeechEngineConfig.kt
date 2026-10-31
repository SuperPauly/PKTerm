package com.example.speech

import kotlin.math.max
import kotlin.math.min

/**
 * Hardware acceleration delegates supported by LiteRT on Android.
 */
enum class AccelerationMode(val id: String, val displayName: String) {
    AUTO("auto", "Auto (Best Available Delegate)"),
    CPU_XNNPACK("xnnpack", "CPU (ARM64 XNNPACK Vectorized)"),
    GPU("gpu", "GPU (OpenCL / Vulkan Acceleration)"),
    NPU_NNAPI("nnapi", "NPU / NNAPI (Tensor TPU / Hexagon)");

    companion object {
        fun fromId(id: String): AccelerationMode {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
        }
    }
}

/**
 * CPU Core scheduling and thread pool configuration for LiteRT inference.
 */
enum class CpuCorePreference(val id: String, val displayName: String, val threadCount: Int) {
    AUTO("auto", "Auto (Optimal 4-Core Bounded)", 0),
    SINGLE("1", "1 Core (Power Saver / Background)", 1),
    DUAL("2", "2 Cores (Balanced)", 2),
    QUAD("4", "4 Cores (High Performance / Pixel 8 Pro)", 4);

    companion object {
        fun fromId(id: String): CpuCorePreference {
            return entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: AUTO
        }
    }
}

/**
 * Runtime configuration for on-device LiteRT speech models.
 */
data class SpeechEngineConfig(
    val accelerationMode: AccelerationMode = AccelerationMode.AUTO,
    val corePreference: CpuCorePreference = CpuCorePreference.AUTO,
    val enablePcecPunctuation: Boolean = true,
    val streamingCommitFrames: Int = 16 // 16 frames = 1.28s low latency
) {
    /**
     * Resolves the actual thread count to pass to LiteRT Interpreter.Options.setNumThreads().
     * On Pixel 8 Pro (Tensor G3: 1x X3 + 4x A715 + 4x A510), caps at 4 to prevent
     * straggler-thread delays and thermal throttling on the A510 little cores.
     */
    val effectiveNumThreads: Int
        get() = when (corePreference) {
            CpuCorePreference.SINGLE -> 1
            CpuCorePreference.DUAL -> 2
            CpuCorePreference.QUAD -> 4
            CpuCorePreference.AUTO -> {
                val available = Runtime.getRuntime().availableProcessors()
                min(4, max(1, available / 2))
            }
        }
}
