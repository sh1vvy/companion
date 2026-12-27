package com.sh1vvy.companion.muse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import com.sh1vvy.companion.MainActivity
import com.sh1vvy.companion.R
import com.sh1vvy.companion.cards.PrefsStore
import com.sh1vvy.companion.standby.Ringer
import com.sh1vvy.companion.standby.isNight
import java.time.LocalTime

/**
 * Muse calling while nobody can see standby: a full-screen notification that lights the screen and opens the
 * ringing face, over the lock screen if need be. Where Android shows it as a banner instead (the phone is in
 * use, or full-screen alerts aren't allowed), it has Answer and Decline.
 *
 * Privacy: it says only that Muse is calling, nothing Muse said or sent. Answering always goes through the
 * screen, which is where the microphone opens; Decline never opens the app. It isn't shared with watches.
 */
internal class RingNotice(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val ringer = Ringer(context)
    private var shown: Call.Ringing? = null

    /** Call on every change of the call or of standby being on screen. */
    fun update(call: Call, standby: Boolean) {
        val ring = (call as? Call.Ringing)?.takeIf { ringsAway(call, standby) }
        if (ring === shown) return
        stop()
        ring ?: return
        shown = ring
        runCatching { manager.notify(ID, notification(ring)) }
            .onFailure { Log.w(TAG, "couldn't ring (${it.javaClass.simpleName})") }
        // The channel is silent so the chime and buzz follow Customize and the hour, as on screen.
        PrefsStore.now(context).let { ringer.start(it.ringAlert, isNight(LocalTime.now(), it)) }
    }

    fun stop() {
        if (shown == null) return
        shown = null
        ringer.stop()
        runCatching { manager.cancel(ID) }
    }

    private fun notification(ring: Call.Ringing): Notification {
        channel()
        val show = PendingIntent.getActivity(
            context, SHOW, ringIntent(context, MainActivity.ACTION_RING, ring),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val answer = PendingIntent.getActivity(
            context, ANSWER, ringIntent(context, MainActivity.ACTION_ANSWER, ring),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val decline = PendingIntent.getBroadcast(
            context, DECLINE,
            declineIntent(context, ring),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val left = (ring.until - android.os.SystemClock.uptimeMillis()).coerceAtLeast(1_000)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(context.getString(R.string.face_ringing))
            .setContentIntent(show)
            .setFullScreenIntent(show, true)
            .addAction(0, context.getString(R.string.decline), decline)
            .addAction(0, context.getString(R.string.answer), answer)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            // "Muse is calling" is all it says, so it may say it on the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setSilent(true)
            .setLocalOnly(true)
            .setShowWhen(false)
            .setTimeoutAfter(left)
            .build()
    }

    private fun channel() {
        if (manager.getNotificationChannel(CHANNEL) != null) return
        // High importance is what lets it light the screen. Sound and buzz are ours, so the channel has none.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.ring_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                description = context.getString(R.string.ring_channel_about)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    companion object {
        private const val TAG = "RingNotice"
        private const val ID = 2
        private const val CHANNEL = "ring"
        private const val SHOW = 10
        private const val ANSWER = 11
        private const val DECLINE = 12
        const val EXTRA_UNTIL = "until"

        fun ringIntent(context: Context, action: String, ring: Call.Ringing): Intent =
            Intent(context, MainActivity::class.java).setAction(action).forRing(ring)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)

        fun declineIntent(context: Context, ring: Call.Ringing): Intent =
            Intent(context, DeclineReceiver::class.java).forRing(ring)

        // PendingIntent matching includes categories but ignores extras. Keep the full deadline
        // in the identity so a retained action cannot acquire a later ring's extras.
        private fun Intent.forRing(ring: Call.Ringing): Intent =
            addCategory("com.sh1vvy.companion.ring.${ring.until}").putExtra(EXTRA_UNTIL, ring.until)
    }
}

/** Decline in the notification. Not exported: only our own notification can send it. */
class DeclineReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val until = intent.getLongExtra(RingNotice.EXTRA_UNTIL, -1)
        if (until >= 0) Muse.get(context).declineRing(until)
    }
}
