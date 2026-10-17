package com.gtapp.gtmap.bikelock

import com.gtapp.gtmap.device.bikelock.connection.BikeLockProfile
import com.gtapp.gtmap.device.bikelock.connection.BikeLockProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BikeLockProtocolTest {
    @Test
    fun staticHandshakeMatchesMiniProgram() {
        assertArrayEquals(
            byteArrayOf(0x05, 0x00, 0x01, 0x66, 0x75, 0x63, 0x6b, 0x0a),
            BikeLockProtocol.staticHandshake()
        )
    }

    @Test
    fun dynamicHandshakeUsesOriginalOtpVector() {
        val frame = BikeLockProtocol.dynamicHandshake(1_694_507_178_000L)
        assertArrayEquals(
            byteArrayOf(5, 0, 1, 0, 0, 1, 138.toByte(), 136.toByte(), 127, 152.toByte(), 16, 0, 11, 223.toByte(), 108, 10),
            frame
        )
        assertEquals(778092, java.nio.ByteBuffer.wrap(frame, 11, 4).int)
    }

    @Test
    fun controlFrameAndParserRoundTrip() {
        val frame = BikeLockProtocol.controlFrame(0x10, byteArrayOf(0x01, 0x01))
        assertArrayEquals(byteArrayOf(0x05, 0x00, 0x10, 0x01, 0x01, 0x0a), frame)
        val parsed = BikeLockProtocol.parseFrame(frame)!!
        assertEquals(0, parsed.version)
        assertEquals(0x10, parsed.command)
        assertArrayEquals(byteArrayOf(0x01, 0x01), parsed.payload)
    }

    @Test
    fun legacyVendorControlFrameMatchesBnAndWsPages() {
        assertArrayEquals(
            byteArrayOf(0x05, 0x23, 0x01, 0x0a),
            BikeLockProtocol.shortControlFrame(0x23, byteArrayOf(0x01))
        )
    }

    @Test
    fun deviceInfoResponseParsesModelAndVersions() {
        val response = byteArrayOf(5, 0x10, 5, 7, 2, 1, 'T'.code.toByte(), 'N'.code.toByte(), 10)
        val identity = BikeLockProtocol.parseDeviceInfoResponse(response)!!
        assertEquals("TN", identity.brand)
        assertEquals(2, identity.version)
        assertEquals(1, identity.hostsUpVersion)
        assertEquals(7, identity.serialNumber)
        assertEquals("TN01", BikeLockProtocol.modelCode(identity))
    }

    @Test
    fun dwIdentityUsesHostGenerationForDisplayedModelCode() {
        val identity = BikeLockProtocol.parseDeviceInfoResponse(
            byteArrayOf(5, 0x10, 5, 0x32, 0, 1, 'D'.code.toByte(), 'W'.code.toByte(), 10)
        )!!
        assertEquals("DW01", BikeLockProtocol.modelCode(identity))
    }

    @Test
    fun vehicleStateResponseParsesPowerAndCentralLock() {
        val state = BikeLockProtocol.parseVehicleStateResponse(
            byteArrayOf(0x05, 0x30, 0x06, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x0a)
        )!!

        assertEquals(true, state.poweredOn)
        assertEquals(false, state.doorsLocked)
        assertEquals(false, state.armed)
        assertEquals(true, state.hasDirectDoorState)
    }

    @Test
    fun hostHeartbeatResponseProvidesFallbackState() {
        val state = BikeLockProtocol.parseVehicleStateResponse(
            byteArrayOf(0x05, 0x14, 0x03, 0x48, 0x05, 0x06, 0x0a)
        )!!

        assertEquals(true, state.poweredOn)
        assertNull(state.doorsLocked)
        assertEquals(true, state.armed)
        assertEquals(false, state.hasDirectDoorState)
    }

    @Test
    fun legacyHostResponseParsesPowerState() {
        val state = BikeLockProtocol.parseVehicleStateResponse(
            byteArrayOf(0x05, 0xba.toByte(), 0x08, 0x01, 0x2c, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x0a)
        )!!

        assertEquals(true, state.poweredOn)
        assertNull(state.doorsLocked)
    }

    @Test
    fun malformedFrameIsRejected() {
        assertNull(BikeLockProtocol.parseFrame(byteArrayOf(0x05, 0x00, 0x01)))
        assertNull(BikeLockProtocol.parseFrame(byteArrayOf(0x04, 0x00, 0x01, 0x0a)))
        assertNull(BikeLockProtocol.parseFrame(byteArrayOf(0x05, 0x00, 0x01, 0x09)))
    }

    @Test
    fun pairingFramesMatchMiniProgram() {
        assertArrayEquals(
            byteArrayOf(5, 6, 0xac.toByte(), 49, 50, 51, 52, 53, 54, 10),
            BikeLockProtocol.pairingPasswordFrame("123456")
        )
        assertArrayEquals(
            byteArrayOf(5, 1, 0xab.toByte(), 1, 10),
            BikeLockProtocol.pairingModeFrame()
        )
    }

    @Test
    fun systemBondedAndDirectAuthenticationRemainSeparate() {
        val bonded = BikeLockProtocol.authenticationFrames(
            BikeLockProfile.STATIC_THEN_DYNAMIC,
            epochMillis = 1_694_507_178_000L,
            systemBonded = true
        )
        val direct = BikeLockProtocol.authenticationFrames(
            BikeLockProfile.STATIC_THEN_DYNAMIC,
            epochMillis = 1_694_507_178_000L,
            systemBonded = false
        )

        assertEquals(1, bonded.size)
        assertArrayEquals(BikeLockProtocol.staticHandshake(), bonded.single())
        assertEquals(2, direct.size)
    }
}
