package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import java.util.UUID

/** Plays a heart rate strap on a second emulator: 140 and up, and now and then it touches no skin. Nothing in it is real. */
@SuppressLint("MissingPermission")
class FakeStrapActivity : Activity() {
    private lateinit var server: BluetoothGattServer
    private val handler = Handler(Looper.getMainLooper())
    private val beat = BluetoothGattCharacteristic(
        StandardHeartRate.NOTIFY, BluetoothGattCharacteristic.PROPERTY_NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ,
    ).apply {
        addDescriptor(BluetoothGattDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"), BluetoothGattDescriptor.PERMISSION_WRITE))
    }
    private var second = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(BluetoothManager::class.java)
        manager.adapter.name = "Strap FAKE"
        server = manager.openGattServer(this, callback)
        server.addService(
            BluetoothGattService(StandardHeartRate.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(beat) },
        )
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            if (service.uuid == StandardHeartRate.SERVICE) {
                val level = BluetoothGattCharacteristic(
                    StandardBattery.LEVEL, BluetoothGattCharacteristic.PROPERTY_READ, BluetoothGattCharacteristic.PERMISSION_READ,
                )
                server.addService(
                    BluetoothGattService(StandardBattery.SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY).apply { addCharacteristic(level) },
                )
                return
            }
            getSystemService(BluetoothManager::class.java).adapter.bluetoothLeAdvertiser!!.startAdvertising(
                AdvertiseSettings.Builder().setConnectable(true).setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY).build(),
                AdvertiseData.Builder().setIncludeDeviceName(true).addServiceUuid(ParcelUuid(StandardHeartRate.SERVICE)).build(),
                object : AdvertiseCallback() {
                    override fun onStartSuccess(settings: AdvertiseSettings) = log("advertising")
                    override fun onStartFailure(errorCode: Int) = log("failed $errorCode")
                },
            )
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) = log("state $newState")

        override fun onCharacteristicReadRequest(device: BluetoothDevice, id: Int, offset: Int, source: BluetoothGattCharacteristic) {
            server.sendResponse(device, id, 0, offset, byteArrayOf(64))
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, id: Int, descriptor: BluetoothGattDescriptor, prepared: Boolean, answer: Boolean, offset: Int, value: ByteArray,
        ) {
            if (answer) server.sendResponse(device, id, 0, offset, value)
            handler.post(object : Runnable {
                override fun run() {
                    second++
                    val off = second % 20 > 17
                    server.notifyCharacteristicChanged(device, beat, false, byteArrayOf(if (off) 4 else 6, if (off) 0 else (140 + second % 10).toByte()))
                    handler.postDelayed(this, 1_000)
                }
            })
        }
    }

    private fun log(text: String) {
        Log.i("FakeStrap", text)
    }
}
