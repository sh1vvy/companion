package com.sh1vvy.companion.muse

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import android.util.Log
import androidx.annotation.Keep
import androidx.core.content.edit
import com.chaquo.python.PyObject
import com.sh1vvy.companion.R
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Bluetooth half of pairing: the setup service the Muse app looks for. It only carries packets; the
 * encryption and every decision stay in Meta's SDK. Python calls the public functions by name.
 *
 * The approach (waiting for each notification, lending the phone a name) follows muse-gadget-everywhere.
 */
@Keep
@SuppressLint("MissingPermission") // Muse.pair() is only called once they're granted.
class MuseRadio(private val context: Context) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private var server: BluetoothGattServer? = null
    private var advertising: AdvertiseCallback? = null

    @Volatile private var tx: BluetoothGattCharacteristic? = null
    @Volatile private var peer: BluetoothDevice? = null
    @Volatile private var subscribed = false
    @Volatile private var packetSize = SMALLEST_MTU
    @Volatile private var sent: Receipt? = null

    private class Receipt { val latch = CountDownLatch(1); @Volatile var ok = false }

    /** Starts being findable as [name]. Returns what went wrong, or null. Blocks for a few seconds at most. */
    @Synchronized fun open(name: String, onWrite: PyObject, onDisconnect: PyObject): String? {
        if (adapter?.isEnabled != true) return OFF
        val advertiser = adapter.bluetoothLeAdvertiser ?: return context.getString(R.string.bluetooth_no_advertiser)

        val added = Receipt()
        val gatt = context.getSystemService(BluetoothManager::class.java)
            .openGattServer(context, Callbacks(onWrite, onDisconnect, added)) ?: return context.getString(R.string.bluetooth_busy)
        server = gatt
        val service = BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                RX,
                BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
                BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        val replies = BluetoothGattCharacteristic(
            TX,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ,
        )
        replies.addDescriptor(
            BluetoothGattDescriptor(
                SUBSCRIBE, BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
            ),
        )
        service.addCharacteristic(replies)
        tx = replies
        if (!gatt.addService(service) || !added.await()) return context.getString(R.string.bluetooth_setup_failed)

        if (!lendName(name)) return context.getString(R.string.bluetooth_rename_failed)
        val started = Receipt()
        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settings: AdvertiseSettings) { started.done(true) }
            override fun onStartFailure(errorCode: Int) { started.done(false) }
        }
        advertising = callback
        advertiser.startAdvertising(
            AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                .setConnectable(true)
                .build(),
            AdvertiseData.Builder().addServiceUuid(ParcelUuid(SERVICE)).build(),
            // The name and the "not paired yet" flag, as Meta's Linux client sends them.
            AdvertiseData.Builder().setIncludeDeviceName(true).addManufacturerData(0xFFFF, byteArrayOf(0)).build(),
            callback,
        )
        return if (started.await()) null else context.getString(R.string.bluetooth_advertise_failed)
    }

    @Synchronized fun close() {
        advertising?.let { runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(it) } }
        advertising = null
        sent?.done(false)
        runCatching { server?.close() }
        server = null
        tx = null
        forgetPeer()
        returnName(context)
    }

    fun mtu(): Int = packetSize

    /** Sends one packet and waits until Android has passed it on: it drops any sent before that. */
    @Suppress("DEPRECATION") // The replacement needs Android 13.
    fun send(packet: ByteArray): Boolean {
        val gatt = server ?: return false
        val to = peer ?: return false
        val characteristic = tx ?: return false
        if (!subscribed) return false
        val receipt = Receipt()
        sent = receipt
        characteristic.value = packet
        return gatt.notifyCharacteristicChanged(to, characteristic, false) && receipt.await()
    }

    fun disconnect() {
        val to = peer ?: return
        runCatching { server?.cancelConnection(to) }
    }

    private fun forgetPeer() {
        peer = null
        subscribed = false
        packetSize = SMALLEST_MTU
    }

    private fun Receipt.done(success: Boolean) { ok = success; latch.countDown() }
    private fun Receipt.await(): Boolean = latch.await(5, TimeUnit.SECONDS) && ok

    /** One phone at a time: whoever writes first has it until it leaves. */
    private inner class Callbacks(
        private val onWrite: PyObject,
        private val onDisconnect: PyObject,
        private val added: Receipt,
    ) : BluetoothGattServerCallback() {
        private val mtus = HashMap<String, Int>()

        private fun claim(device: BluetoothDevice): Boolean {
            if (peer == null) {
                packetSize = mtus[device.address] ?: SMALLEST_MTU
                peer = device
            }
            return peer?.address == device.address
        }

        override fun onServiceAdded(status: Int, service: BluetoothGattService) =
            added.done(status == BluetoothGatt.GATT_SUCCESS)

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
            mtus[device.address] = mtu
            if (peer?.address == device.address) packetSize = mtu
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState != BluetoothProfile.STATE_DISCONNECTED) return
            mtus.remove(device.address)
            if (peer?.address != device.address) return
            forgetPeer()
            sent?.done(false)
            tell("disconnect") { onDisconnect.call() }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, requestId: Int, characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val accepted = characteristic.uuid == RX && !preparedWrite && offset == 0 && claim(device)
            if (responseNeeded) answer(device, requestId, accepted)
            if (accepted) tell("write") { onWrite.call(value) }
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, requestId: Int, descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean, responseNeeded: Boolean, offset: Int, value: ByteArray,
        ) {
            val accepted = descriptor.uuid == SUBSCRIBE && !preparedWrite && offset == 0 && claim(device)
            if (accepted) subscribed = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
            if (responseNeeded) answer(device, requestId, accepted)
        }

        // Replies are only ever sent, never left lying around to be read.
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice, requestId: Int, offset: Int, characteristic: BluetoothGattCharacteristic,
        ) = answer(device, requestId, false)

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            sent?.done(status == BluetoothGatt.GATT_SUCCESS)
        }

        private fun answer(device: BluetoothDevice, requestId: Int, accepted: Boolean) {
            val status = if (accepted) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_REQUEST_NOT_SUPPORTED
            server?.sendResponse(device, requestId, status, 0, null)
        }

        private fun tell(what: String, call: () -> Unit) {
            // Class names only: what pairing carries can hold tokens.
            runCatching(call).onFailure { Log.w(TAG, "setup couldn't handle a $what (${it.javaClass.simpleName})") }
        }
    }

    /**
     * The Muse app finds devices by name, and Android can only advertise the phone's own. So the phone goes by
     * [name] while pairing is open. Its real name is written down first, so a crash only delays its return.
     */
    @SuppressLint("UseKtx") // needs the commit() result; KTX edit(commit = true) returns Unit
    private fun lendName(name: String): Boolean {
        val radio = adapter ?: return false
        val notes = context.getSharedPreferences(NOTES, Context.MODE_PRIVATE)
        if (notes.all[OWN_NAME] !is String) {
            val own = radio.name ?: return false
            if (!notes.edit().putString(OWN_NAME, own).commit()) return false
        }
        return radio.rename(name)
    }

    companion object {
        const val OFF = "off"
        private const val TAG = "MuseRadio"
        private const val SMALLEST_MTU = 23
        private const val NOTES = "bluetooth"
        private const val OWN_NAME = "own_name"
        private val SERVICE = UUID.fromString("7fdd3d1c-38ea-46cf-8b46-314ecf5f240c")
        private val RX = UUID.fromString("4d593029-28a2-4a6e-a1f0-3c2d5e8f9b01")
        private val TX = UUID.fromString("d75dc4ca-7b2b-4e9c-8f0a-1d2e3f4a5b6c")
        private val SUBSCRIBE = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Gives the phone its own Bluetooth name back, if it's still using a lent one. Blocks briefly. */
        fun returnName(context: Context) {
            val notes = context.getSharedPreferences(NOTES, Context.MODE_PRIVATE)
            val own = notes.all[OWN_NAME] as? String ?: return
            val radio = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
            val returned = runCatching { radio.isEnabled && radio.rename(own) }.getOrDefault(false)
            if (returned) notes.edit(commit = true) { remove(OWN_NAME) }
        }

        private fun BluetoothAdapter.rename(to: String): Boolean {
            if (name == to) return true
            if (!setName(to)) return false
            repeat(100) {
                if (name == to) return true
                Thread.sleep(50)
            }
            return false
        }
    }
}
