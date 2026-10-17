package com.gtapp.gtmap.device.tbox.pairing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TboxCodeParserTest {
    @Test
    fun normalizes_a_valid_imei() {
        assertEquals(
            TboxIdentifier(TboxIdentifierType.IMEI, "123456789012345"),
            TboxCodeParser.parse("  123456789012345 "),
        )
    }

    @Test
    fun rejects_legacy_serial_number() {
        assertNull(TboxCodeParser.parse("MPN25LJ0P0643170P"))
    }

    @Test
    fun rejects_non_tbox_content() {
        assertNull(TboxCodeParser.parse("MPN123"))
        assertNull(TboxCodeParser.parse("https://example.com"))
    }
}
