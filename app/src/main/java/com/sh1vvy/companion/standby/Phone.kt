package com.sh1vvy.companion.standby

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.SystemClock
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.atomic.AtomicBoolean

internal fun batteryPercentage(level: Int, scale: Int): Int? =
    if (scale > 0 && level in 0..scale) (level * 100L / scale).toInt() else null

internal fun isPluggedIn(source: Int?): Boolean = (source ?: 0) > 0

/** Reads the clock, the next alarm and the battery as they are now. */
fun Context.readMoment(): Moment {
    val zone = ZoneId.systemDefault()
    // The battery broadcast is sticky: registering without a receiver returns the latest one.
    val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val alarm = getSystemService(AlarmManager::class.java)?.nextAlarmClock
    return Moment(
        now = ZonedDateTime.now(zone),
        nextAlarm = alarm?.let { Instant.ofEpochMilli(it.triggerTime).atZone(zone) },
        batteryPercent = batteryPercentage(level, scale),
        charging = isPluggedIn(battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)),
    )
}

/** A fresh [Moment] each minute, and whenever the alarm, power or time zone changes. */
fun Context.moments(): Flow<Moment> = moments(skipInitial = { false })

internal fun Context.moments(skipInitial: () -> Boolean): Flow<Moment> = momentStream(
    read = ::readMoment,
    subscribe = { onEvent ->
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                onEvent()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
        }
        registerReceiver(receiver, filter)
        val stop = { unregisterReceiver(receiver) }
        stop
    },
    skipInitial = skipInitial,
)

internal fun momentStream(
    read: () -> Moment,
    subscribe: (onEvent: () -> Unit) -> () -> Unit,
    skipInitial: () -> Boolean = { false },
): Flow<Moment> = callbackFlow {
    val unsubscribe = subscribe { trySend(read()) }
    if (!skipInitial()) trySend(read())
    awaitClose { unsubscribe() }
}.conflate()

/**
 * Skips only the first collection's redundant [readMoment] when the initial composition reading is still
 * fresh in the same minute and time zone. Every later collection (such as returning from background) still
 * reads immediately.
 */
internal fun reuseOnce(
    first: Moment,
    readAtMs: Long,
    nowMs: () -> Long = SystemClock::elapsedRealtime,
    now: () -> ZonedDateTime = ZonedDateTime::now,
    freshMs: Long = FIRST_FRAME_FRESH_MS,
): () -> Boolean {
    val unused = AtomicBoolean(true)
    return {
        if (!unused.compareAndSet(true, false)) {
            false
        } else {
            val elapsed = nowMs() - readAtMs
            elapsed in 0..freshMs &&
                now().truncatedTo(ChronoUnit.MINUTES) == first.now.truncatedTo(ChronoUnit.MINUTES)
        }
    }
}

internal const val FIRST_FRAME_FRESH_MS = 1_000L

internal fun lightLux(values: FloatArray, range: Float): Float? =
    values.firstOrNull()?.takeIf { range.isFinite() && range > 0f && it in 0f..range }

/** How bright the room is. Emits nothing on a phone without a light sensor. */
fun Context.roomLight(): Flow<Float> = getSystemService(SensorManager::class.java).lightEvents()

internal fun SensorManager?.lightEvents(): Flow<Float> = callbackFlow {
    val manager = this@lightEvents
    val sensor = manager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    if (sensor == null) {
        close()
        return@callbackFlow
    }
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            lightLux(event.values, event.sensor.maximumRange)?.let { trySend(it) }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }
    manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    awaitClose { manager.unregisterListener(listener) }
}.conflate()

/** Only wake edges reach Compose. No history survives listener disposal. */
internal fun Context.approaches(proximity: Boolean, motion: Boolean): Flow<Unit> =
    getSystemService(SensorManager::class.java).wakeEvents(proximity, motion)

internal fun SensorManager?.wakeEvents(proximity: Boolean, motion: Boolean): Flow<Unit> = callbackFlow {
    val manager = this@wakeEvents
    if (manager == null) {
        close()
        return@callbackFlow
    }
    val gate = Approach()
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val ms = event.timestamp / 1_000_000
            val v = event.values
            val wake = when (event.sensor.type) {
                Sensor.TYPE_PROXIMITY -> v.isNotEmpty() && gate.proximity(v[0], event.sensor.maximumRange, ms)
                Sensor.TYPE_ACCELEROMETER -> v.size >= 3 && gate.motion(v[0], v[1], v[2], ms)
                else -> false
            }
            if (wake) trySend(Unit)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }
    fun listen(type: Int) {
        manager.getDefaultSensor(type)?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }
    if (proximity) listen(Sensor.TYPE_PROXIMITY)
    if (motion) listen(Sensor.TYPE_ACCELEROMETER)
    awaitClose { manager.unregisterListener(listener) }
}.conflate()
