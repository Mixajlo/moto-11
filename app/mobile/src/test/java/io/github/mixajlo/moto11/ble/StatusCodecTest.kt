package io.github.mixajlo.moto11.ble

import io.github.mixajlo.moto11.data.BikeState
import io.github.mixajlo.moto11.data.OutputIcon
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same bytes as firmware/test_host/test_ble_proto_native.cpp, so app and ESP agree. */
class StatusCodecTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // The firmware test's reference status: RUNNING, 14.123 V, ignition+engine+sim,
    // master+OUT1 on, OUT2 wanted but held, shed 1, crash PENDING, 0x0102 s, timer 600 s, 12 deg.
    private val reference = bytes(1, 2, 0x2B, 0x37, 0x13, 0x03, 0x07, 0x04, 1, 3, 5,
        0x02, 0x01, 0x58, 0x02, 12)

    @Test fun decodesTheFirmwareReference() {
        val r = StatusCodec.decode(reference)!!
        assertEquals(2, r.state)
        assertEquals(14123, r.vbusMv)
        assertEquals(0x13, r.flags)
        assertTrue(r.on(0) && r.on(1) && !r.on(2))
        assertTrue(r.wanted(2) && r.held(2))
        assertEquals(1, r.shedLevel)
        assertEquals(3, r.crash)
        assertEquals(0x0102, r.crashLeftS)
        assertEquals(600, r.timerLeftS)
        assertEquals(12, r.tiltDeg)
    }

    @Test fun mapsToTheScreenModel() {
        val s = StatusCodec.toStatus(StatusCodec.decode(reference)!!)
        assertEquals(BikeState.RUNNING, s.state)
        assertEquals(14.123f, s.vbusVolts, 0.0005f)
        assertTrue(s.outputs[0].on && s.outputs[0].wanted)
        assertTrue(s.outputs[1].waiting)
        assertEquals(listOf("Relay 1", "Relay 2", "Relay 3", "Relay 4"), s.outputs.map { it.name })
        assertTrue(s.crashPending)
        assertTrue(s.benchSim)
        assertEquals("CRASH alert in 258 s", s.alert)   // crash outranks the held grips
    }

    @Test fun benchCaptureFromNrfConnect() {
        // Read on the bench 2026-12-13: SLEEP, 12.4 V sim, fog wanted + on, tilt 1 deg.
        val s = StatusCodec.toStatus(StatusCodec.decode(
            bytes(0x01, 0x00, 0x70, 0x30, 0x10, 0x02, 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0x01))!!)
        assertEquals(BikeState.SLEEP, s.state)
        assertEquals(12.4f, s.vbusVolts, 0.0005f)
        // Fog's relay was energised, but the master (bit 0) was off in SLEEP: the box was dead.
        assertFalse(s.outputs[0].on)
        assertTrue(s.outputs[0].wanted && s.outputs[0].waiting)
        assertEquals("held: key off", s.outputs[0].heldReason)
        assertFalse(s.outputs[1].on || s.outputs[1].wanted)
        assertNull(s.alert)
    }

    @Test fun masterOffMeansNothingIsReallyOn() {
        // ARMED (state 1), key on (flag 1), master off, OUT1 relay on + wanted.
        val armed = StatusCodec.toStatus(StatusCodec.decode(
            bytes(1, 1, 0x30, 0x31, 0x01, 0x02, 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0))!!)
        assertFalse(armed.outputs[0].on)
        assertEquals("waits for the engine", armed.outputs[0].heldReason)   // box powers up at engine start

        // Battery guard cut (flag bit 7), key on, master off, OUT1 wanted.
        val guard = StatusCodec.toStatus(StatusCodec.decode(
            bytes(1, 1, 0x18, 0x2E, 0x81, 0x02, 0x02, 0, 0, 0, 0, 0, 0, 0, 0, 0))!!)
        assertEquals("Battery low: outputs off", guard.alert)
        assertFalse(guard.outputs[0].on)
        assertEquals("held: battery low", guard.outputs[0].heldReason)

        // OFF_DELAY (state 4), key off, master on, OUT1 wanted but held (past its 30 s).
        val keyOff = StatusCodec.toStatus(StatusCodec.decode(
            bytes(1, 4, 0x38, 0x31, 0x00, 0x01, 0x03, 0x02, 0, 0, 0, 0, 0, 0, 0, 0))!!)
        assertEquals("held: key off", keyOff.outputs[0].heldReason)
        assertNull(keyOff.alert)
    }

    @Test fun gripsWaitingForTheEngine() {
        val s = StatusCodec.toStatus(StatusCodec.decode(
            bytes(1, 3, 0x38, 0x31, 0x01, 0x01, 0x05, 0x04, 0, 0, 0, 0, 0, 0, 0, 0))!!,
            StatusCodec.Labels(listOf("Fog", "Grips", "Relay 3", "Relay 4"), listOf(1, 2, 0, 0)))
        assertEquals(OutputIcon.GRIPS, s.outputs[1].icon)
        assertEquals(BikeState.POWERED, s.state)
        assertNull(s.alert)                                     // held is not an alert any more...
        assertEquals("waits for the engine", s.outputs[1].heldReason)   // ...the card says why
        assertNull(s.outputs[0].heldReason)
    }

    @Test fun rejectsShortOrNewerFormats() {
        assertNull(StatusCodec.decode(null))
        assertNull(StatusCodec.decode(reference.copyOf(15)))
        assertNull(StatusCodec.decode(reference.copyOf().also { it[0] = 2 }))
    }

    @Test fun commandsMatchTheFirmware() {
        assertArrayEquals(bytes(1, 1, 1), StatusCodec.setOutput(1, true))
        assertArrayEquals(bytes(1, 2, 0), StatusCodec.setOutput(2, false))
        assertArrayEquals(bytes(2), StatusCodec.crashCancel())
    }

    @Test fun renameMatchesTheFirmware() {
        // Same bytes as testRename() in the firmware host test.
        assertArrayEquals(bytes(3, 'B'.code, 'l'.code, 'u'.code, 'e'.code, ' '.code,
            'B'.code, 'e'.code, 'a'.code, 's'.code, 't'.code), StatusCodec.rename("Blue Beast"))
        assertArrayEquals(bytes(3, 'M'.code, 'i'.code, 'l'.code, 'o'.code, 0xC5, 0xA1),
            StatusCodec.rename("Miloš"))
        assertNull(StatusCodec.nameProblem("x".repeat(18)))
        // Symbols people name bikes with are fine; multi-byte ones count by bytes.
        assertNull(StatusCodec.nameProblem("V-Strom ★"))          // 11 bytes
        assertNull(StatusCodec.nameProblem("D.L. 650 *#!(2)"))
        assertNull(StatusCodec.nameProblem("Big Blue 🏍"))   // emoji = 4 bytes, 13 total
        assertTrue(StatusCodec.nameProblem("★★★★★★★") != null)      // 21 bytes
        assertTrue(StatusCodec.nameProblem("x".repeat(19)) != null)
        assertTrue(StatusCodec.nameProblem("š".repeat(10)) != null)   // 20 bytes
        assertTrue(StatusCodec.nameProblem("") != null)
        assertTrue(StatusCodec.nameProblem(" a") != null)
        assertTrue(StatusCodec.nameProblem("a\nb") != null)
    }

    @Test fun outputNamesMatchTheFirmware() {
        // Same bytes as testOutputNames() in the firmware host test.
        assertArrayEquals(bytes(4, 1, 'F'.code, 'o'.code, 'g'.code), StatusCodec.renameOutput(1, "Fog"))
        assertArrayEquals(bytes(4, 4), StatusCodec.renameOutput(4, null))   // reset
        assertArrayEquals(bytes(4, 3), StatusCodec.renameOutput(3, "  "))   // blank = reset
        val sep = StatusCodec.NAMES_SEP
        // Same value as encodeNames() in the firmware host test (icon 9 was sent as 0).
        val value = "Fog${sep}Grips${sep}Relay 3${sep}Relay 4${sep}1200"
        val l = StatusCodec.decodeLabels(value.toByteArray(Charsets.UTF_8))
        assertEquals(listOf("Fog", "Grips", "Relay 3", "Relay 4"), l.names)
        assertEquals(listOf(1, 2, 0, 0), l.icons)
        assertEquals(value, StatusCodec.encodeLabels(l))                            // kept on the phone
        assertEquals(StatusCodec.Labels.DEFAULT, StatusCodec.decodeLabels(null))
        // Names-only value (firmware before icons): icons default to the switch.
        assertEquals(listOf(0, 0, 0, 0),
            StatusCodec.decodeLabels("A${sep}B${sep}C${sep}D".toByteArray(Charsets.UTF_8)).icons)
        assertEquals(listOf("Seat ★", "Relay 2", "Relay 3", "Relay 4"),          // short / empty parts
            StatusCodec.decodeLabels("Seat ★$sep".toByteArray(Charsets.UTF_8)).names)
        assertEquals(listOf(3, 0, 0, 0),                                         // bad digits -> 0
            StatusCodec.decodeLabels("a${sep}b${sep}c${sep}d${sep}3x9".toByteArray(Charsets.UTF_8)).icons)
        assertArrayEquals(bytes(5, 3, 3), StatusCodec.setOutputIcon(3, OutputIcon.SEAT.id))
    }

    @Test fun macedonianOutputNames() {
        assertNull(StatusCodec.outputNameProblem("Грејач на седиште"))          // 17 chars, 32 bytes
        assertNull(StatusCodec.outputNameProblem("Ж".repeat(17)))               // 34 bytes: the max
        assertTrue(StatusCodec.outputNameProblem("Ж".repeat(18)) != null)       // 18 characters
        assertTrue(StatusCodec.outputNameProblem("🏍".repeat(9)) != null)       // 9 chars, 36 bytes
        assertTrue(StatusCodec.nameProblem("Грејач на седиште") != null)        // the bike name stays 18 bytes
        assertEquals(34, StatusCodec.renameOutput(1, "Ж".repeat(16)).size + 0)  // 04 01 + 32 bytes
    }

    @Test(expected = IllegalArgumentException::class)
    fun iconOutOfRange() {
        StatusCodec.setOutputIcon(1, 6)
    }

    @Test(expected = IllegalArgumentException::class)
    fun masterHasNoName() {
        StatusCodec.renameOutput(0, "x")
    }

    @Test(expected = IllegalArgumentException::class)
    fun masterIsNeverSent() {
        StatusCodec.setOutput(0, true)
    }
}
