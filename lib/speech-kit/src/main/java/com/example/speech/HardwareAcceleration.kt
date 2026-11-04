package com.example.speech

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

object HardwareAcceleration {
    private const val TAG = "HardwareAcceleration"

    /**
     * Constructs LiteRT Interpreter Options with the chosen acceleration tier and thread pool.
     */
    fun createInterpreterOptions(config: SpeechEngineConfig): Interpreter.Options {
        val options = Interpreter.Options()
        val numThreads = config.effectiveNumThreads

        when (config.accelerationMode) {
            AccelerationMode.CPU_XNNPACK -> {
                Log.i(TAG, "Configuring ARM64 XNNPACK CPU Delegate with $numThreads worker threads.")
                options.setNumThreads(numThreads)
                options.setUseXNNPACK(true)
            }

            AccelerationMode.GPU -> {
                try {
                    Log.i(TAG, "Attempting GPU Delegate initialization (OpenCL/Vulkan)...")
                    val gpuDelegate = GpuDelegate()
                    options.addDelegate(gpuDelegate)
                } catch (t: Throwable) {
                    Log.w(
                        TAG,
                        "GPU delegate unavailable or incompatible with multi-sig model; falling back to XNNPACK CPU ($numThreads threads)",
                        t
                    )
                    options.setNumThreads(numThreads)
                    options.setUseXNNPACK(true)
                }
            }

            AccelerationMode.NPU_NNAPI -> {
                try {
                    Log.i(TAG, "Attempting NNAPI Delegate initialization for on-device NPU/TPU...")
                    val nnApiDelegate = NnApiDelegate()
                    options.addDelegate(nnApiDelegate)
                } catch (t: Throwable) {
                    Log.w(TAG, "NNAPI delegate failed; falling back to XNNPACK CPU ($numThreads threads)", t)
                    options.setNumThreads(numThreads)
                    options.setUseXNNPACK(true)
                }
            }

            AccelerationMode.AUTO -> {
                // For dynamic Int8 multi-signature models with stateful KV caches,
                // ARM64 XNNPACK with optimized 4-core thread pool provides the lowest latency,
                // zero shader compile delay, and bit-exact consistency on Tensor G3 / Snapdragon.
                Log.i(TAG, "Auto Acceleration: Selected ARM64 XNNPACK CPU with $numThreads threads.")
                options.setNumThreads(numThreads)
                options.setUseXNNPACK(true)
            }
        }

        return options
    }

    /**
     * Directly memory-maps an uncompressed model asset file descriptor.
     */
    fun loadMappedAsset(context: Context, assetName: String): ByteBuffer {
        context.assets.openFd(assetName).use { fileDescriptor ->
            FileInputStream(fileDescriptor.fileDescriptor).use { inputStream ->
                val fileChannel = inputStream.channel
                val startOffset = fileDescriptor.startOffset
                val declaredLength = fileDescriptor.declaredLength
                return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
            }
        }
    }
}
