package com.example.ui.terminal

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TerminalSoundPlayerTest {

    private class FakeAudioTrackRegistry(
        private val writeResult: Boolean = true,
        private val throwOnWrite: Boolean = false
    ) {
        var createdCount = 0
            private set
        var playedCount = 0
            private set
        var releasedCount = 0
            private set
        var activeCount = 0
            private set
        var maxConcurrentActive = 0
            private set

        fun create(sampleRate: Int, pcmSize: Int): PcmAudioTrack {
            assertTrue(sampleRate > 0)
            assertTrue(pcmSize > 0)
            createdCount += 1
            return object : PcmAudioTrack {
                private var released = false

                override fun writeAndPlay(pcm: ShortArray): Boolean {
                    if (throwOnWrite) {
                        error("Simulated AudioTrack hardware failure")
                    }
                    if (writeResult) {
                        playedCount += 1
                        activeCount += 1
                        if (activeCount > maxConcurrentActive) {
                            maxConcurrentActive = activeCount
                        }
                    }
                    return writeResult
                }

                override fun stopAndRelease() {
                    if (!released) {
                        released = true
                        releasedCount += 1
                        if (activeCount > 0) {
                            activeCount -= 1
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `rapid bell burst is coalesced without blocking dispatcher or leaking jobs`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playerScope = TestScope(dispatcher)
        val tracks = FakeAudioTrackRegistry()
        val controller = TerminalSoundController(
            scope = playerScope,
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            bellCoalesceWindowMs = 80L,
            clockMs = { testScheduler.currentTime },
            trackFactory = tracks::create
        )

        repeat(50) {
            controller.playBellToneAsync(frequencyHz = 880, durationMs = 120)
        }
        runCurrent()

        assertEquals(1, tracks.createdCount)
        assertEquals(1, tracks.playedCount)
        assertEquals(1, tracks.activeCount)

        // Prove the dispatcher is NOT blocked while the bell tone is waiting to finish.
        var concurrentWorkRan = false
        val probeJob = launch(dispatcher) {
            concurrentWorkRan = true
        }
        runCurrent()
        assertTrue("Dispatcher must remain non-blocking during bell playback", concurrentWorkRan)
        assertTrue(probeJob.isCompleted)
        assertEquals(1, tracks.activeCount)

        advanceUntilIdle()

        assertEquals(1, tracks.createdCount)
        assertEquals(1, tracks.releasedCount)
        assertEquals(0, tracks.activeCount)
        assertEquals(1, tracks.maxConcurrentActive)
        assertNull(controller.activePlaybackJob)
    }

    @Test
    fun `subsequent bell after coalesce window cancels previous playback and releases track`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playerScope = TestScope(dispatcher)
        val tracks = FakeAudioTrackRegistry()
        val controller = TerminalSoundController(
            scope = playerScope,
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            bellCoalesceWindowMs = 80L,
            clockMs = { testScheduler.currentTime },
            trackFactory = tracks::create
        )

        controller.playBellToneAsync(frequencyHz = 880, durationMs = 120)
        runCurrent()
        assertEquals(1, tracks.createdCount)
        assertEquals(1, tracks.activeCount)

        // Advance past coalesce window (80ms) but before playback + tail completes (160ms).
        advanceTimeBy(90L)
        runCurrent()
        assertEquals(1, tracks.activeCount)

        controller.playBellToneAsync(frequencyHz = 1000, durationMs = 120)
        runCurrent()

        assertEquals(2, tracks.createdCount)
        assertEquals(1, tracks.releasedCount)
        assertEquals(1, tracks.activeCount)

        advanceUntilIdle()

        assertEquals(2, tracks.releasedCount)
        assertEquals(0, tracks.activeCount)
        assertNull(controller.activePlaybackJob)
    }

    @Test
    fun `cancelling active playback releases AudioTrack and propagates cancellation`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val tracks = FakeAudioTrackRegistry()
        val controller = TerminalSoundController(
            scope = this,
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            clockMs = { testScheduler.currentTime },
            trackFactory = tracks::create
        )

        val pcm = TerminalSoundPlayer.synthesizeBellPcm(880.0, 120)
        val playbackJob = launch(dispatcher) {
            controller.playPcm(pcm)
        }
        runCurrent()
        assertEquals(1, tracks.activeCount)
        assertEquals(0, tracks.releasedCount)

        playbackJob.cancel()
        advanceUntilIdle()

        assertTrue("CancellationException must not be swallowed", playbackJob.isCancelled)
        assertEquals(1, tracks.releasedCount)
        assertEquals(0, tracks.activeCount)
    }

    @Test
    fun `cancelling player scope deterministically cleans up in-flight AudioTrack`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playerScope = TestScope(dispatcher)
        val tracks = FakeAudioTrackRegistry()
        val controller = TerminalSoundController(
            scope = playerScope,
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            clockMs = { testScheduler.currentTime },
            trackFactory = tracks::create
        )

        controller.playNotificationChimeAsync()
        runCurrent()
        assertEquals(1, tracks.activeCount)

        playerScope.cancel()
        advanceUntilIdle()

        assertEquals(1, tracks.releasedCount)
        assertEquals(0, tracks.activeCount)
        assertNull(controller.activePlaybackJob)
    }

    @Test
    fun `write failure and hardware exceptions still release AudioTrack cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val failedWriteTracks = FakeAudioTrackRegistry(writeResult = false)
        val failedWriteController = TerminalSoundController(
            scope = TestScope(dispatcher),
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            clockMs = { testScheduler.currentTime },
            trackFactory = failedWriteTracks::create
        )

        failedWriteController.playBellToneAsync()
        advanceUntilIdle()
        assertEquals(1, failedWriteTracks.createdCount)
        assertEquals(0, failedWriteTracks.playedCount)
        assertEquals(1, failedWriteTracks.releasedCount)
        assertNull(failedWriteController.activePlaybackJob)

        val throwingTracks = FakeAudioTrackRegistry(throwOnWrite = true)
        val throwingController = TerminalSoundController(
            scope = TestScope(dispatcher),
            synthesisDispatcher = dispatcher,
            ioDispatcher = dispatcher,
            clockMs = { testScheduler.currentTime },
            trackFactory = throwingTracks::create
        )

        throwingController.playBellToneAsync()
        advanceUntilIdle()
        assertEquals(1, throwingTracks.createdCount)
        assertEquals(1, throwingTracks.releasedCount)
        assertNull(throwingController.activePlaybackJob)
    }

    @Test
    fun `synthesizeBellPcm generates expected sample count and non-silent audio`() {
        val pcm = TerminalSoundPlayer.synthesizeBellPcm(frequencyHz = 880.0, durationMs = 120)
        assertEquals((TerminalSoundController.SAMPLE_RATE * 120) / 1000, pcm.size)
        assertTrue(pcm.any { it.toInt() != 0 })
    }
}
