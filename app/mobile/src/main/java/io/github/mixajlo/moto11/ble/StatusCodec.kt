package io.github.mixajlo.moto11.ble

import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus

/**
 * The ESP's BLE wire format, mirrored byte for byte from firmware/src/ble_proto.h (ADR-0025).
 * Keep the two in step: the firmware host tests and StatusCodecTest pin the same bytes.
 *
 * STATUS, version 1, 16 bytes, little-endian:
 *   [0] version  [1] supervisor state  [2..3] Vbus mV  [4] flags
 *   [5] outputs on  [6] outputs wanted  [7] outputs held   (bit 0 master, bits 1-4 OUT1-OUT4)
 *   [8] shed level  [9] crash state  [10] last motion event
 *   [11..12] crash cancel seconds left  [13..14] supervisor timer seconds  [15] tilt degrees
 *
 * COMMAND: 01 <output 1-4> <0|1> = rider wants an output on/off; 02 = cancel crash alert.
 */
object StatusCodec {
    const val VERSION = 1
    const val LENGTH = 16

    // flags (byte 4)
    const val F_IGNITION = 1 shl 0
    const val F_ENGINE = 1 shl 1
    const val F_CHARGE_LOW = 1 shl 2
    const val F_CRANK = 1 shl 3
    const val F_SIM = 1 shl 4
    const val F_TIPPED = 1 shl 5
    const val F_MOVED = 1 shl 6

    // Output numbers on this bike (firmware relay order; ADR-0021 will make the names config).
    const val OUT_FOG = 1
    const val OUT_GRIPS = 2

    // Crash states (firmware CrashState).
    const val CRASH_PENDING = 3
    const val CRASH_CONFIRMED = 4

    data class Raw(
        val state: Int,
        val vbusMv: Int,
        val flags: Int,
        val outOn: Int,
        val outWanted: Int,
        val outHeld: Int,
        val shedLevel: Int,
        val crash: Int,
        val lastEvent: Int,
        val crashLeftS: Int,
        val timerLeftS: Int,
        val tiltDeg: Int,
    ) {
        fun flag(f: Int) = flags and f != 0
        fun on(out: Int) = outOn shr out and 1 == 1
        fun wanted(out: Int) = outWanted shr out and 1 == 1
        fun held(out: Int) = outHeld shr out and 1 == 1
    }

    /** Null if too short or an unknown version (newer firmware: update the app). */
    fun decode(b: ByteArray?): Raw? {
        if (b == null || b.size < LENGTH || u8(b, 0) != VERSION) return null
        return Raw(
            state = u8(b, 1),
            vbusMv = u16(b, 2),
            flags = u8(b, 4),
            outOn = u8(b, 5),
            outWanted = u8(b, 6),
            outHeld = u8(b, 7),
            shedLevel = u8(b, 8),
            crash = u8(b, 9),
            lastEvent = u8(b, 10),
            crashLeftS = u16(b, 11),
            timerLeftS = u16(b, 13),
            tiltDeg = u8(b, 15),
        )
    }

    fun toStatus(r: Raw): BikeStatus {
        val engine = r.flag(F_ENGINE)
        val alert = when {
            r.crash == CRASH_PENDING -> "CRASH alert in ${r.crashLeftS} s"
            r.crash == CRASH_CONFIRMED -> "CRASH alert sent"
            r.flag(F_TIPPED) -> "Bike is down"
            r.flag(F_CHARGE_LOW) -> "Charging low"
            r.held(OUT_GRIPS) && !engine -> "Grips wait for the engine"
            r.held(OUT_GRIPS) -> "Grips held off (charging)"
            r.held(OUT_FOG) && r.flag(F_CRANK) -> "Fog held off (starting)"
            r.held(OUT_FOG) -> "Fog held off (charging)"
            r.flag(F_MOVED) -> "Bike moved while parked"
            else -> null
        }
        return BikeStatus(
            vbusVolts = r.vbusMv / 1000f,
            state = BikeState.entries.getOrElse(r.state) { BikeState.SLEEP },
            chargeMarginal = r.flag(F_CHARGE_LOW),
            fogWanted = r.wanted(OUT_FOG),
            fogOn = r.on(OUT_FOG),
            gripsWanted = r.wanted(OUT_GRIPS),
            gripsOn = r.on(OUT_GRIPS),
            alert = alert,
            crashPending = r.crash == CRASH_PENDING,
            benchSim = r.flag(F_SIM),
        )
    }

    fun setOutput(output: Int, on: Boolean): ByteArray {
        require(output in 1..4) { "only OUT1-OUT4; the master relay is never switched from the app" }
        return byteArrayOf(0x01, output.toByte(), if (on) 1 else 0)
    }

    fun crashCancel(): ByteArray = byteArrayOf(0x02)

    /** Max bike name in UTF-8 bytes (firmware NAME_MAX_BYTES): 03 + name fits one 20-byte write. */
    const val NAME_MAX_BYTES = 18

    /** Null if the name is OK, else why not (same rules as bleproto::validName). */
    fun nameProblem(name: String): String? {
        val b = name.toByteArray(Charsets.UTF_8)
        return when {
            b.isEmpty() -> "Name is empty"
            b.size > NAME_MAX_BYTES -> "Name too long (max $NAME_MAX_BYTES bytes; letters like š count 2)"
            name.first() == ' ' || name.last() == ' ' -> "No space at the start or end"
            name.any { it.code < 0x20 || it.code == 0x7F } -> "No control characters"
            else -> null
        }
    }

    fun rename(name: String): ByteArray {
        require(nameProblem(name) == null) { nameProblem(name)!! }
        return byteArrayOf(0x03) + name.toByteArray(Charsets.UTF_8)
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = u8(b, i) or (u8(b, i + 1) shl 8)
}
