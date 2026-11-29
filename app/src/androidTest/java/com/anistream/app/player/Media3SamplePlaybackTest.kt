package com.anistream.app.player

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.anistream.app.player.engine.Media3PlaybackEngine
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Real playback, not a mock: a freely licensed sample MP4 (see
 * `androidTest/assets/ATTRIBUTION.md`) is handed to the production
 * [Media3PlaybackEngine] and ExoPlayer must decode it.
 *
 * ExoPlayer is single-threaded, so every player call is made on the main looper
 * through `runOnMainSync`; the test thread only reads the engine's state flow.
 *
 * Requires a connected device or emulator:
 * `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class Media3SamplePlaybackTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private var engine: Media3PlaybackEngine? = null

    @After
    fun tearDown() {
        val playback = engine ?: return
        instrumentation.runOnMainSync { playback.release() }
        engine = null
    }

    @Test
    fun sampleMp4DecodesAndAdvancesPlayback() {
        // The clip ships in the instrumentation APK, not the app; copy it into
        // the app cache and play it as an ordinary file.
        val video = File(instrumentation.targetContext.cacheDir, "authorized-sample.mp4")
        instrumentation.context.assets.open("sample.mp4").use { input ->
            video.outputStream().use { output -> input.copyTo(output) }
        }
        assertTrue("sample asset was not copied", video.length() > 0L)

        // ExoPlayer binds to the looper it is created on, so create it on main.
        val created = AtomicReference<Media3PlaybackEngine>()
        instrumentation.runOnMainSync {
            created.set(Media3PlaybackEngine(instrumentation.targetContext))
        }
        val playback = created.get()
        engine = playback

        val ready = CountDownLatch(1)
        val advanced = CountDownLatch(1)
        val failure = AtomicReference<String?>(null)

        val observer = Thread {
            var startedAt = 0L
            var startedPosition = 0L
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val state = playback.state.value
                    state.error?.let { message ->
                        failure.compareAndSet(null, message)
                        ready.countDown()
                        advanced.countDown()
                    }
                    if (state.isReady && state.durationMs > 0L) ready.countDown()
                    if (state.isPlaying && startedAt == 0L) {
                        startedAt = System.currentTimeMillis()
                        startedPosition = state.positionMs
                    }
                    if (startedAt != 0L && state.positionMs > startedPosition + 400L) {
                        advanced.countDown()
                    }
                    Thread.sleep(100)
                }
            } catch (_: InterruptedException) {
                // The test finished; fall through.
            }
        }
        observer.start()

        try {
            instrumentation.runOnMainSync {
                playback.prepare(
                    url = Uri.fromFile(video).toString(),
                    startPositionMs = 0L,
                    headers = emptyMap(),
                    mimeType = "video/mp4"
                )
            }

            assertTrue(
                "Media3 did not reach a ready state: ${failure.get() ?: "timeout"}",
                ready.await(30, TimeUnit.SECONDS)
            )
            assertNull("Player reported an error instead of playing", failure.get())
            assertTrue(
                "Reported duration should be a real video duration",
                playback.state.value.durationMs > 1_000L
            )
            assertTrue(
                "Playback position did not advance",
                advanced.await(20, TimeUnit.SECONDS)
            )
            assertTrue("Player should be playing", playback.state.value.isPlaying)

            instrumentation.runOnMainSync { playback.pause() }
            Thread.sleep(400)
            assertFalse("pause did not stop playback", playback.state.value.isPlaying)
        } finally {
            observer.interrupt()
            instrumentation.runOnMainSync { playback.release() }
            engine = null
        }
    }
}
