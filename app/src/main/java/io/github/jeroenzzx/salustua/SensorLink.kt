package io.github.jeroenzzx.salustua

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.time.ZonedDateTime
import java.util.UUID

/**
 * The connection to one sensor. It listens to whatever known sensor the device turns out to have.
 *
 * Gadgetbridge may be connected to the same band. Android then shares one connection between both apps,
 * so this never switches notifications off: that would switch them off for Gadgetbridge too.
 */
@SuppressLint("MissingPermission") // The screen only offers devices once the permission is there.
class SensorLink(private val context: Context, private val device: BluetoothDevice) : BluetoothGattCallback() {
    private val name = device.name ?: "?"
    private val handler = Handler(Looper.getMainLooper()) // Also runs the callbacks, so all of this is one thread.
    private val waiting = ArrayDeque<(BluetoothGatt) -> Boolean>()
    private var busy = false
    private var closed = false
    private var gatt: BluetoothGatt? = null
    private val cadence = CadenceMeter()
    private var beats = 0
    private var longAnswer = ByteArray(0)

    private val giveUpWaiting = Runnable {
        Recorder.log("$name: no answer")
        busy = false
        next()
    }

    private val keepGoing = object : Runnable {
        private var lastBeats = -1

        override fun run() {
            if (measuringOxygen) {
                write(Band.KEEP_MEASURING_OXYGEN)
                handler.postDelayed(this, 25_000)
                return
            }
            // Without a single reading since the last time the band has probably stopped.
            write(if (beats == lastBeats) Band.START else Band.CONTINUE)
            lastBeats = beats
            handler.postDelayed(this, 25_000)
        }
    }

    private var measuringOxygen = false

    private val stopOxygen = Runnable {
        measuringOxygen = false
        write(Band.STOP_OXYGEN)
        write(Band.START) // Measuring oxygen interrupts the heart rate.
        Recorder.oxygenBusy(false)
    }

    private fun measureOxygen() {
        measuringOxygen = true
        Recorder.oxygenBusy(true)
        write(Band.MEASURE_OXYGEN)
        handler.removeCallbacks(stopOxygen)
        handler.postDelayed(stopOxygen, 45_000)
    }

    /** The band vibrates once per message, so a second apart they can be counted. */
    private fun buzz(times: Int) = repeat(times) { handler.postDelayed({ write(Band.BUZZ) }, it * 1_000L) }

    /** The band measures oxygen by itself now and then, if Gadgetbridge has switched that on. */
    private val askSlow = object : Runnable {
        override fun run() {
            longAnswer = ByteArray(0)
            write(Band.BATTERY)
            write(Band.ASK_OXYGEN, Band.LONG_SERVICE, Band.LONG_WRITE)
            handler.postDelayed(this, 10 * 60_000)
        }
    }

    private var bikeSpoke = false

    /** Some machines stay silent until an app takes control. This does not touch the resistance. */
    private val wakeBike = Runnable {
        if (bikeSpoke) return@Runnable
        Recorder.log("$name: silent, taking control")
        listen(ExerciseBike.SERVICE, ExerciseBike.CONTROL, BluetoothGattDescriptor.ENABLE_INDICATION_VALUE)
        write(ExerciseBike.REQUEST_CONTROL, ExerciseBike.SERVICE, ExerciseBike.CONTROL)
        write(ExerciseBike.START, ExerciseBike.SERVICE, ExerciseBike.CONTROL)
    }

    fun open() {
        if (closed) return
        Recorder.link(name, LinkState.CONNECTING)
        gatt = device.connectGatt(
            context, false, this, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, handler,
        )
    }

    fun close() {
        closed = true
        handler.removeCallbacks(keepGoing)
        handler.removeCallbacks(wakeBike)
        handler.removeCallbacks(askSlow)
        waiting.clear()
        if (has(Band.SERVICE)) {
            Recorder.measureOxygen = null
            Recorder.buzzBand = null
            write(Band.STOP)
        }
        handler.postDelayed({
            handler.removeCallbacksAndMessages(null)
            gatt?.disconnect()
            gatt?.close()
            gatt = null
        }, 700)
    }

    private fun has(service: UUID) = gatt?.getService(service) != null

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        Recorder.log("$name: connection state $newState, status $status")
        if (closed) return
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            gatt.discoverServices()
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            handler.removeCallbacks(keepGoing)
            handler.removeCallbacks(wakeBike)
            handler.removeCallbacks(askSlow)
            handler.removeCallbacks(giveUpWaiting)
            waiting.clear()
            busy = false
            gatt.close()
            this.gatt = null
            Recorder.link(name, LinkState.LOST)
            handler.postDelayed(::open, 3_000)
        }
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        gatt.services.forEach { service ->
            Recorder.log("$name: service ${service.uuid} with ${service.characteristics.map { it.uuid }}")
        }
        if (closed) return
        val band = has(Band.SERVICE)
        val bike = listen(ExerciseBike.SERVICE, ExerciseBike.NOTIFY)
        val known = listOf(
            band && listen(Band.SERVICE, Band.NOTIFY),
            // One source of heart rate is enough.
            !band && listen(StandardHeartRate.SERVICE, StandardHeartRate.NOTIFY),
            bike,
            // And one source of cadence.
            !bike && listen(CyclingSensor.SERVICE, CyclingSensor.NOTIFY),
        ).any { it }
        Recorder.link(name, if (known) LinkState.CONNECTED else LinkState.UNKNOWN)
        if (!band) read(StandardBattery.SERVICE, StandardBattery.LEVEL)
        if (bike) {
            ExerciseBike.ABOUT.forEach { read(ExerciseBike.SERVICE, it) }
            bikeSpoke = false
            handler.postDelayed(wakeBike, 8_000)
        }
        if (band) {
            write(Band.START)
            handler.removeCallbacks(keepGoing)
            handler.postDelayed(keepGoing, 25_000)
            listen(Band.LONG_SERVICE, Band.LONG_NOTIFY)
            handler.removeCallbacks(askSlow)
            handler.postDelayed(askSlow, 3_000)
            Recorder.measureOxygen = ::measureOxygen
            Recorder.buzzBand = ::buzz
        }
    }

    private fun bandSaid(value: ByteArray) {
        Band.heartRate(value)?.let {
            beats++
            Recorder.heartRate(it, strap = false)
        }
        Band.battery(value)?.let { Recorder.battery(name, it) }
        Band.steps(value)?.let(Recorder::steps)
        Band.oxygen(value)?.takeIf { it > 0 }?.let {
            Recorder.oxygen(it)
            handler.removeCallbacks(stopOxygen)
            stopOxygen.run()
        }
    }

    private fun bandSaidMore(value: ByteArray) {
        longAnswer = if (Band.longSize(value) != null && longAnswer.isEmpty()) value else longAnswer + value
        val size = Band.longSize(longAnswer)
        // An answer to something else, or one that lost its beginning.
        if (size == null || longAnswer.size > 4_096) {
            longAnswer = ByteArray(0)
        } else if (longAnswer.size >= size) {
            Band.oxygenHistory(longAnswer.copyOf(size), ZonedDateTime.now())?.let(Recorder::earlierOxygen)
            longAnswer = ByteArray(0)
        }
    }

    private fun read(service: UUID, about: UUID) {
        val source = gatt?.getService(service)?.getCharacteristic(about) ?: return
        enqueue { it.readCharacteristic(source) }
    }

    private fun listen(
        service: UUID,
        characteristic: UUID,
        how: ByteArray = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
    ): Boolean {
        val source = gatt?.getService(service)?.getCharacteristic(characteristic) ?: return false
        val switch = source.getDescriptor(NOTIFY_SWITCH) ?: return false
        enqueue {
            it.setCharacteristicNotification(source, true) &&
                it.writeDescriptor(switch, how) == BluetoothStatusCodes.SUCCESS
        }
        return true
    }

    private fun write(packet: ByteArray, service: UUID = Band.SERVICE, characteristic: UUID = Band.WRITE) = enqueue {
        val target = it.getService(service)?.getCharacteristic(characteristic)
        Recorder.log("$name: > ${packet.toHexString()}")
        target != null && it.writeCharacteristic(target, packet, target.writeType) == BluetoothStatusCodes.SUCCESS
    }

    /** Bluetooth handles one request at a time. */
    private fun enqueue(request: (BluetoothGatt) -> Boolean) {
        waiting += request
        next()
    }

    private fun next() {
        val gatt = gatt ?: return
        while (!busy) {
            val request = waiting.removeFirstOrNull() ?: return
            if (request(gatt)) {
                busy = true
                handler.postDelayed(giveUpWaiting, 5_000)
            } else {
                Recorder.log("$name: request refused")
            }
        }
    }

    private fun answered(status: Int) {
        if (status != BluetoothGatt.GATT_SUCCESS) Recorder.log("$name: request failed, status $status")
        handler.removeCallbacks(giveUpWaiting)
        busy = false
        next()
    }

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
        answered(status)

    override fun onCharacteristicWrite(gatt: BluetoothGatt, target: BluetoothGattCharacteristic, status: Int) =
        answered(status)

    override fun onCharacteristicRead(
        gatt: BluetoothGatt, source: BluetoothGattCharacteristic, value: ByteArray, status: Int,
    ) {
        Recorder.log("$name: ${source.uuid} holds ${value.toHexString()}")
        if (source.uuid == StandardBattery.LEVEL && status == BluetoothGatt.GATT_SUCCESS && value.size == 1) {
            Recorder.battery(name, value[0].toInt().coerceIn(0, 100))
        }
        answered(status)
    }

    override fun onCharacteristicChanged(gatt: BluetoothGatt, source: BluetoothGattCharacteristic, value: ByteArray) {
        Recorder.log("$name: < ${value.toHexString()}")
        when (source.uuid) {
            Band.NOTIFY -> bandSaid(value)
            Band.LONG_NOTIFY -> bandSaidMore(value)
            StandardHeartRate.NOTIFY -> StandardHeartRate.heartRate(value)?.let { Recorder.heartRate(it, strap = true) }
            ExerciseBike.NOTIFY -> {
                bikeSpoke = true
                ExerciseBike.data(value)?.let { Recorder.pedals(it.cadence, it.speed, it.power) }
            }
            CyclingSensor.NOTIFY -> CyclingSensor.crank(value)
                ?.let { cadence.update(it, System.currentTimeMillis()) }
                ?.let { Recorder.pedals(it) }
        }
    }
}
