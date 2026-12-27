package com.sh1vvy.companion.muse

/**
 * Whether Muse may ring right now. On screen it always may; with the app closed or behind something only if
 * shivvy chose "Ring when I'm closed" in Customize. Either way the link must be up and the line free.
 */
fun mayRing(standby: Boolean, ringAway: Boolean, wanted: Boolean, link: Link, call: Call): Boolean =
    (standby || ringAway) && wanted && link == Link.Connected && call.available

/**
 * The ring notification is up exactly while a ring nobody can see is going: standby on screen draws its own,
 * and the notification must never chime over it.
 */
fun ringsAway(call: Call, standby: Boolean): Boolean = call is Call.Ringing && !standby

/**
 * Over the lock screen only for a ring that came from the notification, and the call it became. Anything else
 * (a missed call, a failure, standby afterwards) waits behind the lock as usual.
 */
fun showsOverLock(fromRing: Boolean, call: Call): Boolean = fromRing && (call is Call.Ringing || call.active)

/** A tap on an old notification must never answer or decline a newer ring. */
fun sameRing(call: Call, until: Long): Call.Ringing? = (call as? Call.Ringing)?.takeIf { it.until == until }
