package com.sh1vvy.companion

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.sh1vvy.companion.muse.Holder
import com.sh1vvy.companion.muse.LinkService
import com.sh1vvy.companion.muse.Muse
import com.sh1vvy.companion.muse.RingNotice
import com.sh1vvy.companion.muse.keepsService
import com.sh1vvy.companion.muse.sameRing
import com.sh1vvy.companion.muse.showsOverLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.sh1vvy.companion.muse.ConnectScreen
import com.sh1vvy.companion.standby.StandbyScreen

class MainActivity : ComponentActivity() {
    /** Opened by Muse ringing while away, so it may show over the lock screen until that ring or call is over. */
    private val fromRing = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        super.onCreate(savedInstanceState)
        // Standby is the whole point: the phone never sleeps while this is in front, plugged in or not.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // enableEdgeToEdge handles cutouts on newer Android versions.
        if (Build.VERSION.SDK_INT in Build.VERSION_CODES.P..Build.VERSION_CODES.Q) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val muse = Muse.get(this)
        setContent { HearthTheme {
            var connecting by rememberSaveable { mutableStateOf(false) }
            // Replace immediately so a fading screen can never handle taps or keep a second face ticking.
            val entry = remember(connecting) { Animatable(0f) }
            LaunchedEffect(entry) { entry.animateTo(1f, tween(240)) }
            Box(Modifier.graphicsLayer {
                alpha = entry.value
                scaleX = 0.98f + 0.02f * entry.value
                scaleY = scaleX
            }) {
                if (connecting) ConnectScreen(muse) { connecting = false }
                else StandbyScreen(muse) { connecting = true }
            }
        } }
        // Once there's a Muse to keep, the service keeps it while we're behind something or the screen is off. It
        // can only be started from here, while we're in front: on every start, and as soon as pairing finishes.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                muse.link.map(::keepsService).distinctUntilChanged().filter { it }
                    .collect { LinkService.start(this@MainActivity) }
            }
        }
        // Never left showing over the lock: only the ring and its call, then the lock is back.
        lifecycleScope.launch {
            var was = false
            combine(fromRing, muse.call, ::showsOverLock).distinctUntilChanged().collect { over ->
                overLock(over)
                // Spent once its ring or call is over, so a later call opened another way stays behind the lock.
                if (was && !over) fromRing.value = false
                was = over
            }
        }
        if (savedInstanceState == null) ringing(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        ringing(intent)
    }

    private fun ringing(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != ACTION_RING && action != ACTION_ANSWER) return
        val until = intent.getLongExtra(RingNotice.EXTRA_UNTIL, -1)
        val muse = Muse.get(this)
        // Only for the ring still going: an old notification opens the app as usual.
        if (sameRing(muse.call.value, until) == null) return
        fromRing.value = true
        if (action == ACTION_ANSWER) muse.askToAnswer(until)
    }

    private fun overLock(over: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(over)
            setTurnScreenOn(over)
        } else {
            @Suppress("DEPRECATION")
            val flags = WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (over) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    // The screen holds the link as well, so it's connected while it shows even if the service can't start.
    override fun onStart() {
        super.onStart()
        Muse.get(this).hold(Holder.Screen)
    }

    override fun onStop() {
        Muse.get(this).leftScreen()   // never listens from the background; a ring may go on if allowed
        Muse.get(this).release(Holder.Screen)
        super.onStop()
    }

    companion object {
        const val ACTION_RING = "com.sh1vvy.companion.RING"
        const val ACTION_ANSWER = "com.sh1vvy.companion.ANSWER"
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) Muse.get(this).callCamera()?.off()
        // Status icons are bright and never move: the first thing that would burn in.
        if (hasFocus) WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
