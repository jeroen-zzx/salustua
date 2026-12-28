package io.github.jeroenzzx.salustua

import java.util.UUID

private fun standardId(short: String) = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")

val NOTIFY_SWITCH: UUID = standardId("2902")

private fun ByteArray.uint8(at: Int) = this[at].toInt() and 0xff
private fun ByteArray.uint16(at: Int) = uint8(at) or (uint8(at + 1) shl 8)

/**
 * The H59 band, which speaks the protocol of the Yawell and Colmi rings.
 *
 * Worked out from Gadgetbridge (AGPL-3.0): YawellRingConstants and YawellRingDeviceSupport.
 */
object Band {
    val SERVICE: UUID = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e")
    val WRITE: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val NOTIFY: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")

    private const val LIVE_HEART_RATE = 0x1e

    val START = packet(LIVE_HEART_RATE, 0x01)
    val STOP = packet(LIVE_HEART_RATE, 0x02)

    /** The band stops by itself after 60 seconds without this. */
    val CONTINUE = packet(LIVE_HEART_RATE, 0x03)

    /** 16 bytes, the last one being the sum of the others. */
    fun packet(vararg contents: Int): ByteArray {
        require(contents.size <= 15)
        val packet = ByteArray(16)
        contents.forEachIndexed { at, value -> packet[at] = value.toByte() }
        packet[15] = contents.sum().toByte()
        return packet
    }

    /** Beats per minute, or null for another message or while the band has no reading yet. */
    fun heartRate(packet: ByteArray): Int? =
        if (packet.size >= 2 && packet.uint8(0) == LIVE_HEART_RATE) packet.uint8(1).takeIf { it > 0 } else null
}

/** The Bluetooth standard for heart rate straps. */
object StandardHeartRate {
    val SERVICE: UUID = standardId("180d")
    val NOTIFY: UUID = standardId("2a37")

    fun heartRate(packet: ByteArray): Int? {
        val wide = packet.isNotEmpty() && packet.uint8(0) and 1 != 0
        return when {
            wide && packet.size >= 3 -> packet.uint16(1)
            !wide && packet.size >= 2 -> packet.uint8(1)
            else -> null
        }?.takeIf { it > 0 }
    }
}

/** The Bluetooth standard for cycling sensors, as far as the cranks go. */
object CyclingSensor {
    val SERVICE: UUID = standardId("1816")
    val NOTIFY: UUID = standardId("2a5b")

    data class Crank(val turns: Int, val time: Int)

    fun crank(packet: ByteArray): Crank? {
        if (packet.isEmpty() || packet.uint8(0) and 2 == 0) return null
        val at = if (packet.uint8(0) and 1 != 0) 7 else 1
        return if (packet.size >= at + 4) Crank(packet.uint16(at), packet.uint16(at + 2)) else null
    }
}

/** The Bluetooth standard for exercise machines (FTMS), as far as exercise bikes go. */
object ExerciseBike {
    val SERVICE: UUID = standardId("1826")
    val NOTIFY: UUID = standardId("2ad2")
    val CONTROL: UUID = standardId("2ad9")

    /** What the machine can do, and the ranges it supports. Only for the log. */
    val ABOUT = listOf("2acc", "2ad4", "2ad5", "2ad6", "2ad7", "2ad8").map(::standardId)

    val REQUEST_CONTROL = byteArrayOf(0x00)
    val START = byteArrayOf(0x07)

    /** Speed in km/h, cadence in turns per minute, distance in metres, power in watts. */
    data class Data(
        val speed: Double? = null,
        val cadence: Int? = null,
        val distance: Int? = null,
        val resistance: Int? = null,
        val power: Int? = null,
    )

    /** A packet starts with flags that tell which fields follow. Null when it is shorter than they promise. */
    fun data(packet: ByteArray): Data? {
        if (packet.size < 2) return null
        val flags = packet.uint16(0)
        var at = 2

        fun field(present: Boolean, size: Int): Int? {
            if (!present) return null
            val start = at
            at += size
            if (at > packet.size) return null
            return (0 until size).sumOf { packet.uint8(start + it) shl (8 * it) }
        }

        fun flag(bit: Int) = flags and (1 shl bit) != 0

        val speed = field(!flag(0), 2) // This one is there when its flag is not set.
        field(flag(1), 2) // Average speed.
        val cadence = field(flag(2), 2)
        field(flag(3), 2) // Average cadence.
        val distance = field(flag(4), 3)
        val resistance = field(flag(5), 2)?.toShort()?.toInt()
        val power = field(flag(6), 2)?.toShort()?.toInt()
        if (at > packet.size) return null
        return Data(speed?.div(100.0), cadence?.div(2), distance, resistance, power)
    }
}

/** Turns the counters of a cycling sensor into turns per minute. Both counters start over after 65535. */
class CadenceMeter {
    private var last: CyclingSensor.Crank? = null
    private var movedAt = 0L

    fun update(crank: CyclingSensor.Crank, now: Long): Int? {
        val before = last
        val turns = if (before == null) 0 else (crank.turns - before.turns) and 0xffff
        val time = if (before == null) 0 else (crank.time - before.time) and 0xffff
        val rested = now - movedAt
        if (before == null || turns > 0) {
            last = crank
            movedAt = now
        }
        return when {
            before == null -> null
            // The clock in the packet starts over every 64 seconds, so after a long rest it says nothing.
            turns > 0 && time > 0 && rested < 60_000 -> (turns * 60 * 1024.0 / time).toInt().takeIf { it <= 250 }
            turns == 0 && rested > 3_000 -> 0
            else -> null
        }
    }
}
