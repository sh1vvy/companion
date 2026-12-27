package com.sh1vvy.companion

import com.sh1vvy.companion.muse.CallCamera
import com.sh1vvy.companion.muse.CallCamera.State
import com.sh1vvy.companion.muse.CameraTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class CallCameraTest {
    private class Track : CameraTrack {
        lateinit var live: () -> Unit
        lateinit var fail: () -> Unit
        var closed = 0
        override fun start(live: () -> Unit, failed: () -> Unit) {
            this.live = live
            fail = failed
        }
        override fun close() { closed++ }
    }

    private val tracks = mutableListOf<Track>()
    private val camera = CallCamera { Track().also(tracks::add) }

    @Test fun requiresForegroundAndPermission() {
        camera.enable(false, true)
        camera.enable(true, false)
        assertEquals(State.Off, camera.status.value)
        assertEquals(0, tracks.size)
    }

    @Test fun offWhileOpeningRejectsLateCallbacksAcrossReactivation() {
        camera.enable(true, true)
        val first = tracks.single()
        assertEquals(State.Opening, camera.status.value)
        camera.off()
        assertEquals(1, first.closed)
        first.live()
        assertEquals(State.Off, camera.status.value)
        camera.enable(true, true)
        first.fail()
        assertEquals(State.Opening, camera.status.value)
        tracks.last().live()
        assertEquals(State.Live, camera.status.value)
        camera.off()
        assertEquals(State.Off, camera.status.value)
        assertEquals(1, tracks.last().closed)
    }

    @Test fun endIsPermanentAndIdempotent() {
        camera.enable(true, true)
        tracks.single().live()
        camera.end()
        camera.end()
        camera.enable(true, true)
        assertEquals(1, tracks.single().closed)
        assertEquals(State.Off, camera.status.value)
    }

    @Test fun failureReleasesCapture() {
        camera.enable(true, true)
        tracks.single().fail()
        assertEquals(State.Failed, camera.status.value)
        assertEquals(1, tracks.single().closed)
    }
}
