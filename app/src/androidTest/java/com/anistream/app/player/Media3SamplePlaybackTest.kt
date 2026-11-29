package com.anistream.app.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.anistream.app.player.engine.Media3PlaybackEngine
import com.anistream.app.player.state.PlaybackEngineState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Real playback, not a mock: a freely licensed sample MP4 (see
 * `androidTest/assets/ATTRIBUTION.md`) is handed to the production
 * [Media3PlaybackEngine] and ExoPlayer must decode it.
 *
 * Requires a connected device or emulator:
 * `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class Media3SamplePlaybackTest {

    private var engine: Media3PlaybackEngine? = null

    @After
    fun tearDown() {
        engine?.release()
    }

    @Test
    fun sampleMp4DecodesAndAdvancesPlayback() = runBlocking(Dispatchers.Main) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val video = File(
            instrumentation.targetContext.cacheDir,
            "authorized-sample.mp4"
        )
        if (!video.exists() || video.length() == 0L) {
            instrumentation.context.assets.open("sample.mp4").use { input ->
                video.outputStream().use { output -> input.copyTo(output) }
            }
        }
        assertTrue("sample asset was not copied", video.length() > 0L)

        val playback = Media3PlaybackEngine(instrumentation.targetContext)
        engine = playback

        val ready = CountDownLatch(1)
        val positionAdvanced = CountDownLatch(1)
        var failure: String? = null
        var startPosition = 0L
        var startAt = 0L

        val watcher = launch(Dispatchers.Main) {
            playback.state.collect { state: PlaybackEngineState ->
                state.error?.let { message ->
                    if (failure == null) failure = message
                    ready.countDown()
                    positionAdvanced.countDown()
                    return@collect
                }
                if (state.isReady && state.durationMs > 0L) ready.countDown()
                if (state.isPlaying && startAt == 0L) {
                    startAt = System.currentTimeMillis()
                    startPosition = state.positionMs
                }
                if (startAt != 0L && state.positionMs > startPosition + 400L) {
                    positionAdvanced.countDown()
                }
            }
        }

        playback.prepare(
            url = video.toURI().toString(),
            startPositionMs = 0L,
            headers = emptyMap(),
            mimeType = "video/mp4"
        )

        assertTrue(
            "Media3 did not reach a ready state: ${failure ?: "timeout"}",
            ready.await(30, TimeUnit.SECONDS)
        )
        assertNull(failure)
        assertTrue(
            "Reported duration should be a real video duration",
            playback.state.value.durationMs > 1_000L
        )
        assertTrue(
            "Playback position did not advance",
            positionAdvanced.await(20, TimeUnit.SECONDS)
        )
        assertTrue(playback.state.value.isPlaying)

        playback.pause()
        delay(200)
        assertTrue(!playback.state.value.isPlaying)

        watcher.cancel()
        withContext(Dispatchers.Main) { playback.release() }
        engine = null
    }
}
