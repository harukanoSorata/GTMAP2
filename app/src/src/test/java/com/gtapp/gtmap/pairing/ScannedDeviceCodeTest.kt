package com.gtapp.gtmap.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.gtapp.gtmap.device.core.ScannedDeviceCode
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifier
import com.gtapp.gtmap.device.tbox.pairing.TboxIdentifierType
import com.gtapp.gtmap.device.core.parseScannedDeviceCode

class ScannedDeviceCodeTest {
    @Test
    fun parsesInstrumentPairingUriFirst() {
        val result = parseScannedDeviceCode(
            "gtstream://pair?device_id=GTSTREAM_12AB34&wifi_mac=AA:BB:CC:DD:EE:01&ble_mac=AA:BB:CC:DD:EE:02&ver=2"
        )

        assertTrue(result is ScannedDeviceCode.Instrument)
        val payload = (result as ScannedDeviceCode.Instrument).payload
        assertEquals("GTSTREAM_12AB34", payload.deviceId)
        assertEquals("AA:BB:CC:DD:EE:01", payload.wifiMac)
        assertEquals("AA:BB:CC:DD:EE:02", payload.bleMac)
        assertEquals(2, payload.version)
    }

    @Test
    fun parsesAndNormalizesTboxImei() {
        val result = parseScannedDeviceCode("  123456789012345  ")

        assertEquals(
            ScannedDeviceCode.Tbox(
                TboxIdentifier(TboxIdentifierType.IMEI, "123456789012345")
            ),
            result
        )
    }

    @Test
    fun rejectsMalformedInstrumentUriInsteadOfTreatingItAsTbox() {
        val result = parseScannedDeviceCode(
            "gtstream://pair?device_id=GTSTREAM_12AB34&wifi_mac=invalid&ble_mac=AA:BB:CC:DD:EE:02"
        )

        assertEquals(ScannedDeviceCode.Unknown, result)
    }

    @Test
    fun rejectsUnknownQrContents() {
        listOf(
            "https://example.com",
            "ordinary text",
            "MPN123",
            "ABC25LJ0P0643170P",
            "MPN25LJ0P0643170P",
            "MPN25LJ0P064317-"
        ).forEach { raw ->
            assertEquals(raw, ScannedDeviceCode.Unknown, parseScannedDeviceCode(raw))
        }
    }
}
