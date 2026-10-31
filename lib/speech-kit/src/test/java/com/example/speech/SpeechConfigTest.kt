package com.example.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpeechConfigTest {

    @Test
    fun testCorePreferenceThreadCounts() {
        val configSingle = SpeechEngineConfig(corePreference = CpuCorePreference.SINGLE)
        assertEquals(1, configSingle.effectiveNumThreads)

        val configDual = SpeechEngineConfig(corePreference = CpuCorePreference.DUAL)
        assertEquals(2, configDual.effectiveNumThreads)

        val configQuad = SpeechEngineConfig(corePreference = CpuCorePreference.QUAD)
        assertEquals(4, configQuad.effectiveNumThreads)
    }

    @Test
    fun testAutoAccelerationDefaults() {
        val config = SpeechEngineConfig()
        assertEquals(AccelerationMode.AUTO, config.accelerationMode)
        assertEquals(CpuCorePreference.AUTO, config.corePreference)
        assert(config.effectiveNumThreads in 1..4)
    }

    @Test
    fun testEnumParsing() {
        assertEquals(AccelerationMode.CPU_XNNPACK, AccelerationMode.fromId("xnnpack"))
        assertEquals(AccelerationMode.GPU, AccelerationMode.fromId("gpu"))
        assertEquals(AccelerationMode.NPU_NNAPI, AccelerationMode.fromId("nnapi"))
        assertEquals(AccelerationMode.AUTO, AccelerationMode.fromId("unknown"))

        assertEquals(CpuCorePreference.SINGLE, CpuCorePreference.fromId("1"))
        assertEquals(CpuCorePreference.DUAL, CpuCorePreference.fromId("2"))
        assertEquals(CpuCorePreference.QUAD, CpuCorePreference.fromId("4"))
        assertEquals(CpuCorePreference.AUTO, CpuCorePreference.fromId("auto"))
    }

    @Test
    fun speechKitCreatesSharedAudioHelpersWithoutLoadingModels() {
        val kit = SpeechKit.create(ApplicationProvider.getApplicationContext<Context>())

        val recorder = kit.createMicrophoneRecorder()
        assertEquals(Asr4AllRecognizer.SAMPLE_RATE, recorder.sampleRate)
        assertEquals(MicrophoneStreamRecorder.DEFAULT_CHUNK_SAMPLES, recorder.chunkSamples)
        assertSame(kit.createAudioPlayer(), kit.createAudioPlayer())

        kit.close()
    }
}
