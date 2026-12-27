package com.sh1vvy.companion.muse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.sh1vvy.companion.MainActivity
import com.sh1vvy.companion.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps Muse's link up while the app is behind something else or the screen is off. The screen holds the link
 * too, so if this can't start, the app behaves as it did before: connected while it's in front.
 *
 * It never listens: calls still end when the screen goes. Its only sign is one quiet line in the shade, and,
 * if shivvy allowed it, Muse ringing while standby isn't on screen ([RingNotice]).
 */
class LinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val muse by lazy { Muse.get(this) }
    private var shown: Link? = null
    private var holding = false
    private var notice: RingNotice? = null

    private val watch = NetworkWatch()
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = nudge(watch.available(network.networkHandle))
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) =
            nudge(watch.validated(network.networkHandle, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)))
        // Android 10 and newer. Unblocking never calls onAvailable again.
        override fun onBlockedStatusChanged(network: Network, blocked: Boolean) =
            nudge(watch.blocked(network.networkHandle, blocked))
        override fun onLost(network: Network) = watch.lost(network.networkHandle)

        private fun nudge(now: Boolean) { if (now) muse.retryNow() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every start, a restart after the system stopped us included, must go to the foreground in seconds.
        if (!goForeground(muse.link.value)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!holding) {
            holding = true
            muse.hold(Holder.Service)
            runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network) }
            scope.launch {
                muse.link.collect { link ->
                    if (!keepsService(link)) stopSelf() else show(link)
                }
            }
            scope.launch {
                combine(muse.call, muse.standbyShown, ::Pair).collect { (call, standby) ->
                    if (ringsAway(call, standby)) {
                        (notice ?: RingNotice(this@LinkService).also { notice = it }).update(call, standby)
                    } else {
                        notice?.update(call, standby)
                    }
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        notice?.stop()
        if (holding) {
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) }
            muse.release(Holder.Service)
        }
        super.onDestroy()
    }

    private fun goForeground(link: Link): Boolean = try {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, ID, notification(link), type)
        shown = link
        true
    } catch (e: RuntimeException) {
        // ForegroundServiceStartNotAllowedException (started from the background) or SecurityException (a
        // missing prerequisite permission). Class names only.
        Log.w(TAG, "couldn't stay in the foreground (${e.javaClass.simpleName})")
        false
    }

    private fun show(link: Link) {
        if (link == shown) return
        shown = link
        getSystemService(NotificationManager::class.java).notify(ID, notification(link))
    }

    private fun notification(link: Link): Notification {
        channel()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(if (link == Link.Connected) R.string.link_with_muse else R.string.link_finding))
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setLocalOnly(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun channel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        // Minimum importance: folded away in the shade, no status bar icon to burn in, never a sound.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.link_channel), NotificationManager.IMPORTANCE_MIN).apply {
                description = getString(R.string.link_channel_about)
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                setSound(null, null)
            },
        )
    }

    companion object {
        private const val TAG = "LinkService"
        private const val ID = 1
        private const val CHANNEL = "link"

        /** Only from the foreground: Android doesn't let a foreground service start from the background. */
        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, LinkService::class.java)) }
                .onFailure { Log.w(TAG, "couldn't start (${it.javaClass.simpleName})") }
        }
    }
}
