package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.ParcelUuid
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class Found(val device: BluetoothDevice, val name: String, val connected: Boolean, val likely: Boolean)

/**
 * Sensors nearby. A band that Gadgetbridge holds no longer announces itself, so a scan alone misses it:
 * devices that are already connected to the phone are listed as well.
 */
@SuppressLint("MissingPermission")
fun searchSensors(context: Context): Flow<List<Found>> = callbackFlow {
    val manager = context.getSystemService(BluetoothManager::class.java)
    val scanner = manager.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
    val found = linkedMapOf<String, Found>()

    fun add(device: BluetoothDevice, name: String?, connected: Boolean, services: List<ParcelUuid>) {
        if (name.isNullOrBlank() || device.address in found) return
        val likely = NAMES.containsMatchIn(name) || services.any { it.uuid in SERVICES }
        found[device.address] = Found(device, name, connected, likely)
        trySend(found.values.sortedWith(compareBy({ !it.likely }, { !it.connected }, { it.name })))
    }

    manager.getConnectedDevices(BluetoothProfile.GATT).forEach { add(it, it.name, true, emptyList()) }
    val callback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: result.device.name
            add(result.device, name, false, result.scanRecord?.serviceUuids.orEmpty())
        }
    }
    scanner?.startScan(
        null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback,
    )
    awaitClose { if (manager.adapter?.isEnabled == true) scanner?.stopScan(callback) }
}

private val NAMES = Regex("^(H59|Sprite|Polar|COOSPO|Magene|TICKR|HRM)", RegexOption.IGNORE_CASE)
private val SERVICES = setOf(Band.SERVICE, StandardHeartRate.SERVICE, CyclingSensor.SERVICE)
