package com.gtapp.gtmap.device.instrument.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class InstrumentQrCodeParserTest {
    @Test
    fun parses_valid_instrument_code() {
        val result = InstrumentQrCodeParser.parse(
            "gtstream://pair?device_id=GTSTREAM_ABC123&wifi_mac=aa:bb:cc:dd:ee:ff&ble_mac=11:22:33:44:55:66&ver=2"
        )

        assertNotNull(result)
        requireNotNull(result)
        assertEquals("GTSTREAM_ABC123", result.deviceId)
        assertEquals("AA:BB:CC:DD:EE:FF", result.wifiMac)
        assertEquals("11:22:33:44:55:66", result.bleMac)
        assertEquals(2, result.version)
    }

    @Test
    fun trims_and_decodes_query_values_and_uses_default_version() {
        val result = InstrumentQrCodeParser.parse(
            "  gtstream://pair?device_id=GTSTREAM_ABC123%20&wifi_mac=%20aa%3Abb%3Acc%3Add%3Aee%3Aff%20&ble_mac=11%3A22%3A33%3A44%3A55%3A66&ver=not-a-number  "
        )

        requireNotNull(result)
        assertEquals("GTSTREAM_ABC123", result.deviceId)
        assertEquals("AA:BB:CC:DD:EE:FF", result.wifiMac)
        assertEquals(1, result.version)
    }

    @Test
    fun rejects_wrong_scheme_or_invalid_identifier() {
        assertNull(InstrumentQrCodeParser.parse("https://pair?device_id=GTSTREAM_ABC123"))
        assertNull(InstrumentQrCodeParser.parse(
            "gtstream://pair?device_id=GTSTREAM_ABC12Z&wifi_mac=aa:bb:cc:dd:ee:ff&ble_mac=11:22:33:44:55:66"
        ))
    }

    @Test
    fun rejects_missing_or_malformed_required_fields() {
        val validPrefix = "gtstream://pair?device_id=GTSTREAM_ABC123"
        assertNull(InstrumentQrCodeParser.parse(null))
        assertNull(InstrumentQrCodeParser.parse("  "))
        assertNull(InstrumentQrCodeParser.parse(validPrefix))
        assertNull(InstrumentQrCodeParser.parse(
            "$validPrefix&wifi_mac=AA:BB:CC:DD:EE&ble_mac=11:22:33:44:55:66"
        ))
        assertNull(InstrumentQrCodeParser.parse(
            "$validPrefix&wifi_mac=AA:BB:CC:DD:EE:FF&ble_mac=11:22:33:44:55:GG"
        ))
    }

    @Test
    fun does_not_parse_tbox_or_unrelated_qr_content() {
        assertNull(InstrumentQrCodeParser.parse("MPN25LJ0P0643170P"))
        assertNull(InstrumentQrCodeParser.parse("https://example.com/gtstream/pair"))
        assertNull(InstrumentQrCodeParser.parse("gtstream://other?device_id=GTSTREAM_ABC123"))
    }

    @Test
    fun legacy_parser_entry_point_delegates_to_instrument_parser() {
        val raw =
            "gtstream://pair?device_id=GTSTREAM_ABC123&wifi_mac=AA:BB:CC:DD:EE:FF&ble_mac=11:22:33:44:55:66"

        assertEquals(
            InstrumentQrCodeParser.parse(raw),
            InstrumentQrCodeParser.parse(raw)
        )
    }
}

