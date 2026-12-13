package io.github.mixajlo.moto11.ble

import io.github.mixajlo.moto11.data.BikeState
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
        assertTrue(s.fogOn && s.fogWanted)
        assertTrue(s.gripsWanted && !s.gripsOn)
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
        assertTrue(s.fogOn && s.fogWanted)
        assertFalse(s.gripsOn || s.gripsWanted)
        assertNull(s.alert)
    }

    @Test fun gripsWaitingForTheEngine() {
        val s = StatusCodec.toStatus(StatusCodec.decode(
            bytes(1, 3, 0x38, 0x31, 0x01, 0x01, 0x05, 0x04, 0, 0, 0, 0, 0, 0, 0, 0))!!)
        assertEquals(BikeState.POWERED, s.state)
        assertEquals("Grips wait for the engine", s.alert)
    }

    @Test fun rejectsShortOrNewerFormats() {
        assertNull(StatusCodec.decode(null))
        assertNull(StatusCodec.decode(reference.copyOf(15)))
        assertNull(StatusCodec.decode(reference.copyOf().also { it[0] = 2 }))
    }

    @Test fun commandsMatchTheFirmware() {
        assertArrayEquals(bytes(1, 1, 1), StatusCodec.setOutput(StatusCodec.OUT_FOG, true))
        assertArrayEquals(bytes(1, 2, 0), StatusCodec.setOutput(StatusCodec.OUT_GRIPS, false))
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

    @Test(expected = IllegalArgumentException::class)
    fun masterIsNeverSent() {
        StatusCodec.setOutput(0, true)
    }
}
