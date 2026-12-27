package com.sh1vvy.companion.muse

/** Who wants the link up. It stays up while anyone does: the screen, or the service that outlives it. */
enum class Holder { Screen, Service }

class Holders {
    private val now = mutableSetOf<Holder>()

    /** True if this was the first holder, so the link should start. */
    @Synchronized fun hold(who: Holder): Boolean = now.isEmpty().also { now += who }

    /** True if this was the last holder, so the link should stop. */
    @Synchronized fun release(who: Holder): Boolean = (now.remove(who) && now.isEmpty())

    val any: Boolean @Synchronized get() = now.isNotEmpty()
}

/**
 * Waits between attempts to bring the link back after the SDK's own loop has given up (it retries network drops
 * itself; this is for when it stops altogether). Doubles from [first] to [longest], and starts over once a link
 * has actually been made, so one bad night never leaves it waiting minutes the next time.
 */
class Backoff(private val first: Long = 2_000, private val longest: Long = 5 * 60_000) {
    private var next = first

    @Synchronized fun next(): Long = next.also { next = (next * 2).coerceAtMost(longest) }

    @Synchronized fun reset() { next = first }
}

/** What to do when a link ends. */
sealed interface AfterLink {
    data object Stop : AfterLink
    data object Unpaired : AfterLink
    data class Retry(val inMs: Long) : AfterLink
}

/** [end] is what `companion_link.connect` returned, or "error" if it threw. */
fun afterLink(end: String, wanted: Boolean, paired: Boolean, backoff: Backoff): AfterLink = when {
    end == "unpaired" || !paired -> AfterLink.Unpaired
    !wanted -> AfterLink.Stop
    else -> AfterLink.Retry(backoff.next())
}

/** The service only makes sense once there's a Muse to stay connected to. */
fun keepsService(link: Link): Boolean = link != Link.Unpaired

/**
 * When the default network should cut a wait between attempts short. A new network says so at once, as before;
 * it says so again the moment it becomes usable, since Android reports a network before it's validated (a Wi-Fi to
 * mobile switch) and an unblocked one (this ROM's per-app network switch, Data Saver) without a new network at all.
 * Nothing else nudges, so signal-strength changes can't hammer Muse with reconnects.
 */
class NetworkWatch {
    private var current: Long? = null
    private var validated = false
    private var blocked = false
    private val usable get() = validated && !blocked

    /** A new default network. Always worth one more try. */
    @Synchronized fun available(network: Long): Boolean {
        current = network
        validated = false
        blocked = false
        return true
    }

    @Synchronized fun validated(network: Long, now: Boolean): Boolean = change(network) { validated = now }

    @Synchronized fun blocked(network: Long, now: Boolean): Boolean = change(network) { blocked = now }

    @Synchronized fun lost(network: Long) {
        if (network == current) current = null
    }

    private inline fun change(network: Long, set: () -> Unit): Boolean {
        if (network != current) return false
        val was = usable
        set()
        return usable && !was
    }
}
