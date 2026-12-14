package io.github.mixajlo.moto11.ble

import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.BikeStatus
import io.github.mixajlo.moto11.data.Output
import io.github.mixajlo.moto11.data.OutputIcon
import io.github.mixajlo.moto11.data.defaultOutputName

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
 * COMMAND: 01 <output 1-4> <0|1> = rider wants an output on/off; 02 = cancel crash alert;
 *          03 <name> = rename the bike; 04 <output 1-4> [name] = name an output (none = default);
 *          05 <output 1-4> <icon 0-5> = pick an output's icon (OutputIcon).
 *
 * OUTPUT NAMES (read + notify): the OUT1-OUT4 names, then 4 icon digits, joined by newlines (0x0A). A notification only means
 * "changed": read the characteristic for the full value.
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
    const val F_LOW_BATT = 1 shl 7   // the battery guard cut the box (ADR-0026), until the engine runs

    /** Switched outputs OUT1-OUT4 (relay index 1-4; 0 is the master relay, never switched here). */
    const val OUTPUTS = 4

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

    /** [labels] = OUT1-OUT4 names + icons from the OUTPUT NAMES characteristic (defaults if unknown). */
    fun toStatus(r: Raw, labels: Labels = Labels.DEFAULT): BikeStatus {
        val engine = r.flag(F_ENGINE)
        // The master relay powers the whole box: with it off (ARMED before the engine starts, after
        // the battery guard, SLEEP) no output is really on, even if its own relay is energised.
        val masterOn = r.on(0)
        val outputs = List(OUTPUTS) { i ->
            val n = i + 1
            val reallyOn = r.on(n) && masterOn
            // Why a wanted output is off, as far as STATUS tells (box, key, crank, engine, charge).
            val why = when {
                !r.wanted(n) || reallyOn -> null
                !masterOn && r.flag(F_LOW_BATT) -> "held: battery low"
                !r.flag(F_IGNITION) -> "held: key off"      // after key-off (30 s or session over)
                !masterOn -> "waits for the engine"          // the box powers up when the engine runs
                r.flag(F_CRANK) -> "held: starting"
                !engine -> "waits for the engine"
                else -> "held: charging low"
            }
            Output(n, labels.names.getOrNull(i) ?: defaultOutputName(n), reallyOn, r.wanted(n),
                OutputIcon.of(labels.icons.getOrElse(i) { 0 }), why)
        }
        // Real alerts only. A held output is not an alert: its card says why (heldReason).
        val alert = when {
            r.crash == CRASH_PENDING -> "CRASH alert in ${r.crashLeftS} s"
            r.crash == CRASH_CONFIRMED -> "CRASH alert sent"
            r.flag(F_LOW_BATT) -> "Battery low: outputs off"   // battery guard (ADR-0026)
            r.flag(F_TIPPED) -> "Bike is down"
            r.flag(F_CHARGE_LOW) -> "Charging low"
            r.flag(F_MOVED) -> "Bike moved while parked"
            else -> null
        }
        return BikeStatus(
            vbusVolts = r.vbusMv / 1000f,
            state = BikeState.entries.getOrElse(r.state) { BikeState.SLEEP },
            chargeMarginal = r.flag(F_CHARGE_LOW),
            outputs = outputs,
            alert = alert,
            crashPending = r.crash == CRASH_PENDING,
            benchSim = r.flag(F_SIM),
        )
    }

    /** Separator in the OUTPUT NAMES value (a name can't contain control characters). */
    const val NAMES_SEP = '\n'

    /** What the OUTPUT NAMES characteristic carries: 4 names and 4 icon numbers. */
    data class Labels(val names: List<String>, val icons: List<Int>) {
        companion object {
            val DEFAULT = Labels(List(OUTPUTS) { defaultOutputName(it + 1) }, List(OUTPUTS) { 0 })
        }
    }

    /**
     * OUTPUT NAMES value -> labels: "name1\nname2\nname3\nname4\n<4 icon digits>". Missing or empty
     * names get the default; missing or unknown icons are 0 (switch), e.g. older firmware.
     */
    fun decodeLabels(b: ByteArray?): Labels {
        val parts = if (b == null || b.isEmpty()) emptyList() else String(b, Charsets.UTF_8).split(NAMES_SEP)
        val names = List(OUTPUTS) { i -> parts.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: defaultOutputName(i + 1) }
        val digits = parts.getOrNull(OUTPUTS) ?: ""
        val icons = List(OUTPUTS) { i -> digits.getOrNull(i)?.digitToIntOrNull()?.takeIf { it < OutputIcon.entries.size } ?: 0 }
        return Labels(names, icons)
    }

    /** The same value back, for keeping the last known labels on the phone. */
    fun encodeLabels(l: Labels): String =
        (l.names + l.icons.joinToString("")).joinToString(NAMES_SEP.toString())

    /** Pick an output's icon (OutputIcon id 0-5). */
    fun setOutputIcon(output: Int, icon: Int): ByteArray {
        require(output in 1..OUTPUTS) { "only OUT1-OUT4 have icons" }
        require(icon in 0 until OutputIcon.entries.size) { "icon 0-${OutputIcon.entries.size - 1}" }
        return byteArrayOf(0x05, output.toByte(), icon.toByte())
    }

    /** Name an output; null or blank name = back to "Relay <n>". Check [outputNameProblem] first. */
    fun renameOutput(output: Int, name: String?): ByteArray {
        require(output in 1..OUTPUTS) { "only OUT1-OUT4 have names" }
        if (name.isNullOrBlank()) return byteArrayOf(0x04, output.toByte())
        require(outputNameProblem(name) == null) { outputNameProblem(name)!! }
        return byteArrayOf(0x04, output.toByte()) + name.toByteArray(Charsets.UTF_8)
    }

    fun setOutput(output: Int, on: Boolean): ByteArray {
        require(output in 1..4) { "only OUT1-OUT4; the master relay is never switched from the app" }
        return byteArrayOf(0x01, output.toByte(), if (on) 1 else 0)
    }

    fun crashCancel(): ByteArray = byteArrayOf(0x02)

    /** Max bike name in UTF-8 bytes (firmware NAME_MAX_BYTES): 03 + name fits one 20-byte write. */
    const val NAME_MAX_BYTES = 18

    /**
     * Output names: 34 bytes on the wire (firmware OUT_NAME_MAX_BYTES; needs a bigger MTU, which
     * BleBike asks for), and the app lets the rider type at most 17 letters, so 17 Cyrillic letters
     * (2 bytes each) always fit: "Грејач на седиште" is exactly 17. Emoji and some symbols take
     * 3-4 bytes and can hit the byte limit first.
     */
    const val OUT_NAME_MAX_BYTES = 34
    const val OUT_NAME_MAX_CHARS = 17

    /** Null if the bike name is OK, else why not (same rules as bleproto::validName). */
    fun nameProblem(name: String): String? = problem(name, NAME_MAX_BYTES, NAME_MAX_BYTES)

    /** Null if the output name is OK, else why not (bleproto::validName with OUT_NAME_MAX_BYTES). */
    fun outputNameProblem(name: String): String? = problem(name, OUT_NAME_MAX_BYTES, OUT_NAME_MAX_CHARS)

    private fun problem(name: String, maxBytes: Int, maxChars: Int): String? {
        val b = name.toByteArray(Charsets.UTF_8)
        return when {
            b.isEmpty() -> "Name is empty"
            name.codePointCount(0, name.length) > maxChars -> "Too long: at most $maxChars characters"
            b.size > maxBytes -> "Too long for the bike: symbols and emoji take more room"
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
