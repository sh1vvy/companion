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
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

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
        batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
        charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
    )
}

/** A fresh [Moment] each minute, and whenever the alarm, power or time zone changes. */
fun Context.moments(): Flow<Moment> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            trySend(readMoment())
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
    trySend(readMoment())
    awaitClose { unregisterReceiver(receiver) }
}.conflate()

/** How bright the room is. Emits nothing on a phone without a light sensor. */
fun Context.roomLight(): Flow<Float> = callbackFlow {
    val manager = getSystemService(SensorManager::class.java)
    val sensor = manager?.getDefaultSensor(Sensor.TYPE_LIGHT)
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            event.values.firstOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { trySend(it) }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }
    if (sensor != null) manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    awaitClose { manager?.unregisterListener(listener) }
}.conflate()

/** Only wake edges reach Compose. No history survives listener disposal. */
internal fun Context.approaches(proximity: Boolean, motion: Boolean): Flow<Unit> = callbackFlow {
    val manager = getSystemService(SensorManager::class.java) ?: return@callbackFlow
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
